package com.loopassistant.app.data.remote.dto

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

@Serializable
data class AnthropicMessageRequest(
    val model: String,
    val max_tokens: Int,
    val system: String,
    val messages: List<AnthropicMessage>,
    val output_config: AnthropicOutputConfig? = null,
)

@Serializable
data class AnthropicMessage(
    val role: String,
    val content: String,
)

@Serializable
data class AnthropicOutputConfig(
    val format: AnthropicOutputFormat,
)

/**
 * [EncodeDefault] là bắt buộc: kotlinx.serialization mặc định bỏ qua field mang
 * giá trị mặc định, nên `type` sẽ biến mất khỏi JSON gửi đi và server từ chối
 * request. Cùng một cái bẫy với `ResponseFormat` bên OpenAI-compatible.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class AnthropicOutputFormat(
    @EncodeDefault val type: String = "json_schema",
    val json_schema: kotlinx.serialization.json.JsonObject,
)
