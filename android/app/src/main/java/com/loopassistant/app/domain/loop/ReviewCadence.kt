package com.loopassistant.app.domain.loop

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

    /**
     * Cadence càng dài thì càng nên gộp nhiều entry thành 1 lệnh gọi LLM
     * duy nhất (mục 3.3 "Batch theo thời gian" trong tài liệu kiến trúc)
     * thay vì phân tích real-time từng entry.
     */
    val shouldBatchLlmCall: Boolean
        get() = this != DAILY
}
