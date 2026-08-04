package com.loopassistant.app.data.llm.dto

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class ChatCompletionRequest(
    val model: String,
    val messages: List<ChatMessage>,
    val max_tokens: Int,
    val response_format: ResponseFormat? = null,
)

@Serializable
data class ChatMessage(
    val role: String,
    val content: String,
)

/**
 * Khác Anthropic ở chỗ schema bị bọc thêm một lớp: OpenAI đòi
 * `{name, strict, schema}` chứ không nhận schema trần.
 */
/**
 * [EncodeDefault] là bắt buộc, không phải trang trí: kotlinx.serialization mặc
 * định BỎ QUA field có giá trị bằng giá trị mặc định, nên `type` sẽ biến mất
 * khỏi JSON gửi đi và server trả về
 * `'response_format.type' must be 'json_schema' or 'text'`.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class ResponseFormat(
    @EncodeDefault val type: String = "json_schema",
    val json_schema: JsonSchemaSpec,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class JsonSchemaSpec(
    val name: String,
    @EncodeDefault val strict: Boolean = true,
    val schema: JsonObject,
)

@Serializable
data class ChatCompletionResponse(
    val id: String? = null,
    val model: String? = null,
    val choices: List<ChatChoice> = emptyList(),
    val usage: ChatUsage? = null,
)

@Serializable
data class ChatChoice(
    val index: Int = 0,
    val message: ChatResponseMessage? = null,
    val finish_reason: String? = null,
)

@Serializable
data class ChatResponseMessage(
    val role: String? = null,
    val content: String? = null,
    /**
     * Chain-of-thought của reasoning model. Trường này KHÔNG phải câu trả lời và
     * phải bị bỏ đi — với model reasoning, `content` mới chứa JSON còn trường này
     * có thể phình tới hàng nghìn token.
     */
    val reasoning_content: String? = null,
)

@Serializable
data class ChatUsage(
    val prompt_tokens: Int = 0,
    val completion_tokens: Int = 0,
    val completion_tokens_details: CompletionTokensDetails? = null,
)

@Serializable
data class CompletionTokensDetails(
    val reasoning_tokens: Int? = null,
)
