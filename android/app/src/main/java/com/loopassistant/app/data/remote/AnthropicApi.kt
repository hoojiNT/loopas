package com.loopassistant.app.data.remote

import com.loopassistant.app.data.remote.dto.AnthropicMessageRequest
import com.loopassistant.app.data.remote.dto.AnthropicMessageResponse
import retrofit2.http.Body
import retrofit2.http.POST

interface AnthropicApi {
    @POST("v1/messages")
    suspend fun createMessage(@Body request: AnthropicMessageRequest): AnthropicMessageResponse
}
