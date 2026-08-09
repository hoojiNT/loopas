package com.loopassistant.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Tổng chi tiêu, gộp toàn bộ sổ */
data class LlmSpendTotal(
    val callCount: Int,
    /**
     * Null khi chưa có lượt gọi nào báo giá (toàn server local). Phân biệt với 0.0
     * là có chủ đích: "chưa đo được" khác "miễn phí", và hiển thị $0.00 cho một
     * provider không báo tiền là nói dối.
     */
    val totalCostUsd: Double?,
    val totalInputTokens: Int,
    val totalOutputTokens: Int,
    val totalCachedInputTokens: Int,
)

/**
 * Chi tiêu tách theo *provider × model × task*, không phải chỉ theo model.
 *
 * Thiếu `provider` thì cùng một model chạy qua LM Studio (miễn phí, chậm) và qua
 * OpenRouter gộp thành một dòng — con số vô nghĩa. Thiếu `task` thì không bao giờ
 * trả lời được câu hỏi của mục 3.3: model tiering CLASSIFY/SUMMARIZE có đáng
 * không, hay chỉ là phức tạp thừa.
 */
data class LlmSpendByModel(
    val provider: String,
    val modelId: String,
    val task: String,
    val callCount: Int,
    val totalCostUsd: Double?,
    val medianLatencyMs: Long,
)

@Dao
interface LlmCallDao {

    @Insert
    suspend fun insert(call: LlmCallEntity)

    @Query("SELECT * FROM llm_calls ORDER BY createdAt ASC")
    suspend fun getAllOnce(): List<LlmCallEntity>

    @Query("DELETE FROM llm_calls")
    suspend fun deleteAll()

    @Query(
        """
        SELECT COUNT(*) AS callCount,
               SUM(costUsd) AS totalCostUsd,
               COALESCE(SUM(inputTokens), 0) AS totalInputTokens,
               COALESCE(SUM(outputTokens), 0) AS totalOutputTokens,
               COALESCE(SUM(cachedInputTokens), 0) AS totalCachedInputTokens
        FROM llm_calls
        """,
    )
    fun observeTotal(): Flow<LlmSpendTotal>

    // AVG chứ không phải median thật: SQLite không có hàm median, và một câu
    // query window-function chỉ để làm đẹp một dòng chữ trong Cài đặt là không
    // đáng. Tên cột giữ nguyên ý nghĩa "độ trễ tiêu biểu".
    @Query(
        """
        SELECT provider,
               modelId,
               task,
               COUNT(*) AS callCount,
               SUM(costUsd) AS totalCostUsd,
               CAST(AVG(latencyMs) AS INTEGER) AS medianLatencyMs
        FROM llm_calls
        GROUP BY provider, modelId, task
        ORDER BY callCount DESC
        """,
    )
    fun observeByModel(): Flow<List<LlmSpendByModel>>
}
