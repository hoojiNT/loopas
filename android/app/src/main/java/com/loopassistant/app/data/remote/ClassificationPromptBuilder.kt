package com.loopassistant.app.data.remote

import com.loopassistant.app.data.remote.dto.AnthropicMessage
import com.loopassistant.app.data.remote.dto.AnthropicMessageRequest
import com.loopassistant.app.data.remote.dto.AnthropicOutputConfig
import com.loopassistant.app.data.remote.dto.AnthropicOutputFormat
import com.loopassistant.app.domain.loop.InterventionLevel
import com.loopassistant.app.domain.loop.LoopType
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Model tier for Phase 1 classification: cheap/fast Haiku, per the architecture's
 * cost-tiering strategy. Escalate to Sonnet only for cross-entry summarization (later).
 */
private const val CLASSIFICATION_MODEL = "claude-haiku-4-5"

private const val SYSTEM_PROMPT = """
You classify a short personal note ("loop entry") describing a moment where the user got stuck.
Classify it into exactly one loopType and exactly one interventionLevel, and write a short (<=280 char), actionable summary.

interventionLevel meanings:
- EXECUTION: the user knows what to do but isn't doing it right now (a task-level stall).
- STRUCTURE: the user lacks a plan, system, or clear next step (a planning-level stall).
- EXISTENCE: the user is questioning motivation, meaning, or whether this is worth doing at all (a purpose-level stall).

Respond only with JSON matching the provided schema.
"""

/**
 * Mirrors shared/schema/classify-response.json — kept in sync by hand in Phase 1;
 * Phase 2+ can codegen this from the shared schema file instead.
 */
private fun classifyResponseJsonSchema(): JsonObject = buildJsonObject {
    put("type", "object")
    put("properties", buildJsonObject {
        put("loopType", buildJsonObject {
            put("type", "string")
            put("enum", JsonArray(LoopType.entries.map { JsonPrimitive(it.name) }))
        })
        put("interventionLevel", buildJsonObject {
            put("type", "string")
            put("enum", JsonArray(InterventionLevel.entries.map { JsonPrimitive(it.name) }))
        })
        put("summary", buildJsonObject {
            put("type", "string")
            put("maxLength", 280)
        })
    })
    put("required", JsonArray(listOf("loopType", "interventionLevel", "summary").map { JsonPrimitive(it) }))
    put("additionalProperties", false)
}

fun buildClassificationRequest(transcript: String): AnthropicMessageRequest = AnthropicMessageRequest(
    model = CLASSIFICATION_MODEL,
    max_tokens = 512,
    system = SYSTEM_PROMPT.trim(),
    messages = listOf(AnthropicMessage(role = "user", content = transcript)),
    output_config = AnthropicOutputConfig(
        format = AnthropicOutputFormat(json_schema = classifyResponseJsonSchema()),
    ),
)
