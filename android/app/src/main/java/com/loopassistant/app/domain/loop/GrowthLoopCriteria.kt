package com.loopassistant.app.domain.loop

/**
 * Ba điều kiện cần và đủ để một vòng lặp được coi là GROWTH thay vì DECAY.
 *
 * Thiếu bất kỳ điều kiện nào, loop suy biến thành DECAY dù cảm giác
 * bên ngoài vẫn "bận rộn" hoặc "có vẻ đang cố gắng".
 *
 * Ba giá trị này thường được suy ra bởi LLM (tầng Reasoning) từ transcript
 * người dùng nói, KHÔNG phải người dùng tự đánh giá — vì tự đánh giá
 * dễ thiên vị lạc quan.
 */
data class GrowthLoopCriteria(
    /** Có gì đó được giữ lại qua mỗi vòng (kiến thức, kỹ năng, hệ thống, mối quan hệ) */
    val stateRetained: Boolean,

    /** Có tín hiệu phản hồi thật — bằng chứng, không phải cảm giác chủ quan */
    val hasFeedbackSignal: Boolean,

    /** Hành động thực sự được điều chỉnh dựa trên phản hồi đó */
    val adjustsBasedOnFeedback: Boolean,
) {
    /**
     * Một loop chỉ là GROWTH khi cả ba điều kiện đều đúng.
     * Nếu có ít nhất một điều kiện đúng nhưng chưa đủ ba → coi là DECAY,
     * không có trạng thái "nửa growth".
     */
    fun resolveLoopType(): LoopType = when {
        stateRetained && hasFeedbackSignal && adjustsBasedOnFeedback -> LoopType.GROWTH
        else -> LoopType.DECAY
    }

    /** Điều kiện nào đang thiếu — dùng để gợi ý người dùng cụ thể phải sửa gì */
    fun missingConditions(): List<String> = buildList {
        if (!stateRetained) add("Chưa có gì được giữ lại qua các vòng lặp")
        if (!hasFeedbackSignal) add("Chưa có tín hiệu phản hồi thật")
        if (!adjustsBasedOnFeedback) add("Chưa điều chỉnh hành động dựa trên phản hồi")
    }
}
