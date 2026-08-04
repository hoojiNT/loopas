package com.loopassistant.app.data.llm

import com.loopassistant.app.data.repository.LlmCallLedger
import com.loopassistant.app.data.settings.LlmSettingsRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.system.measureTimeMillis

/**
 * Điểm duy nhất biết đang dùng nhà cung cấp nào. Đọc cấu hình ở MỖI lần gọi
 * chứ không cache — người dùng đổi provider trong Settings thì lần ghi nhận
 * tiếp theo phải đi đúng chỗ mới, không cần khởi động lại app.
 *
 * Cũng là điểm duy nhất MỌI lệnh gọi LLM đi qua, nên đây là chỗ ghi sổ chi phí:
 * đặt ở repository thì lần thêm tác vụ mới sẽ quên, và "Kiểm tra kết nối" trong
 * Cài đặt — cũng tốn tiền thật — sẽ không bao giờ được tính.
 */
@Singleton
class LlmClientRouter @Inject constructor(
    private val anthropic: AnthropicLlmClient,
    private val openAiCompat: OpenAiCompatLlmClient,
    private val settings: LlmSettingsRepository,
    private val ledger: LlmCallLedger,
) : LlmClient {

    override suspend fun complete(request: LlmRequest): Result<LlmResponse> {
        val config = settings.current()
        if (!config.isConfigured) return Result.failure(LlmException.NotConfigured())
        return complete(request, config)
    }

    /** Cho phép Settings thử một cấu hình chưa lưu (nút "Kiểm tra kết nối") */
    suspend fun complete(request: LlmRequest, config: LlmConfig): Result<LlmResponse> {
        var result: Result<LlmResponse>
        val elapsed = measureTimeMillis {
            result = dispatch(request, config)
        }
        result.getOrNull()?.let { ledger.record(request.task, config.provider, it, elapsed) }
        return result
    }

    private suspend fun dispatch(request: LlmRequest, config: LlmConfig): Result<LlmResponse> =
        when (config.provider) {
            LlmProvider.ANTHROPIC -> anthropic.complete(request, config)
            // Cùng giao thức `chat/completions`; khác biệt của OpenRouter nằm ở
            // header và body, client tự đọc `config.provider` để xử lý.
            LlmProvider.OPENAI_COMPAT, LlmProvider.OPENROUTER ->
                openAiCompat.complete(request, config)
        }
}
