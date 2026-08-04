package com.loopassistant.app.data.llm

import com.loopassistant.app.data.settings.LlmSettingsRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Điểm duy nhất biết đang dùng nhà cung cấp nào. Đọc cấu hình ở MỖI lần gọi
 * chứ không cache — người dùng đổi provider trong Settings thì lần ghi nhận
 * tiếp theo phải đi đúng chỗ mới, không cần khởi động lại app.
 */
@Singleton
class LlmClientRouter @Inject constructor(
    private val anthropic: AnthropicLlmClient,
    private val openAiCompat: OpenAiCompatLlmClient,
    private val settings: LlmSettingsRepository,
) : LlmClient {

    override suspend fun complete(request: LlmRequest): Result<LlmResponse> {
        val config = settings.current()
        if (!config.isConfigured) {
            return Result.failure(
                LlmException.Transport("Chưa cấu hình nhà cung cấp LLM — mở Cài đặt để thiết lập."),
            )
        }
        return complete(request, config)
    }

    /** Cho phép Settings thử một cấu hình chưa lưu (nút "Kiểm tra kết nối") */
    suspend fun complete(request: LlmRequest, config: LlmConfig): Result<LlmResponse> =
        when (config.provider) {
            LlmProvider.ANTHROPIC -> anthropic.complete(request, config)
            LlmProvider.OPENAI_COMPAT -> openAiCompat.complete(request, config)
        }
}
