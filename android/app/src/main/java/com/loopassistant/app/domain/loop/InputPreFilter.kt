package com.loopassistant.app.domain.loop

/**
 * Bộ lọc cục bộ trước khi gọi LLM — tương ứng mục "cost control ở phía client"
 * trong tài liệu kiến trúc. Chạy hoàn toàn on-device, không tốn API call.
 *
 * Input bị lọc sẽ được lưu local với classification = null (isUnclassified = true)
 * để người dùng review thủ công sau, thay vì mất hẳn dữ liệu.
 */
class InputPreFilter(
    private val minWordCount: Int = 3,
) {
    fun shouldSkipClassification(
        transcript: String,
        previousTranscript: String?,
    ): SkipReason? {
        val trimmed = transcript.trim()

        if (trimmed.isEmpty()) return SkipReason.EMPTY

        val wordCount = trimmed.split(Regex("\\s+")).size
        if (wordCount < minWordCount) return SkipReason.TOO_SHORT

        if (previousTranscript != null && isNearDuplicate(trimmed, previousTranscript)) {
            return SkipReason.DUPLICATE
        }

        return null
    }

    /** So khớp đơn giản — có thể thay bằng similarity thật (Jaccard, embedding) sau này */
    private fun isNearDuplicate(a: String, b: String): Boolean {
        return a.equals(b.trim(), ignoreCase = true)
    }

    enum class SkipReason {
        EMPTY,
        TOO_SHORT,
        DUPLICATE,
    }
}
