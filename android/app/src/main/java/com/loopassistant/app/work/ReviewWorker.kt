package com.loopassistant.app.work

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.loopassistant.app.domain.loop.LocalReviewDigest
import com.loopassistant.app.domain.loop.LoopClassifierRepository
import com.loopassistant.app.domain.loop.LoopEntry
import com.loopassistant.app.domain.loop.LoopEntryRepository
import com.loopassistant.app.domain.loop.LoopRepository
import com.loopassistant.app.domain.loop.LoopReview
import com.loopassistant.app.domain.loop.LoopReviewRepository
import com.loopassistant.app.domain.loop.ReviewCadence
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

private const val KEY_CADENCE = "cadence"
private const val TAG = "ReviewWorker"

/**
 * Đặt lịch review. Tách khỏi worker vì cả Application (lịch định kỳ) lẫn
 * ViewModel (chạy ngay theo yêu cầu) đều cần, mà cả hai đều không nên biết
 * WorkManager.
 */
@Singleton
class ReviewScheduler @Inject constructor(
    private val workManager: WorkManager,
) {
    /**
     * Gọi ở mỗi lần khởi động app, dùng KEEP nên không reset lịch đang chạy.
     *
     * DAILY đã được phục vụ real-time bởi ClassifyWorker sau mỗi lần ghi nhận,
     * lặp lại nó theo lịch chỉ tốn thêm một lệnh gọi model đắt tiền. QUARTERLY
     * không đặt lịch định kỳ — xem [ReviewCadence.shouldSchedulePeriodic] —
     * mà bắt kịp bằng [ReviewCatchUp].
     */
    fun schedulePeriodicReviews() {
        ReviewCadence.entries.filter { it.shouldSchedulePeriodic }.forEach { cadence ->
            workManager.enqueueUniquePeriodicWork(
                periodicWorkName(cadence),
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<ReviewWorker>(cadence.window.toDays(), TimeUnit.DAYS)
                    .setInputData(workDataOf(KEY_CADENCE to cadence.name))
                    .setConstraints(networkConstraints())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.MINUTES)
                    .build(),
            )
        }
    }

    /** Người dùng bấm "tổng kết ngay" — REPLACE vì lệnh mới nhất mới là ý định hiện tại */
    fun runNow(cadence: ReviewCadence) {
        workManager.enqueueUniqueWork(
            oneTimeWorkName(cadence),
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<ReviewWorker>()
                .setInputData(workDataOf(KEY_CADENCE to cadence.name))
                .setConstraints(networkConstraints())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build(),
        )
    }

    fun observeRunning(cadence: ReviewCadence): Flow<Boolean> =
        workManager.getWorkInfosForUniqueWorkFlow(oneTimeWorkName(cadence))
            .map { infos -> infos.any { !it.state.isFinished } }

    /**
     * Vẫn đòi có mạng, dù `ReviewWorker` giờ dựng được phần cục bộ mà không cần
     * LLM. Lý do: mỗi cửa sổ chỉ nên có **một** bản review, và ràng buộc này
     * làm WorkManager *hoãn* chứ không *hỏng* — chờ vài giờ để có cả phần tường
     * thuật của model tốt hơn là tiêu mất bản review của tuần đó cho một bản
     * chỉ có chẩn đoán. Phần cục bộ là lưới cho những thất bại mà chờ không
     * cứu được: chưa cấu hình API key, nhà cung cấp trả lỗi, hết credit.
     */
    private fun networkConstraints() = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    companion object {
        fun periodicWorkName(cadence: ReviewCadence) = "review-periodic-${cadence.name}"

        fun oneTimeWorkName(cadence: ReviewCadence) = "review-now-${cadence.name}"
    }
}

/**
 * Gộp toàn bộ entry trong cửa sổ của một [ReviewCadence] thành **một** lệnh gọi
 * LLM duy nhất — mục 3.3 "Batch theo thời gian" trong architecture.md. Đây là
 * lý do `summarize()` tồn tại tách khỏi `classify()`.
 */
@HiltWorker
class ReviewWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val entryRepository: LoopEntryRepository,
    private val loopRepository: LoopRepository,
    private val reviewRepository: LoopReviewRepository,
    private val classifier: LoopClassifierRepository,
    private val notifier: ReviewNotifier,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val cadence = inputData.getString(KEY_CADENCE)
            ?.let { runCatching { ReviewCadence.valueOf(it) }.getOrNull() }
            ?: return Result.failure()

        val now = Instant.now()
        val from = cadence.windowStart(now)
        val entries = entryRepository.getEntriesBetween(from, now)

        // Không có gì để tổng kết thì đừng tốn một lệnh gọi model mạnh, và cũng
        // đừng lưu một bản review rỗng làm nhiễu lịch sử.
        if (entries.isEmpty()) return Result.success()

        val digest = buildLocalDigest(cadence, entries)

        // Phần LLM là lớp phủ, không phải điều kiện. Trước đây thất bại ở đây
        // đồng nghĩa không có bản review nào — mà mất mạng là chuyện thường,
        // còn bản review lại là thứ duy nhất nói chuyện lại với người dùng theo
        // nhịp. Giờ mất mạng chỉ làm bản review nghèo đi.
        val outcome = classifier.summarize(entries, cadence)
            .onFailure { Log.w(TAG, "Tổng kết $cadence bằng LLM thất bại, giữ phần cục bộ", it) }
            .getOrNull()

        val review = LoopReview(
            id = UUID.randomUUID().toString(),
            cadence = cadence,
            periodStart = from,
            periodEnd = now,
            createdAt = now,
            entryCount = entries.size,
            summary = listOfNotNull(digest, outcome?.summary?.takeIf { it.isNotBlank() })
                .joinToString("\n\n"),
            // Null khi LLM không trả lời: cột này phục vụ theo dõi chi phí và
            // phải nói thật ai đã sinh ra nội dung.
            generatedByModel = outcome?.modelId,
        )
        reviewRepository.save(review)
        notifier.notifyReviewReady(review)

        // Luôn success kể cả khi LLM hỏng: bản review cho cửa sổ này đã tồn
        // tại, và một lần retry thành công sau đó sẽ tạo ra bản thứ hai cho
        // cùng một khoảng thời gian. Đổi lại là mất phần tường thuật của model
        // trong lần đó — chấp nhận được, vì phần chẩn đoán mới là phần nói cho
        // người dùng biết phải làm gì.
        return Result.success()
    }

    /**
     * Chẩn đoán tính trên **toàn bộ** lịch sử của loop, không chỉ trong cửa sổ:
     * nó là thuộc tính "qua nhiều vòng", tính riêng trong một tuần thì lại rơi
     * đúng vào cái bẫy mà [com.loopassistant.app.domain.loop.LoopHealth] sinh ra
     * để tránh.
     */
    private suspend fun buildLocalDigest(cadence: ReviewCadence, windowEntries: List<LoopEntry>): String {
        val allEntries = entryRepository.observeAllEntries().first()
        val loops = loopRepository.observeAllLoops().first()
        return LocalReviewDigest.build(
            cadence = cadence,
            windowEntries = windowEntries,
            loopLabels = loops.associate { it.id to it.label },
            entriesByLoop = allEntries.filter { it.loopId != null }.groupBy { it.loopId!! },
        )
    }
}
