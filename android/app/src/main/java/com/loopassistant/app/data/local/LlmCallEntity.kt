package com.loopassistant.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.Instant

/**
 * Sổ ghi từng lượt gọi LLM: một dòng một lệnh gọi.
 *
 * Mục 3.3 architecture.md nói về tối ưu chi phí (model tiering, prompt caching,
 * pre-filter) nhưng cho tới giờ chưa có lấy một con số ĐO ĐƯỢC nào — `TokenUsage`
 * được client dựng lên rồi bị vứt đi ngay tại repository. Bảng này là chỗ những
 * quyết định đó được kiểm chứng thay vì tin tưởng.
 *
 * Vì sao là bảng riêng chứ không phải thêm cột vào `loop_entries`:
 * - migration chỉ là thêm bảng, không backfill, không đụng dữ liệu đang có;
 * - `shared/schema/loop-entry.json` là hợp đồng dùng chung với worker/D1 sau này,
 *   không nên nhét cột kế toán vào đó;
 * - một entry có thể được phân loại lại nhiều lần, mỗi lần tốn tiền riêng — cột
 *   trên entry chỉ giữ được lần cuối.
 */
@Entity(
    tableName = "llm_calls",
    indices = [Index(value = ["createdAt"])],
)
data class LlmCallEntity(
    @PrimaryKey val id: String,
    val createdAt: Instant,
    /** Tên của [com.loopassistant.app.data.llm.LlmTask] — lưu String để thêm task mới không cần migration */
    val task: String,
    val provider: String,
    /** Model THẬT SỰ đã trả lời, đọc từ response — cùng lý do với `classifiedByModel` */
    val modelId: String,
    val inputTokens: Int,
    val outputTokens: Int,
    val reasoningTokens: Int?,
    val cachedInputTokens: Int?,
    /** USD nhà cung cấp báo đã trừ. Null với server local và Anthropic — chúng không báo tiền. */
    val costUsd: Double?,
    /** Đo từ phía client, gồm cả thời gian mạng — đây là con số người dùng thật sự phải chờ */
    val latencyMs: Long,
)
