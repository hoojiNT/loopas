package com.loopassistant.app.work

import android.util.Log
import com.loopassistant.app.domain.loop.LoopEntryRepository
import com.loopassistant.app.domain.loop.LoopReviewRepository
import com.loopassistant.app.domain.loop.ReviewCadence
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "ReviewCatchUp"

/**
 * Chạy bù những cadence không có lịch định kỳ nhưng đã quá hạn.
 *
 * Thay thế cho `PeriodicWorkRequest` 90 ngày của QUARTERLY, thứ trên máy thật
 * gần như không bao giờ chạy: Doze, app bị hệ thống kill, đổi máy, hay xoá dữ
 * liệu app đều xoá sổ nó và không có gì báo cho người dùng biết. Bắt kịp lúc mở
 * app thì chạy trễ vài ngày — nhưng cửa sổ của [ReviewCadence] là cửa sổ trượt
 * đúng vì lý do này, nên một lần chạy trễ vẫn phủ đủ dữ liệu.
 *
 * Đánh đổi đã biết: người dùng không còn được *nhắc* đúng ngày. Với review quý
 * thì lời nhắc chính là giá trị, nên nếu sau này thấy thiếu, chỗ bù là một thẻ
 * "tới hạn tổng kết quý" trên dashboard chứ không phải quay lại periodic work.
 */
@Singleton
class ReviewCatchUp @Inject constructor(
    private val scheduler: ReviewScheduler,
    private val reviewRepository: LoopReviewRepository,
    private val entryRepository: LoopEntryRepository,
) {
    suspend fun run(now: Instant = Instant.now()) {
        val oldestEntryAt = runCatching { entryRepository.oldestEntryAt() }
            .onFailure { Log.w(TAG, "Không đọc được entry cũ nhất", it) }
            .getOrNull()

        ReviewCadence.entries.filter { it.shouldCatchUpOnLaunch }.forEach { cadence ->
            val lastReviewAt = runCatching { reviewRepository.latest(cadence)?.createdAt }.getOrNull()
            if (cadence.isCatchUpDue(lastReviewAt, oldestEntryAt, now)) {
                scheduler.runNow(cadence)
            }
        }
    }
}
