package com.loopassistant.app.domain.loop

/**
 * Kết quả thô của một lần gọi tầng Reasoning, trước khi tầng data resolve
 * [loopLabel] / [matchedLoopId] thành một [Loop] thật trong DB.
 *
 * Tách riêng khỏi [LoopClassification] vì danh tính loop là chuyện của
 * repository (tra cứu, tạo mới, chống trùng), không phải thuộc tính của
 * bản thân kết quả phân loại.
 */
data class ClassificationOutcome(
    val classification: LoopClassification,
    /** Nhãn LLM đặt cho vòng lặp mà entry này thuộc về */
    val loopLabel: String,
    /** Id loop sẵn có mà LLM cho là khớp — null nghĩa là đề xuất tạo loop mới */
    val matchedLoopId: String?,
)
