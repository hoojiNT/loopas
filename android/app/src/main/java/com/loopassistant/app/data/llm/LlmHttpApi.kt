package com.loopassistant.app.data.llm

import com.loopassistant.app.data.llm.dto.ChatCompletionRequest
import com.loopassistant.app.data.llm.dto.ChatCompletionResponse
import com.loopassistant.app.data.remote.dto.AnthropicMessageRequest
import com.loopassistant.app.data.remote.dto.AnthropicMessageResponse
import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.HeaderMap
import retrofit2.http.POST
import retrofit2.http.Url

/**
 * Cả URL lẫn header đều là tham số, không phải cấu hình lúc dựng Retrofit.
 *
 * Retrofit cố định `baseUrl` tại thời điểm build, nhưng người dùng đổi được nhà
 * cung cấp trong Settings — dùng [Url] để truyền URL tuyệt đối, và [HeaderMap]
 * vì mỗi nhà cung cấp xác thực một kiểu (`x-api-key` + `anthropic-version` với
 * Anthropic, `Authorization: Bearer` với OpenAI-compatible).
 */
interface AnthropicHttpApi {
    @POST
    suspend fun createMessage(
        @Url url: String,
        @HeaderMap headers: Map<String, String>,
        @Body request: AnthropicMessageRequest,
    ): AnthropicMessageResponse
}

interface OpenAiCompatHttpApi {
    @POST
    suspend fun chatCompletions(
        @Url url: String,
        @HeaderMap headers: Map<String, String>,
        @Body request: ChatCompletionRequest,
    ): ChatCompletionResponse
}

/**
 * Riêng của OpenRouter, không thuộc giao thức OpenAI: `GET /api/v1/key` trả về
 * hạn mức còn lại của chính key đang dùng.
 *
 * Sổ `llm_calls` chỉ là cận dưới (xem [com.loopassistant.app.data.repository.LlmCallLedger]);
 * đây mới là con số nhà cung cấp công nhận.
 */
interface OpenRouterHttpApi {
    @GET
    suspend fun key(
        @Url url: String,
        @HeaderMap headers: Map<String, String>,
    ): OpenRouterKeyResponse
}

@Serializable
data class OpenRouterKeyResponse(val data: OpenRouterKeyData? = null)

@Serializable
data class OpenRouterKeyData(
    /** Tổng credit đã tiêu bằng key này, USD */
    val usage: Double? = null,
    /** Trần của key. Null nghĩa là không giới hạn riêng — dùng chung số dư tài khoản. */
    val limit: Double? = null,
    /** Còn lại bao nhiêu. Null khi `limit` null. */
    val limit_remaining: Double? = null,
)
