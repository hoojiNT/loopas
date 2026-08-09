package com.loopassistant.app.domain.loop

import java.time.Duration
import java.time.Instant

/**
 * Nhịp review — biến framework từ lý luận thành thói quen thật.
 * Ánh xạ trực tiếp từ phần "Nhịp review" trong manifesto cá nhân.
 */
enum class ReviewCadence {
    DAILY,
    WEEKLY,
    QUARTERLY;

    val promptVi: String
        get() = when (this) {
            DAILY -> "Hôm nay loop nào là growth, loop nào là decay?"
            WEEKLY -> "Pattern nào lặp lại tuần này? Có cần điều chỉnh structure không?"
            QUARTERLY -> "Có loop nào cần dừng hẳn (existence-level)?"
        }

    val displayNameVi: String
        get() = when (this) {
            DAILY -> "Hằng ngày"
            WEEKLY -> "Hằng tuần"
            QUARTERLY -> "Hằng quý"
        }

    /**
     * Cadence càng dài thì càng nên gộp nhiều entry thành 1 lệnh gọi LLM
     * duy nhất (mục 3.3 "Batch theo thời gian" trong tài liệu kiến trúc)
     * thay vì phân tích real-time từng entry.
     */
    val shouldBatchLlmCall: Boolean
        get() = this != DAILY

    /**
     * Có đặt lịch định kỳ bằng WorkManager không.
     *
     * QUARTERLY thì **không**. Một `PeriodicWorkRequest` 90 ngày trên máy thật
     * gần như không bao giờ chạy — Doze, app bị hệ thống kill, đổi máy, xoá dữ
     * liệu app đều xoá sổ nó, và không có gì báo cho người dùng biết là nó đã
     * biến mất. Thay bằng bắt kịp lúc mở app ([shouldCatchUpOnLaunch]): chạy
     * trễ vài ngày vẫn tốt hơn không bao giờ chạy, và cửa sổ ở đây là cửa sổ
     * trượt nên một lần chạy trễ vẫn phủ đủ dữ liệu.
     */
    val shouldSchedulePeriodic: Boolean
        get() = this == WEEKLY

    /** Ngược lại với [shouldSchedulePeriodic], trong nhóm cadence có gọi LLM */
    val shouldCatchUpOnLaunch: Boolean
        get() = shouldBatchLlmCall && !shouldSchedulePeriodic

    /**
     * Cửa sổ dữ liệu của một lần review, tính lùi từ thời điểm chạy.
     *
     * Cố tình dùng cửa sổ trượt chứ không canh mốc lịch (thứ Hai đầu tuần,
     * đầu quý): review có thể chạy trễ vài ngày vì máy tắt hoặc mất mạng, và
     * một bản tổng kết bỏ sót ba ngày gần nhất thì vô dụng đúng lúc cần nhất.
     */
    val window: Duration
        get() = when (this) {
            DAILY -> Duration.ofDays(1)
            WEEKLY -> Duration.ofDays(7)
            QUARTERLY -> Duration.ofDays(90)
        }

    fun windowStart(now: Instant): Instant = now.minus(window)

    /**
     * Đã tới hạn chạy bù chưa, cho cadence không có lịch định kỳ.
     *
     * Mốc so sánh là lần review gần nhất; **chưa từng review lần nào** thì lấy
     * entry cũ nhất làm mốc. Nếu không có nhánh thứ hai đó, một cadence không
     * có lịch định kỳ sẽ không bao giờ chạy lần đầu — nó chờ chính cái nó phải
     * tạo ra. Không có entry nào thì chưa tới hạn: người vừa cài app hôm qua
     * không cần một bản tổng kết quý.
     */
    fun isCatchUpDue(lastReviewAt: Instant?, oldestEntryAt: Instant?, now: Instant): Boolean {
        val baseline = lastReviewAt ?: oldestEntryAt ?: return false
        return baseline.isBefore(windowStart(now))
    }
}
