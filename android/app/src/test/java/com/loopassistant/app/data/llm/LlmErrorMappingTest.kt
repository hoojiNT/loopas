package com.loopassistant.app.data.llm

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException

/**
 * Chốt lại ranh giới "retry được / thử lại vô ích".
 *
 * Đây là chỗ đã từng sai: mọi lỗi HTTP đều thành [LlmException.Transport], mà cả
 * hai worker coi Transport là retry được — nên key sai hoặc hết credit sinh ra
 * vòng thử lại vô hạn không ai thấy.
 */
class LlmErrorMappingTest {

    private fun httpError(code: Int, body: String = """{"error":{"message":"nope"}}"""): HttpException =
        HttpException(Response.error<Any>(code, body.toResponseBody("application/json".toMediaType())))

    @Test
    fun `hết credit là lỗi vĩnh viễn`() {
        val mapped = httpError(402).toLlmException()

        assertTrue(mapped is LlmException.OutOfCredit)
        assertTrue(mapped.isTerminal)
    }

    @Test
    fun `key sai là lỗi vĩnh viễn và giữ lại mã HTTP`() {
        listOf(401, 403).forEach { code ->
            val mapped = httpError(code).toLlmException()

            assertTrue("HTTP $code", mapped is LlmException.Unauthorized)
            assertEquals(code, (mapped as LlmException.Unauthorized).status)
            assertTrue(mapped.isTerminal)
        }
    }

    @Test
    fun `rate limit và server sập vẫn được thử lại`() {
        // 429 hết hạn mức, 503 là "không nhà cung cấp nào nhận" của OpenRouter —
        // cả hai đều tự hết, đúng chỗ backoff của WorkManager có tác dụng.
        listOf(429, 500, 502, 503).forEach { code ->
            val mapped = httpError(code).toLlmException()

            assertTrue("HTTP $code", mapped is LlmException.Transport)
            assertFalse("HTTP $code", mapped.isTerminal)
            // Mã HTTP phải sống sót thành field: bake-off phân biệt "schema của ta
            // sai" (400) với "nhà cung cấp đang bận" (429/5xx), và hai thứ đó đòi
            // hai hành động khác hẳn nhau. Đọc mã từ message là đọc chuỗi UI.
            assertEquals("HTTP $code", code, (mapped as LlmException.Transport).status)
        }
    }

    @Test
    fun `lỗi tầng dưới không có mã HTTP nào để giữ`() {
        // null chứ không phải 0: "không có response" khác "server trả về 0".
        val mapped = IOException("timeout").toLlmException()

        assertNull((mapped as LlmException.Transport).status)
    }

    @Test
    fun `lỗi 400 giữ nguyên body vì đó là chỗ duy nhất nói field nào sai`() {
        val mapped = httpError(400, """{"error":{"message":"response_format.json_schema invalid"}}""")
            .toLlmException()

        assertTrue(mapped.message!!.contains("response_format.json_schema invalid"))
    }

    @Test
    fun `mất mạng vẫn được thử lại`() {
        val mapped = IOException("Unable to resolve host").toLlmException()

        assertTrue(mapped is LlmException.Transport)
        assertFalse(mapped.isTerminal)
    }

    @Test
    fun `content rỗng được thử lại, response bị cắt thì không`() {
        // Reasoning model có thể đốt hết token vào chain-of-thought lần này rồi trả
        // lời bình thường ở lần sau; còn chạm trần token thì lần nào cũng chạm.
        assertFalse(LlmException.EmptyContent("m").isTerminal)
        assertTrue(LlmException.Truncated("m", 1024).isTerminal)
    }

    @Test
    fun `LlmException đi qua nguyên vẹn, không bị bọc thêm một lớp`() {
        val original = LlmException.NotConfigured()

        assertEquals(original, original.toLlmException())
    }
}
