package com.loopassistant.app.data.repository

import android.util.Log
import com.loopassistant.app.data.llm.LlmProvider
import com.loopassistant.app.data.llm.LlmResponse
import com.loopassistant.app.data.llm.LlmTask
import com.loopassistant.app.data.local.LlmCallDao
import com.loopassistant.app.data.local.LlmCallEntity
import com.loopassistant.app.data.local.LlmSpendByModel
import com.loopassistant.app.data.local.LlmSpendTotal
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "LlmCallLedger"

/**
 * Ghi lại từng lượt gọi LLM đã thành công.
 *
 * Giới hạn đã biết: một response bị cắt hay bị từ chối vẫn có thể bị nhà cung cấp
 * tính tiền, nhưng lúc đó [com.loopassistant.app.data.llm.validated] đã biến nó
 * thành `Result.failure` nên không còn `LlmResponse` để ghi. Nghĩa là sổ này là
 * **cận dưới** của chi phí thật, không phải hoá đơn. Đúng mục đích: nó để trả lời
 * "model nào tốn bao nhiêu cho việc gì", còn con số quyết toán thì đọc ở dashboard
 * của nhà cung cấp.
 */
@Singleton
class LlmCallLedger @Inject constructor(
    private val dao: LlmCallDao,
) {
    val total: Flow<LlmSpendTotal> = dao.observeTotal()

    val byModel: Flow<List<LlmSpendByModel>> = dao.observeByModel()

    suspend fun record(
        task: LlmTask,
        provider: LlmProvider,
        response: LlmResponse,
        latencyMs: Long,
    ) {
        val usage = response.usage
        // Không được để việc ghi sổ làm hỏng một lần phân loại đã thành công —
        // dữ liệu kế toán không quan trọng bằng phán quyết mà người dùng đang chờ.
        runCatching {
            dao.insert(
                LlmCallEntity(
                    id = UUID.randomUUID().toString(),
                    createdAt = Instant.now(),
                    task = task.name,
                    provider = provider.name,
                    modelId = response.modelId,
                    inputTokens = usage?.inputTokens ?: 0,
                    outputTokens = usage?.outputTokens ?: 0,
                    reasoningTokens = usage?.reasoningTokens,
                    cachedInputTokens = usage?.cachedInputTokens,
                    costUsd = usage?.costUsd,
                    latencyMs = latencyMs,
                ),
            )
        }.onFailure { Log.w(TAG, "Không ghi được sổ chi phí", it) }
    }
}
