package com.loopassistant.app.data.llm

import com.loopassistant.app.data.llm.dto.ChatCompletionRequest
import com.loopassistant.app.data.llm.dto.ChatCompletionResponse
import com.loopassistant.app.data.llm.dto.ChatMessage
import com.loopassistant.app.data.llm.dto.JsonSchemaSpec
import com.loopassistant.app.data.llm.dto.ProviderPreferences
import com.loopassistant.app.data.llm.dto.ResponseFormat
import javax.inject.Inject

/**
 * Nói giao thức `POST /v1/chat/completions` của OpenAI — phục vụ LM Studio,
 * Ollama, vLLM và Cloudflare Workers AI bằng cùng một đoạn code.
 */
class OpenAiCompatLlmClient @Inject constructor(
    private val api: OpenAiCompatHttpApi,
) {
    suspend fun complete(request: LlmRequest, config: LlmConfig): Result<LlmResponse> {
        val model = config.modelFor(request.task)

        val body = ChatCompletionRequest(
            model = model,
            max_tokens = config.maxTokensFor(request.task),
            messages = listOf(
                ChatMessage(role = "system", content = request.systemPrompt),
                ChatMessage(role = "user", content = request.userMessage),
            ),
            response_format = request.jsonSchema?.let { schema ->
                ResponseFormat(
                    json_schema = JsonSchemaSpec(name = request.schemaName, schema = schema),
                )
            },
            // Chỉ ràng buộc định tuyến khi thật sự cần schema; với tác vụ text tự
            // do thì siết provider chỉ làm hẹp lựa chọn mà chẳng được gì.
            provider = ProviderPreferences()
                .takeIf { config.provider == LlmProvider.OPENROUTER && request.jsonSchema != null },
        )

        return runCatching {
            api.chatCompletions(
                url = config.endpoint("chat/completions"),
                headers = buildHeaders(config),
                request = body,
            )
        }.fold(
            onSuccess = { it.toLlmResponse(fallbackModelId = model).validated(request.jsonSchema != null) },
            onFailure = { Result.failure(it.toLlmException()) },
        )
    }

    /**
     * Server chạy local thường không đòi xác thực; Workers AI thì đòi Bearer
     * token. Chỉ gắn header khi thực sự có key, vì một số server local từ chối
     * `Authorization` rỗng.
     */
    private fun buildHeaders(config: LlmConfig): Map<String, String> = buildMap {
        put("Content-Type", "application/json")
        if (config.apiKey.isNotBlank()) put("Authorization", "Bearer ${config.apiKey}")
        if (config.provider == LlmProvider.OPENROUTER) {
            // Attribution, không bắt buộc: OpenRouter dùng để xếp app vào bảng
            // thống kê công khai của họ. Gắn vào để lượt gọi truy ngược được về
            // đúng app khi soi lịch sử trên dashboard.
            put("HTTP-Referer", "https://github.com/hoojiNT/loopas")
            put("X-Title", "Loop Assistant")
        }
    }
}

internal fun ChatCompletionResponse.toLlmResponse(fallbackModelId: String): LlmResponse {
    val choice = choices.firstOrNull()
    return LlmResponse(
        // Đọc `content` và BỎ `reasoning_content`: với reasoning model, trường
        // kia là chain-of-thought dài hàng nghìn token, không phải câu trả lời.
        text = choice?.message?.content.orEmpty(),
        modelId = model?.takeIf { it.isNotBlank() } ?: fallbackModelId,
        finishReason = choice?.finish_reason.toFinishReason(),
        usage = usage?.let {
            TokenUsage(
                inputTokens = it.prompt_tokens,
                outputTokens = it.completion_tokens,
                reasoningTokens = it.completion_tokens_details?.reasoning_tokens,
                cachedInputTokens = it.prompt_tokens_details?.cached_tokens,
                costUsd = it.cost,
            )
        },
    )
}

private fun String?.toFinishReason(): FinishReason = when (this) {
    "stop" -> FinishReason.STOP
    "length" -> FinishReason.LENGTH
    "content_filter" -> FinishReason.REFUSAL
    else -> FinishReason.OTHER
}
