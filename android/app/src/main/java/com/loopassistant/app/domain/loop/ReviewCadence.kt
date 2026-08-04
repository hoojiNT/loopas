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
}
