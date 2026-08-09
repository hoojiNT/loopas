package com.loopassistant.app.data.export

import kotlinx.serialization.Serializable

/**
 * Hình dạng của một bản xuất dữ liệu.
 *
 * Các DTO ở đây **cố ý** lặp lại các file JSON trong `shared/schema/`
 * field-cho-field thay vì
 * serialize thẳng entity Room. Hai lý do, cả hai đều đã có tiền lệ trong repo:
 *
 * 1. `shared/schema` là hợp đồng dùng chung với worker/D1 ở Giai đoạn 2. Bản
 *    xuất bám vào hợp đồng đó thì vừa là backup vừa là đường di trú; bám vào
 *    entity Room thì nó chỉ là một dump nội bộ, và mọi lần đổi cột lại phá vỡ
 *    file người dùng đang giữ.
 * 2. Entity dùng `Instant` (Room lưu epoch millis qua Converters). Schema quy
 *    định `date-time` ISO-8601. Một file backup phải đọc được bằng mắt và bằng
 *    công cụ khác, không phụ thuộc vào cách Room tình cờ đang lưu.
 *
 * Đổi bất kỳ field nào ở đây thì phải đổi `shared/schema` trong cùng commit —
 * đúng quy tắc đã ghi ở CLAUDE.md.
 */
@Serializable
data class LoopDataExport(
    /**
     * Tăng khi bố cục file đổi theo cách bản đọc cũ không hiểu được. Có sẵn từ
     * bản đầu vì thêm version vào sau thì file đã phát hành không có nó, và lúc
     * đó không cách nào phân biệt "bản v1" với "bản hỏng".
     */
    val formatVersion: Int = FORMAT_VERSION,
    val exportedAt: String,
    val appVersion: String,
    val loops: List<LoopExport>,
    val entries: List<LoopEntryExport>,
    val reviews: List<LoopReviewExport>,
    /**
     * Sổ chi phí. Không phải dữ liệu người dùng theo nghĩa thông thường, nhưng
     * nó là bằng chứng đo được của mục 3.3 architecture.md — mất nó là mất khả
     * năng so sánh chi phí trước/sau khi đổi model.
     */
    val llmCalls: List<LlmCallExport>,
) {
    companion object {
        const val FORMAT_VERSION = 1
    }
}

@Serializable
data class LoopExport(
    val id: String,
    val label: String,
    val normalizedLabel: String,
    val createdAt: String,
    val status: String,
)

@Serializable
data class LoopEntryExport(
    val id: String,
    val createdAt: String,
    val rawTranscript: String,
    val loopId: String?,
    val loopType: String?,
    val interventionLevel: String?,
    val stateRetained: Boolean?,
    val hasFeedbackSignal: Boolean?,
    val adjustsBasedOnFeedback: Boolean?,
    val summary: String?,
    val classifiedByModel: String?,
    /** `source` — không phải `classifiedByModel` — là dấu hiệu entry đã phân loại */
    val source: String?,
)

@Serializable
data class LoopReviewExport(
    val id: String,
    val cadence: String,
    val periodStart: String,
    val periodEnd: String,
    val createdAt: String,
    val entryCount: Int,
    val summary: String,
    val generatedByModel: String?,
)

@Serializable
data class LlmCallExport(
    val id: String,
    val createdAt: String,
    val task: String,
    val provider: String,
    val modelId: String,
    val inputTokens: Int,
    val outputTokens: Int,
    val reasoningTokens: Int?,
    val cachedInputTokens: Int?,
    /** Giữ null chứ không đổi thành 0.0: "không đo được" khác "miễn phí" */
    val costUsd: Double?,
    val latencyMs: Long,
)
