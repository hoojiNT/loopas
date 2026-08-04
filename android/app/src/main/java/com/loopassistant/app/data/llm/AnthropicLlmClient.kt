package com.loopassistant.app.data.llm

import com.loopassistant.app.data.remote.dto.AnthropicMessage
import com.loopassistant.app.data.remote.dto.AnthropicMessageRequest
import com.loopassistant.app.data.remote.dto.AnthropicMessageResponse
import com.loopassistant.app.data.remote.dto.AnthropicOutputConfig
import com.loopassistant.app.data.remote.dto.AnthropicOutputFormat
import javax.inject.Inject

private const val ANTHROPIC_VERSION = "2023-06-01"

/**
 * `POST /v1/messages`. Khác OpenAI-compatible ở hai chỗ: schema đi vào
 * `output_config.format.json_schema` ở dạng **trần** (không bọc `{name, strict}`),
 * và system prompt là một trường riêng chứ không phải một message.
 */
class AnthropicLlmClient @Inject constructor(
    private val api: AnthropicHttpApi,
) {
    suspend fun complete(request: LlmRequest, config: LlmConfig): Result<LlmResponse> {
        val model = config.modelFor(request.task)

        val body = AnthropicMessageRequest(
            model = model,
            max_tokens = config.maxTokensFor(request.task),
            system = request.systemPrompt,
            messages = listOf(AnthropicMessage(role = "user", content = request.userMessage)),
            output_config = request.jsonSchema?.let {
                AnthropicOutputConfig(format = AnthropicOutputFormat(json_schema = it))
            },
        )

        return runCatching {
            api.createMessage(
                url = config.endpoint("v1/messages"),
                headers = mapOf(
                    "x-api-key" to config.apiKey,
                    "anthropic-version" to ANTHROPIC_VERSION,
                    "content-type" to "application/json",
                ),
                request = body,
            )
        }.fold(
            onSuccess = { it.toLlmResponse(fallbackModelId = model).validated(request.jsonSchema != null) },
            onFailure = { Result.failure(LlmException.Transport(it.message ?: "Gọi LLM thất bại", it)) },
        )
    }
}

internal fun AnthropicMessageResponse.toLlmResponse(fallbackModelId: String): LlmResponse = LlmResponse(
    text = content.firstOrNull { it.type == "text" }?.text.orEmpty(),
    modelId = model?.takeIf { it.isNotBlank() } ?: fallbackModelId,
    finishReason = when (stop_reason) {
        "end_turn", "stop_sequence" -> FinishReason.STOP
        "max_tokens" -> FinishReason.LENGTH
        "refusal" -> FinishReason.REFUSAL
        else -> FinishReason.OTHER
    },
    usage = usage?.let { TokenUsage(inputTokens = it.input_tokens, outputTokens = it.output_tokens) },
)
