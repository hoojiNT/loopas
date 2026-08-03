package com.loopassistant.app.data.remote

import com.loopassistant.app.data.remote.dto.AnthropicMessage
import com.loopassistant.app.data.remote.dto.AnthropicMessageRequest
import com.loopassistant.app.data.remote.dto.AnthropicOutputConfig
import com.loopassistant.app.data.remote.dto.AnthropicOutputFormat
import com.loopassistant.app.domain.loop.InterventionLevel
import com.loopassistant.app.domain.loop.Loop
import com.loopassistant.app.domain.loop.LoopEntry
import com.loopassistant.app.domain.loop.ReviewCadence
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Model tier for Phase 1 classification: cheap/fast Haiku, per the architecture's
 * cost-tiering strategy. Escalate to Sonnet only for cross-entry summarization.
 */
const val CLASSIFICATION_MODEL = "claude-haiku-4-5"

/** Used for [buildSummarizeRequest] — needs to detect patterns across many entries. */
const val SUMMARIZATION_MODEL = "claude-sonnet-4-5"

private const val CLASSIFY_SYSTEM_PROMPT = """
You classify a short personal note ("loop entry") describing a moment in the user's day, using
a self-improvement framework with three loop types: MAINTENANCE, GROWTH, DECAY.

Do not report loopType directly. Instead:
1. Decide isMaintenance: true if this is a maintenance activity that just needs to not fail
   (eating, sleeping, hygiene) and has no growth/decay dimension worth evaluating.
2. If isMaintenance is false, assess three yes/no criteria based on the transcript:
   - stateRetained: does something carry over between repetitions (knowledge, skill, a system, a relationship)?
   - hasFeedbackSignal: is there real evidence of outcome, not just a subjective feeling?
   - adjustsBasedOnFeedback: does the user's action actually change based on that feedback?
   All three true means the loop is GROWTH; anything else means it is DECAY. When isMaintenance
   is true, set all three criteria fields to false (they are not evaluated).
3. Decide interventionLevel — null if isMaintenance is true, otherwise pick the level that best
   matches where the user is stuck:
   - EXECUTION: the user knows what to do but isn't doing it right now (a task-level stall).
   - STRUCTURE: the user lacks a plan, system, or clear next step (a planning-level stall).
   - EXISTENCE: the user is questioning motivation, meaning, or whether this is worth doing at all.
4. Identify which recurring loop this entry belongs to. The user message lists the loops already
   known, one per line as "[id] label".
   - If the entry is another iteration of one of those loops, set matchedLoopId to that exact id
     and set loopLabel to that loop's existing label, unchanged.
   - Otherwise set matchedLoopId to null and invent a short loopLabel (2-5 words) naming the
     recurring activity, not this one occurrence. Name the activity ("đọc sách kỹ thuật"),
     never the moment ("đọc sách tối nay").
   - Prefer matching an existing loop over inventing a near-duplicate label.
5. Write a short (<=280 char), actionable summary of the entry.

Respond only with JSON matching the provided schema.
"""

private const val NO_EXISTING_LOOPS = "(none yet)"

/**
 * Danh sách loop đi vào user message chứ KHÔNG vào system prompt: system prompt
 * phải giữ nguyên byte-for-byte giữa các lần gọi thì prompt caching (mục 3.3
 * architecture.md) mới có tác dụng, mà danh sách loop thì đổi liên tục.
 */
private fun buildClassifyUserMessage(transcript: String, activeLoops: List<Loop>): String {
    val loopList = activeLoops
        .takeIf { it.isNotEmpty() }
        ?.joinToString(separator = "\n") { "[${it.id}] ${it.label}" }
        ?: NO_EXISTING_LOOPS

    return """
        Known loops:
        $loopList

        Entry:
        $transcript
    """.trimIndent()
}

private fun classifyResponseJsonSchema(): JsonObject = buildJsonObject {
    put("type", "object")
    put("properties", buildJsonObject {
        put("isMaintenance", buildJsonObject { put("type", "boolean") })
        put("stateRetained", buildJsonObject { put("type", "boolean") })
        put("hasFeedbackSignal", buildJsonObject { put("type", "boolean") })
        put("adjustsBasedOnFeedback", buildJsonObject { put("type", "boolean") })
        put("interventionLevel", buildJsonObject {
            put("type", JsonArray(listOf(JsonPrimitive("string"), JsonPrimitive("null"))))
            put(
                "enum",
                JsonArray(InterventionLevel.entries.map { JsonPrimitive(it.name) } + JsonNull),
            )
        })
        put("loopLabel", buildJsonObject {
            put("type", "string")
            put("maxLength", 60)
        })
        put("matchedLoopId", buildJsonObject {
            put("type", JsonArray(listOf(JsonPrimitive("string"), JsonPrimitive("null"))))
        })
        put("summary", buildJsonObject {
            put("type", "string")
            put("maxLength", 280)
        })
    })
    put(
        "required",
        JsonArray(
            listOf(
                "isMaintenance",
                "stateRetained",
                "hasFeedbackSignal",
                "adjustsBasedOnFeedback",
                "loopLabel",
                "summary",
            ).map { JsonPrimitive(it) },
        ),
    )
    put("additionalProperties", false)
}

fun buildClassificationRequest(
    transcript: String,
    activeLoops: List<Loop>,
): AnthropicMessageRequest = AnthropicMessageRequest(
    model = CLASSIFICATION_MODEL,
    max_tokens = 512,
    system = CLASSIFY_SYSTEM_PROMPT.trim(),
    messages = listOf(
        AnthropicMessage(role = "user", content = buildClassifyUserMessage(transcript, activeLoops)),
    ),
    output_config = AnthropicOutputConfig(
        format = AnthropicOutputFormat(json_schema = classifyResponseJsonSchema()),
    ),
)

fun buildSummarizeRequest(entries: List<LoopEntry>, cadence: ReviewCadence): AnthropicMessageRequest {
    val system = """
        You help the user reflect on their self-improvement loops. Answer the following question
        based only on the loop entries provided, in Vietnamese, in a few short sentences:

        ${cadence.promptVi}
    """.trimIndent()

    val transcriptDump = entries.joinToString(separator = "\n") { entry ->
        val classification = entry.classification
        if (classification != null) {
            "- [${classification.loopType}] ${entry.rawTranscript} — ${classification.summary}"
        } else {
            "- [chưa phân loại] ${entry.rawTranscript}"
        }
    }

    return AnthropicMessageRequest(
        model = SUMMARIZATION_MODEL,
        max_tokens = 1024,
        system = system,
        messages = listOf(AnthropicMessage(role = "user", content = transcriptDump)),
    )
}
