package com.loopassistant.app.data.remote

import com.loopassistant.app.data.remote.dto.AnthropicMessageResponse
import com.loopassistant.app.domain.loop.GrowthLoopCriteria
import com.loopassistant.app.domain.loop.InterventionLevel
import com.loopassistant.app.domain.loop.LoopClassification
import com.loopassistant.app.domain.loop.LoopType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

fun parseClassificationResponse(json: Json, response: AnthropicMessageResponse): Result<LoopClassification> {
    if (response.stop_reason == "refusal") {
        return Result.failure(IllegalStateException("Claude refused to classify this entry."))
    }
    val text = response.content.firstOrNull { it.type == "text" }?.text
        ?: return Result.failure(IllegalStateException("No text content block in Anthropic response."))

    return runCatching {
        val element = json.parseToJsonElement(text).jsonObject
        val isMaintenance = element.getValue("isMaintenance").jsonPrimitive.boolean
        val criteria = GrowthLoopCriteria(
            stateRetained = element.getValue("stateRetained").jsonPrimitive.boolean,
            hasFeedbackSignal = element.getValue("hasFeedbackSignal").jsonPrimitive.boolean,
            adjustsBasedOnFeedback = element.getValue("adjustsBasedOnFeedback").jsonPrimitive.boolean,
        )
        val loopType = if (isMaintenance) LoopType.MAINTENANCE else criteria.resolveLoopType()
        val interventionLevel = (element["interventionLevel"] as? JsonPrimitive)
            ?.takeIf { it !is JsonNull }
            ?.let { InterventionLevel.valueOf(it.content) }

        LoopClassification(
            loopType = loopType,
            interventionLevel = interventionLevel,
            criteria = criteria,
            summary = element.getValue("summary").jsonPrimitive.content,
            classifiedByModel = CLASSIFICATION_MODEL,
        )
    }
}
