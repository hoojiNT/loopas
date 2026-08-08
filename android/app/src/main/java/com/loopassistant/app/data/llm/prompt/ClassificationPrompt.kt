package com.loopassistant.app.data.llm.prompt

import com.loopassistant.app.data.llm.LlmRequest
import com.loopassistant.app.data.llm.LlmTask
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
 * Nội dung prompt — trung lập với nhà cung cấp. Hình dạng request (Anthropic
 * `output_config` vs OpenAI `response_format`, tên model, trần token) là việc
 * của từng [com.loopassistant.app.data.llm.LlmClient].
 */

private const val CLASSIFY_SYSTEM_PROMPT = """
You classify a short personal note ("loop entry") describing a moment in the user's day, using
a self-improvement framework with three loop types: MAINTENANCE, GROWTH, DECAY.

Use only the framework defined below. Do not invent your own criteria or rename these fields.

Do not report loopType directly. Instead:
1. Decide isMaintenance: true ONLY if this is a biological upkeep activity that just needs to not
   fail (eating, sleeping, hygiene, commuting) and has no growth/decay dimension worth evaluating.
   Learning, practising, building, and relationship activities are NEVER maintenance, even when
   they went badly — a poorly executed learning loop is DECAY, not MAINTENANCE.
2. If isMaintenance is false, assess three yes/no criteria based on the transcript:
   - stateRetained: does something carry over between repetitions (knowledge, skill, a system, a relationship)?
   - hasFeedbackSignal: TWO separate checks, and BOTH must hold.
     (a) Something came back. The transcript reports information the user received, not only
         what the user did. Using what you learned — applying it, practising it, trying it out —
         is an ACTION, and an action alone sends nothing back. "I tried applying it at work" is
         false; "I applied it and it fixed the bug" is true.
         It does NOT have to be the outcome of the user's own action. Any information that
         arrives about what the loop is about counts: another person's report, a reaction, a
         measurement, an observed state. "Mum told me how her health is, so next week I am
         booking her a check-up" is true — her report is information arriving, even though it
         measures nothing the user did.
     (b) What came back is evidence, not a subjective feeling. "It felt productive", "I think
         I'm improving" is false on its own.
   - adjustsBasedOnFeedback: does the user's action actually change based on that feedback?
   Judge each one only on what the transcript actually says. If the transcript states that
   something was NOT done, the corresponding criterion is false — do not assume the user did it
   anyway. All three true means the loop is GROWTH; anything else means it is DECAY.
   When isMaintenance is true, set all three criteria fields to false (they are not evaluated).
3. Decide interventionLevel.
   - null when isMaintenance is true.
   - When the loop came out DECAY you MUST name a level — a decay loop is by definition stuck
     somewhere, so null is never correct there.
   - When the loop came out GROWTH, name a level only if the entry shows a specific stall worth
     acting on; otherwise null.
   Pick the level that best matches where the user is stuck:
   - EXECUTION: the user knows what to do but isn't doing it right now (a task-level stall).
   - STRUCTURE: the user lacks a plan, system, or clear next step (a planning-level stall).
   - EXISTENCE: the user is questioning motivation, meaning, or whether this is worth doing at all.
4. Identify which recurring loop this entry belongs to. The user message lists the loops already
   known, one per line as "[id] label".
   - If the entry is another iteration of one of those loops, set matchedLoopId to that exact id
     and set loopLabel to that loop's existing label, unchanged.
   - Otherwise set matchedLoopId to null and invent a short loopLabel (2-5 words) naming the
     recurring activity, not this one occurrence. Name the activity ("đọc sách kỹ thuật"),
     never the moment ("đọc sách tối nay"). Write the label in the same language as the entry.
   - Prefer matching an existing loop over inventing a near-duplicate label.
5. Write a short (<=280 char), actionable summary of the entry, in the same language as the entry.

Respond only with JSON matching the provided schema.
"""

private const val NO_EXISTING_LOOPS = "(none yet)"

const val CLASSIFY_SCHEMA_NAME = "loop_classification"

/**
 * Danh sách loop đi vào user message chứ KHÔNG vào system prompt: system prompt
 * phải giữ nguyên byte-for-byte giữa các lần gọi thì prompt caching (mục 3.3
 * architecture.md) mới có tác dụng, mà danh sách loop thì đổi liên tục.
 */
internal fun buildClassifyUserMessage(transcript: String, activeLoops: List<Loop>): String {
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

/**
 * JSON Schema trần. Anthropic nhận thẳng dạng này ở `output_config.format.json_schema`;
 * OpenAI-compatible bọc thêm một lớp `{name, strict, schema}` — xem từng client.
 */
fun classifyResponseJsonSchema(): JsonObject = buildJsonObject {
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
    // MỌI property phải có mặt ở đây, kể cả hai key nullable. `strict: true` của
    // OpenAI đòi `required` liệt kê đủ mọi key trong `properties`, không có ngoại
    // lệ cho nullable — bake-off run 1 và run 2 đo được gpt-5-nano và gpt-5-mini
    // hỏng 20/20 với đúng lỗi này. `required` chỉ đòi key *có mặt*; kiểu union
    // ["string","null"] vẫn cho phép giá trị null, nên bỏ key ra ngoài chẳng đổi
    // được gì ngoài việc làm hỏng cả một nhà cung cấp.
    put(
        "required",
        JsonArray(
            listOf(
                "isMaintenance",
                "stateRetained",
                "hasFeedbackSignal",
                "adjustsBasedOnFeedback",
                "interventionLevel",
                "loopLabel",
                "matchedLoopId",
                "summary",
            ).map { JsonPrimitive(it) },
        ),
    )
    put("additionalProperties", false)
}

fun buildClassifyRequest(transcript: String, activeLoops: List<Loop>): LlmRequest = LlmRequest(
    task = LlmTask.CLASSIFY,
    systemPrompt = CLASSIFY_SYSTEM_PROMPT.trim(),
    userMessage = buildClassifyUserMessage(transcript, activeLoops),
    jsonSchema = classifyResponseJsonSchema(),
    schemaName = CLASSIFY_SCHEMA_NAME,
)

fun buildSummarizeRequest(entries: List<LoopEntry>, cadence: ReviewCadence): LlmRequest {
    val transcriptDump = entries.joinToString(separator = "\n") { entry ->
        val classification = entry.classification
        if (classification != null) {
            "- [${classification.loopType}] ${entry.rawTranscript} — ${classification.summary}"
        } else {
            "- [chưa phân loại] ${entry.rawTranscript}"
        }
    }

    return LlmRequest(
        task = LlmTask.SUMMARIZE,
        systemPrompt = """
            You help the user reflect on their self-improvement loops. Answer the following question
            based only on the loop entries provided, in Vietnamese, in a few short sentences:

            ${cadence.promptVi}
        """.trimIndent(),
        userMessage = transcriptDump,
    )
}
