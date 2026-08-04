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
    /** Chỉ OpenRouter hiểu trường này; để null thì nó biến mất khỏi JSON gửi đi. */
    val provider: ProviderPreferences? = null,
)

/**
 * Định tuyến của OpenRouter. Một model id ở đó có thể được phục vụ bởi nhiều nhà
 * cung cấp khác nhau, và **structured output được hỗ trợ theo từng endpoint chứ
 * không phải theo model**.
 *
 * Không có [require_parameters], OpenRouter được phép route sang một nhà cung cấp
 * không hiểu `json_schema` rồi tự hạ xuống `json_object` — response vẫn là JSON
 * hợp lệ nên không có lỗi HTTP nào, chỉ là các field không theo schema và
 * `parseClassificationResponse` ném lỗi ở tận cuối đường mà không nói được vì sao.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class ProviderPreferences(
    @EncodeDefault val require_parameters: Boolean = true,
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
    val prompt_tokens_details: PromptTokensDetails? = null,
    /**
     * Mở rộng riêng của OpenRouter: số USD thật đã bị trừ khỏi tài khoản cho
     * chính lượt gọi này. Luôn có trong response, không cần tham số nào bật lên
     * (tham số `usage: {include: true}` cũ đã bị bỏ). Nhà cung cấp khác không
     * gửi trường này nên nó ở lại null.
     */
    val cost: Double? = null,
)

@Serializable
data class CompletionTokensDetails(
    val reasoning_tokens: Int? = null,
)

@Serializable
data class PromptTokensDetails(
    val cached_tokens: Int? = null,
)
