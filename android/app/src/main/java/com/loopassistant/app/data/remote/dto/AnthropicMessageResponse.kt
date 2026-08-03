package com.loopassistant.app.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class AnthropicMessageResponse(
    val content: List<AnthropicContentBlock> = emptyList(),
    /** Model thật sự đã trả lời — có thể khác model được yêu cầu */
    val model: String? = null,
    val stop_reason: String? = null,
    val usage: AnthropicUsage? = null,
)

@Serializable
data class AnthropicContentBlock(
    val type: String,
    val text: String? = null,
)

@Serializable
data class AnthropicUsage(
    val input_tokens: Int = 0,
    val output_tokens: Int = 0,
)
