package com.loopassistant.app.data.llm

import com.loopassistant.app.data.llm.dto.ChatCompletionRequest
import com.loopassistant.app.data.llm.dto.ChatCompletionResponse
import com.loopassistant.app.data.remote.dto.AnthropicMessageRequest
import com.loopassistant.app.data.remote.dto.AnthropicMessageResponse
import retrofit2.http.Body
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
