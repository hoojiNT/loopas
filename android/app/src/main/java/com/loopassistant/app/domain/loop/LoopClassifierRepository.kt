package com.loopassistant.app.domain.loop

/**
 * Contract cho tầng Reasoning — domain KHÔNG biết implementation gọi thẳng
 * Anthropic API (Giai đoạn 1) hay gọi qua Cloudflare Worker (Giai đoạn 2/3).
 *
 * Khi chuyển giai đoạn triển khai, chỉ cần đổi implementation ở tầng data,
 * UI và domain logic không đổi — đúng mục "Khuyến nghị cụ thể" trong
 * tài liệu kiến trúc.
 */
interface LoopClassifierRepository {

    /**
     * Phân loại một entry đơn lẻ — dùng model rẻ (Haiku) theo mặc định.
     *
     * [activeLoops] là danh sách ứng viên để LLM gom entry này vào một vòng
     * lặp sẵn có thay vì đặt nhãn mới mỗi lần. Danh sách rỗng nghĩa là chưa
     * có loop nào, LLM sẽ luôn đề xuất nhãn mới.
     */
    suspend fun classify(
        transcript: String,
        activeLoops: List<Loop>,
    ): Result<ClassificationOutcome>

    /**
     * Tóm tắt nhiều entry theo cadence — dùng model mạnh hơn (Sonnet) vì
     * cần phát hiện pattern qua nhiều ngày/tuần, không phải phân loại đơn giản.
     */
    suspend fun summarize(
        entries: List<LoopEntry>,
        cadence: ReviewCadence,
    ): Result<ReviewOutcome>
}
