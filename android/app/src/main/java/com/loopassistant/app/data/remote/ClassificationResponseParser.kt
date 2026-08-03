package com.loopassistant.app.data.remote

import com.loopassistant.app.data.remote.dto.AnthropicMessageResponse
import com.loopassistant.app.domain.loop.ClassificationResult
import com.loopassistant.app.domain.loop.InterventionLevel
import com.loopassistant.app.domain.loop.LoopType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

fun parseClassificationResponse(json: Json, response: AnthropicMessageResponse): Result<ClassificationResult> {
    if (response.stop_reason == "refusal") {
        return Result.failure(IllegalStateException("Claude refused to classify this entry."))
    }
    val text = response.content.firstOrNull { it.type == "text" }?.text
        ?: return Result.failure(IllegalStateException("No text content block in Anthropic response."))

    return runCatching {
        val element = json.parseToJsonElement(text).jsonObject
        ClassificationResult(
            loopType = LoopType.valueOf(element.getValue("loopType").jsonPrimitive.content),
            interventionLevel = InterventionLevel.valueOf(element.getValue("interventionLevel").jsonPrimitive.content),
            summary = element.getValue("summary").jsonPrimitive.content,
        )
    }
}
