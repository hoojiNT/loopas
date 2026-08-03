package com.loopassistant.app.data.llm

import com.loopassistant.app.data.llm.dto.ChatCompletionResponse
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAiResponseMappingTest {

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    private fun map(raw: String) =
        json.decodeFromString<ChatCompletionResponse>(raw).toLlmResponse(fallbackModelId = "fallback")

    @Test
    fun `reads content and discards reasoning_content`() {
        val response = map(
            """
            {
              "model": "prism-ml/bonsai-27b",
              "choices": [{
                "index": 0,
                "message": {
                  "role": "assistant",
                  "content": "{\"isMaintenance\":false}",
                  "reasoning_content": "Here's a thinking process: first I should..."
                },
                "finish_reason": "stop"
              }]
            }
            """.trimIndent(),
        )

        // Chain-of-thought KHÔNG được lẫn vào câu trả lời — nếu lọt, parser JSON
        // sẽ nhận rác thay vì payload.
        assertEquals("{\"isMaintenance\":false}", response.text)
        assertEquals("prism-ml/bonsai-27b", response.modelId)
        assertEquals(FinishReason.STOP, response.finishReason)
    }

    @Test
    fun `model id comes from the response, not the requested model`() {
        val response = map("""{"model":"served-by-this","choices":[{"message":{"content":"hi"},"finish_reason":"stop"}]}""")

        assertEquals("served-by-this", response.modelId)
    }

    @Test
    fun `falls back to the requested model when the server omits it`() {
        val response = map("""{"choices":[{"message":{"content":"hi"},"finish_reason":"stop"}]}""")

        assertEquals("fallback", response.modelId)
    }

    @Test
    fun `maps finish reasons`() {
        fun reasonOf(raw: String) =
            map("""{"choices":[{"message":{"content":"x"},"finish_reason":$raw}]}""").finishReason

        assertEquals(FinishReason.STOP, reasonOf("\"stop\""))
        assertEquals(FinishReason.LENGTH, reasonOf("\"length\""))
        assertEquals(FinishReason.REFUSAL, reasonOf("\"content_filter\""))
        assertEquals(FinishReason.OTHER, reasonOf("\"tool_calls\""))
        assertEquals(FinishReason.OTHER, reasonOf("null"))
    }

    @Test
    fun `reports reasoning tokens separately from output tokens`() {
        val response = map(
            """
            {
              "choices": [{"message":{"content":"x"},"finish_reason":"stop"}],
              "usage": {
                "prompt_tokens": 90,
                "completion_tokens": 1976,
                "completion_tokens_details": {"reasoning_tokens": 1869}
              }
            }
            """.trimIndent(),
        )

        assertEquals(90, response.usage?.inputTokens)
        assertEquals(1976, response.usage?.outputTokens)
        // 95% ngân sách token đi vào suy luận — không thấy con số này thì không
        // thể biết vì sao phải đặt trần token cao đến vậy.
        assertEquals(1869, response.usage?.reasoningTokens)
    }

    @Test
    fun `absent usage details leave reasoning tokens null`() {
        val response = map(
            """{"choices":[{"message":{"content":"x"},"finish_reason":"stop"}],"usage":{"prompt_tokens":5,"completion_tokens":7}}""",
        )

        assertEquals(7, response.usage?.outputTokens)
        assertNull(response.usage?.reasoningTokens)
    }

    /**
     * Fixture hồi quy: đây là response THẬT từ LM Studio khi trần token quá thấp
     * cho một reasoning model — toàn bộ 400 token rơi vào `reasoning_content`,
     * `content` rỗng, `finish_reason: length`.
     */
    @Test
    fun `truncated reasoning response fails with a diagnosable error`() {
        val response = map(
            """
            {
              "model": "prism-ml/bonsai-27b",
              "choices": [{
                "index": 0,
                "message": {"role":"assistant","content":"","reasoning_content":"Here's a thinking process..."},
                "finish_reason": "length"
              }],
              "usage": {"prompt_tokens":90,"completion_tokens":400,"completion_tokens_details":{"reasoning_tokens":400}}
            }
            """.trimIndent(),
        )

        val result = response.validated(structured = true)

        val error = result.exceptionOrNull()
        assertTrue("Phải là Truncated, nhận $error", error is LlmException.Truncated)
        // Thông báo phải nói đúng chuyện gì xảy ra, không phải "Unexpected EOF"
        // như khi để JSON rỗng đi tiếp tới parser.
        assertTrue(error!!.message!!.contains("prism-ml/bonsai-27b"))
        assertTrue(error.message!!.contains("400"))
    }

    @Test
    fun `truncated free text is still usable`() {
        val response = map(
            """{"choices":[{"message":{"content":"Tuần này bạn có ba loop decay"},"finish_reason":"length"}]}""",
        )

        // Tóm tắt bị cắt vẫn đọc được; chỉ JSON bị cắt mới là hỏng.
        assertTrue(response.validated(structured = false).isSuccess)
        assertTrue(response.validated(structured = true).isFailure)
    }

    @Test
    fun `content filter surfaces as refusal`() {
        val response = map("""{"choices":[{"message":{"content":"x"},"finish_reason":"content_filter"}]}""")

        assertTrue(response.validated(structured = true).exceptionOrNull() is LlmException.Refused)
    }

    @Test
    fun `blank content fails even when the server reports success`() {
        val response = map("""{"choices":[{"message":{"content":""},"finish_reason":"stop"}]}""")

        assertTrue(response.validated(structured = true).exceptionOrNull() is LlmException.EmptyContent)
    }

    @Test
    fun `empty choices array does not crash`() {
        val response = map("""{"model":"m","choices":[]}""")

        assertEquals("", response.text)
        assertTrue(response.validated(structured = true).exceptionOrNull() is LlmException.EmptyContent)
    }
}
