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
import com.loopassistant.app.data.llm.LlmException
import com.loopassistant.app.domain.loop.LoopClassifierRepository
import com.loopassistant.app.domain.loop.LoopEntryRepository
import com.loopassistant.app.domain.loop.LoopReview
import com.loopassistant.app.domain.loop.LoopReviewRepository
import com.loopassistant.app.domain.loop.ReviewCadence
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.Flow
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
     * Chỉ đặt lịch cho cadence có [ReviewCadence.shouldBatchLlmCall] — DAILY
     * đã được phục vụ real-time bởi ClassifyWorker sau mỗi lần ghi nhận, lặp
     * lại nó theo lịch chỉ tốn thêm một lệnh gọi model đắt tiền.
     */
    fun schedulePeriodicReviews() {
        ReviewCadence.entries.filter { it.shouldBatchLlmCall }.forEach { cadence ->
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

        return classifier.summarize(entries, cadence).fold(
            onSuccess = { outcome ->
                val review = LoopReview(
                    id = UUID.randomUUID().toString(),
                    cadence = cadence,
                    periodStart = from,
                    periodEnd = now,
                    createdAt = now,
                    entryCount = entries.size,
                    summary = outcome.summary,
                    generatedByModel = outcome.modelId,
                )
                reviewRepository.save(review)
                notifier.notifyReviewReady(review)
                Result.success()
            },
            onFailure = { error ->
                Log.w(TAG, "Tổng kết $cadence thất bại", error)
                // Cùng nguyên tắc với ClassifyWorker: cấu hình sai hay bị từ chối
                // thì thử lại bao nhiêu lần cũng vậy.
                if (error is LlmException.Refused ||
                    error is LlmException.Truncated ||
                    error is LlmException.NotConfigured
                ) {
                    Result.failure()
                } else {
                    Result.retry()
                }
            },
        )
    }
}
