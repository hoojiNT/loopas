package com.loopassistant.app.data.llm

import com.loopassistant.app.data.llm.dto.ChatCompletionRequest
import com.loopassistant.app.data.llm.dto.ChatMessage
import com.loopassistant.app.data.llm.dto.JsonSchemaSpec
import com.loopassistant.app.data.llm.dto.ProviderPreferences
import com.loopassistant.app.data.llm.dto.ResponseFormat
import com.loopassistant.app.data.llm.prompt.classifyResponseJsonSchema
import com.loopassistant.app.data.remote.dto.AnthropicMessage
import com.loopassistant.app.data.remote.dto.AnthropicMessageRequest
import com.loopassistant.app.data.remote.dto.AnthropicOutputConfig
import com.loopassistant.app.data.remote.dto.AnthropicOutputFormat
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Khoá lại HÌNH DẠNG JSON GỬI ĐI, không phải JSON nhận về.
 *
 * Có một bug thật đã lọt qua toàn bộ test parse response và chỉ lộ ra khi chạy
 * thật với LM Studio: kotlinx.serialization mặc định **bỏ qua field có giá trị
 * bằng giá trị mặc định**, nên `type = "json_schema"` biến mất khỏi request và
 * server trả về `'response_format.type' must be 'json_schema' or 'text'`.
 * Sửa bằng `@EncodeDefault`; những test dưới đây giữ cho nó không tái diễn.
 */
class RequestSerializationTest {

    // Giống hệt cấu hình Json thật ở NetworkModule.
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    private val schema = buildJsonObject { put("type", "object") }

    @Test
    fun `openai response_format keeps its type discriminator on the wire`() {
        val body = json.encodeToString(
            ChatCompletionRequest(
                model = "m",
                messages = listOf(ChatMessage("user", "hi")),
                max_tokens = 100,
                response_format = ResponseFormat(
                    json_schema = JsonSchemaSpec(name = "loop_classification", schema = schema),
                ),
            ),
        )

        val encoded = json.parseToJsonElement(body).jsonObject
        val responseFormat = encoded.getValue("response_format").jsonObject
        assertEquals("json_schema", responseFormat.getValue("type").jsonPrimitive.content)

        val spec = responseFormat.getValue("json_schema").jsonObject
        assertEquals("loop_classification", spec.getValue("name").jsonPrimitive.content)
        assertEquals("true", spec.getValue("strict").jsonPrimitive.content)
    }

    @Test
    fun `anthropic output_config keeps its type discriminator on the wire`() {
        val body = json.encodeToString(
            AnthropicMessageRequest(
                model = "m",
                max_tokens = 100,
                system = "s",
                messages = listOf(AnthropicMessage("user", "hi")),
                output_config = AnthropicOutputConfig(
                    format = AnthropicOutputFormat(json_schema = schema),
                ),
            ),
        )

        val format = json.parseToJsonElement(body).jsonObject
            .getValue("output_config").jsonObject
            .getValue("format").jsonObject
        assertEquals("json_schema", format.getValue("type").jsonPrimitive.content)
    }

    @Test
    fun `anthropic wraps the schema bare while openai wraps it in a spec object`() {
        val anthropic = json.encodeToString(
            AnthropicMessageRequest(
                model = "m", max_tokens = 1, system = "s",
                messages = listOf(AnthropicMessage("user", "hi")),
                output_config = AnthropicOutputConfig(AnthropicOutputFormat(json_schema = schema)),
            ),
        )
        val openAi = json.encodeToString(
            ChatCompletionRequest(
                model = "m", messages = listOf(ChatMessage("user", "hi")), max_tokens = 1,
                response_format = ResponseFormat(json_schema = JsonSchemaSpec("n", schema = schema)),
            ),
        )

        // Anthropic: json_schema CHÍNH LÀ schema.
        val anthropicSchema = json.parseToJsonElement(anthropic).jsonObject
            .getValue("output_config").jsonObject
            .getValue("format").jsonObject
            .getValue("json_schema").jsonObject
        assertEquals("object", anthropicSchema.getValue("type").jsonPrimitive.content)

        // OpenAI: json_schema là {name, strict, schema} và schema nằm bên trong.
        val openAiSpec = json.parseToJsonElement(openAi).jsonObject
            .getValue("response_format").jsonObject
            .getValue("json_schema").jsonObject
        assertTrue(openAiSpec.containsKey("name"))
        assertEquals("object", openAiSpec.getValue("schema").jsonObject.getValue("type").jsonPrimitive.content)
    }

    @Test
    fun `free-text requests omit the structured-output block entirely`() {
        val openAi = json.encodeToString(
            ChatCompletionRequest(
                model = "m", messages = listOf(ChatMessage("user", "hi")), max_tokens = 1,
            ),
        )
        val anthropic = json.encodeToString(
            AnthropicMessageRequest(
                model = "m", max_tokens = 1, system = "s",
                messages = listOf(AnthropicMessage("user", "hi")),
            ),
        )

        // explicitNulls = false: field null bị bỏ hẳn thay vì gửi `null`, vì một
        // số server từ chối `response_format: null`.
        assertNull(json.parseToJsonElement(openAi).jsonObject["response_format"])
        assertNull(json.parseToJsonElement(anthropic).jsonObject["output_config"])
    }

    @Test
    fun `openrouter routing preference survives the same EncodeDefault trap`() {
        // `require_parameters = true` là giá trị mặc định, tức đúng cái mà
        // kotlinx.serialization hay nuốt mất. Nuốt mất thì OpenRouter được phép
        // route sang provider không hỗ trợ json_schema rồi tự hạ xuống
        // json_object — không lỗi HTTP nào, chỉ có JSON sai schema ở cuối đường.
        val body = json.encodeToString(
            ChatCompletionRequest(
                model = "m", messages = listOf(ChatMessage("user", "hi")), max_tokens = 1,
                response_format = ResponseFormat(json_schema = JsonSchemaSpec("n", schema = schema)),
                provider = ProviderPreferences(),
            ),
        )

        val provider = json.parseToJsonElement(body).jsonObject.getValue("provider").jsonObject
        assertEquals("true", provider.getValue("require_parameters").jsonPrimitive.content)
    }

    @Test
    fun `every schema property is required, nullable ones included`() {
        val classifySchema = classifyResponseJsonSchema()
        val properties = classifySchema.getValue("properties").jsonObject.keys
        val required = classifySchema.getValue("required").jsonArray
            .map { it.jsonPrimitive.content }
            .toSet()

        // `strict: true` của OpenAI từ chối NGUYÊN schema khi `required` thiếu bất
        // kỳ key nào trong `properties`, không có ngoại lệ cho nullable. Bake-off
        // run 1 và run 2 đo được gpt-5-nano và gpt-5-mini hỏng 20/20 vì đúng chỗ
        // này — thêm một property mà quên khai vào `required` sẽ làm hỏng lại y
        // hệt, và lần đó chỉ lộ ra khi tốn tiền chạy bake-off.
        assertEquals(properties, required)
    }

    @Test
    fun `non-openrouter requests carry no provider block`() {
        // LM Studio và Ollama không hiểu trường này; gửi thừa là mời rắc rối.
        val body = json.encodeToString(
            ChatCompletionRequest(
                model = "m", messages = listOf(ChatMessage("user", "hi")), max_tokens = 1,
            ),
        )

        assertNull(json.parseToJsonElement(body).jsonObject["provider"])
    }
}
