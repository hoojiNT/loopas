package com.loopassistant.app.data.remote

import com.loopassistant.app.data.remote.dto.AnthropicMessageResponse
import com.loopassistant.app.domain.loop.ClassificationOutcome
import com.loopassistant.app.domain.loop.ClassificationSource
import com.loopassistant.app.domain.loop.GrowthLoopCriteria
import com.loopassistant.app.domain.loop.InterventionLevel
import com.loopassistant.app.domain.loop.LoopClassification
import com.loopassistant.app.domain.loop.LoopType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

fun parseClassificationResponse(
    json: Json,
    response: AnthropicMessageResponse,
): Result<ClassificationOutcome> {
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

        ClassificationOutcome(
            classification = LoopClassification(
                loopType = loopType,
                interventionLevel = element.nullableString("interventionLevel")
                    ?.let(InterventionLevel::valueOf),
                criteria = criteria,
                // Summary chỉ là phần mô tả — thiếu nó không đáng để vứt bỏ cả
                // phán quyết phân loại, vốn là giá trị chính của lệnh gọi này.
                summary = element.nullableString("summary").orEmpty(),
                classifiedByModel = CLASSIFICATION_MODEL,
                source = ClassificationSource.LLM,
            ),
            loopLabel = element.getValue("loopLabel").jsonPrimitive.content,
            matchedLoopId = element.nullableString("matchedLoopId"),
        )
    }
}

/** Trả null cho cả ba trường hợp: thiếu key, JSON null, và chuỗi rỗng */
private fun JsonObject.nullableString(key: String): String? =
    (this[key] as? JsonPrimitive)
        ?.takeIf { it !is JsonNull }
        ?.content
        ?.takeIf { it.isNotBlank() }
