package com.loopassistant.app.domain.loop

import java.time.Instant

/**
 * Một lần ghi nhận vòng lặp — sinh ra từ một lần vuốt-gesture + nói,
 * đã được (hoặc chưa được) phân loại bởi tầng Reasoning.
 *
 * Đây là entity trung tâm, tương ứng 1-1 với bảng LoopEntry trong
 * Room DB (client) và D1 (worker) — schema phải khớp `shared/schema/loop-entry.json`.
 */
data class LoopEntry(
    val id: String,
    val createdAt: Instant,
    val rawTranscript: String,
    val classification: LoopClassification?,
) {
    /** Entry chưa được LLM phân loại — do lỗi mạng, hoặc bị lọc bởi InputPreFilter */
    val isUnclassified: Boolean get() = classification == null
}

/**
 * Kết quả phân loại một LoopEntry — trả về từ tầng Reasoning (Claude API)
 * hoặc được suy luận cục bộ nếu người dùng tự gắn nhãn thủ công.
 */
data class LoopClassification(
    val loopType: LoopType,
    val interventionLevel: InterventionLevel?,
    val criteria: GrowthLoopCriteria,
    val summary: String,
    /** Model dùng để phân loại — phục vụ theo dõi chi phí (Haiku vs Sonnet) */
    val classifiedByModel: String,
) {
    init {
        require(summary.isNotBlank()) { "Summary không được rỗng" }
        // interventionLevel chỉ có ý nghĩa khi loop KHÔNG phải GROWTH thuần túy,
        // hoặc khi người dùng đang tự vấn một loop có vấn đề — cho phép null
        // với MAINTENANCE loop vì chúng không cần can thiệp cấp độ nào.
    }
}
