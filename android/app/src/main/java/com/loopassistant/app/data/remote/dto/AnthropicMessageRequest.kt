package com.loopassistant.app.data.remote.dto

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

@Serializable
data class AnthropicOutputFormat(
    val type: String = "json_schema",
    val json_schema: kotlinx.serialization.json.JsonObject,
)
