package com.loopassistant.app.work

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.loopassistant.app.data.llm.LlmException
import com.loopassistant.app.data.llm.isTerminal
import com.loopassistant.app.domain.loop.ClassificationOutcome
import com.loopassistant.app.domain.loop.ConflictingLabelPolicy
import com.loopassistant.app.domain.loop.InventedIdPolicy
import com.loopassistant.app.domain.loop.Loop
import com.loopassistant.app.domain.loop.LoopClassifierRepository
import com.loopassistant.app.domain.loop.LoopEntryRepository
import com.loopassistant.app.domain.loop.LoopReference
import com.loopassistant.app.domain.loop.LoopRepository
import com.loopassistant.app.domain.loop.resolveLoopReference
import com.loopassistant.app.domain.loop.underLabelPolicy
import com.loopassistant.app.domain.loop.underPolicy
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

private const val KEY_ENTRY_ID = "entryId"
private const val TAG = "ClassifyWorker"

/**
 * Đặt lịch phân loại. Tách khỏi worker để repository không phải biết WorkManager.
 */
@Singleton
class ClassifyScheduler @Inject constructor(
    private val workManager: WorkManager,
) {
    /** Một entry chỉ cần phân loại một lần; enqueue trùng thì bỏ qua. */
    fun schedule(entryId: String) = enqueue(entryId, ExistingWorkPolicy.KEEP)

    /**
     * Người dùng bấm "phân loại lại". REPLACE chứ không KEEP: lần thử trước có
     * thể đang nằm chờ backoff hàng chục phút, mà người vừa bấm nút thì đang
     * ngồi nhìn màn hình.
     */
    fun reschedule(entryId: String) = enqueue(entryId, ExistingWorkPolicy.REPLACE)

    private fun enqueue(entryId: String, policy: ExistingWorkPolicy) {
        workManager.enqueueUniqueWork(
            uniqueWorkName(entryId),
            policy,
            OneTimeWorkRequestBuilder<ClassifyWorker>()
                .setInputData(workDataOf(KEY_ENTRY_ID to entryId))
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build(),
        )
    }

    companion object {
        fun uniqueWorkName(entryId: String) = "classify-$entryId"
    }
}

/**
 * Phân loại một entry đã lưu, ở nền.
 *
 * Lý do tồn tại: ghi nhận phải xong ngay, còn lệnh gọi LLM thì không kiểm soát
 * được thời gian — nhà cung cấp chạy local có thể mất vài phút, và mất mạng là
 * chuyện bình thường. Trước đây lỗi mạng khiến entry mắc kẹt vĩnh viễn ở trạng
 * thái "chưa phân loại"; giờ WorkManager tự thử lại.
 */
@HiltWorker
class ClassifyWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val entryRepository: LoopEntryRepository,
    private val loopRepository: LoopRepository,
    private val classifier: LoopClassifierRepository,
    private val notifier: ClassificationNotifier,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val entryId = inputData.getString(KEY_ENTRY_ID) ?: return Result.failure()
        val entry = entryRepository.getEntry(entryId) ?: return Result.failure()

        // Entry đã được phân loại (worker chạy trùng, hoặc người dùng tự gắn nhãn
        // trong lúc chờ) — đừng ghi đè, phán quyết của người dùng có thẩm quyền cao hơn.
        if (!entry.isUnclassified) return Result.success()

        val activeLoops = loopRepository.getActiveLoops()

        return classifier.classify(entry.rawTranscript, activeLoops).fold(
            onSuccess = { outcome ->
                val loop = resolveLoop(outcome, activeLoops)
                entryRepository.applyClassification(entryId, loop?.id, outcome.classification)
                notifier.notifyClassified(entryId, outcome.classification, loop?.label)
                Result.success()
            },
            onFailure = { error ->
                Log.w(TAG, "Phân loại $entryId thất bại", error)
                // Cấu hình sai, hết credit hay bị từ chối thì thử lại bao nhiêu lần
                // cũng vậy; chỉ lỗi tạm thời (mạng, server bận) mới đáng retry.
                // Entry nằm lại ở hàng chờ chưa phân loại, sửa tay hoặc gọi lại
                // được từ EntryTriageSheet sau khi người dùng chỉnh Cài đặt.
                if (error is LlmException && error.isTerminal) Result.failure() else Result.retry()
            },
        )
    }

    /**
     * Quyết định thuộc [resolveLoopReference] ở `domain/`; ở đây chỉ còn phần chạm
     * DB. Tách vậy để bake-off chấm được đúng lớp phòng vệ này thay vì chỉ chấm
     * response thô — xem `docs/bakeoff/README.md`.
     */
    private suspend fun resolveLoop(
        outcome: ClassificationOutcome,
        activeLoops: List<Loop>,
    ): Loop? = when (
        val reference = resolveLoopReference(outcome.matchedLoopId, outcome.loopLabel, activeLoops)
            .underPolicy(InventedIdPolicy.SHIPPED, activeLoops.size)
            .underLabelPolicy(ConflictingLabelPolicy.SHIPPED)
    ) {
        is LoopReference.Matched -> reference.loop
        // Tra toàn bộ DB chứ không riêng activeLoops: một loop đã archive vẫn giữ
        // chỗ nhãn của nó, tạo trùng lên trên là sinh ra hai loop cùng tên.
        is LoopReference.ByLabel -> loopRepository.findOrCreateByLabel(reference.label)
        // Hai `under*` ở trên đã biến hai ca này thành một trong ba ca kia; hai
        // nhánh này còn lại để việc thêm chính sách mới là lỗi biên dịch chứ không
        // phải một ca rơi vào `else` không ai để ý.
        is LoopReference.AfterInventedId -> error("underPolicy phải giải quyết xong ca bịa id")
        is LoopReference.MatchedButLabelDiffers ->
            error("underLabelPolicy phải giải quyết xong ca nhãn lệch")
        LoopReference.None -> null
    }
}
