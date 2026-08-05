package com.loopassistant.app.data.llm

import com.loopassistant.app.domain.loop.ClassificationOutcome
import com.loopassistant.app.domain.loop.ClassificationSource
import com.loopassistant.app.domain.loop.GrowthLoopCriteria
import com.loopassistant.app.domain.loop.InterventionLevel
import com.loopassistant.app.domain.loop.LoopClassification
import com.loopassistant.app.domain.loop.LoopType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Trung lập với nhà cung cấp: chỉ nhận [LlmResponse] đã chuẩn hoá, không biết
 * JSON này đến từ Anthropic, LM Studio hay Workers AI.
 */
fun parseClassificationResponse(
    json: Json,
    response: LlmResponse,
): Result<ClassificationOutcome> = runCatching {
    val element = json.parseToJsonElement(response.text).unwrapSingletonArray().jsonObject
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
            // Luật cứng của framework: MAINTENANCE không có cấp can thiệp nào
            // (loop-framework.md). Ép ở đây thay vì trông chờ model tuân thủ —
            // cùng nguyên tắc với việc tự suy loopType từ tiêu chí thay vì tin
            // một trường loopType do model trả về.
            interventionLevel = element.nullableString("interventionLevel")
                ?.let(InterventionLevel::valueOf)
                ?.takeIf { loopType != LoopType.MAINTENANCE },
            criteria = criteria,
            // Summary chỉ là phần mô tả — thiếu nó không đáng để vứt bỏ cả
            // phán quyết phân loại, vốn là giá trị chính của lệnh gọi này.
            summary = element.nullableString("summary").orEmpty(),
            // Model THẬT SỰ đã trả lời, không phải hằng số biên dịch — đây là
            // dữ liệu theo dõi chi phí nên nó phải trung thực.
            classifiedByModel = response.modelId,
            source = ClassificationSource.LLM,
        ),
        loopLabel = element.getValue("loopLabel").jsonPrimitive.content,
        matchedLoopId = element.nullableString("matchedLoopId"),
    )
}

/**
 * `[{...}]` bọc quanh một object là câu trả lời đúng bị gói sai hình dạng, nên bóc
 * ra thay vì vứt cả phán quyết đi.
 *
 * Không phải chiều một model cụ thể: đây là kiểu hỏng của model nhỏ tự sinh JSON
 * mà không có structured output ép hình dạng, tức đúng cấu hình LM Studio /
 * Ollama mà app có hỗ trợ. Bake-off đo được `gpt-oss-20b` làm vậy 7 lần ở run 3
 * và 10 lần ở run 4 — lặp lại y hệt qua hai bộ fixture khác nhau, nên là đặc tính
 * chứ không phải nhiễu.
 *
 * CHỈ mảng đúng một phần tử. Mảng nhiều phần tử nghĩa là model hiểu sang việc
 * khác (phân loại nhiều entry một lúc chẳng hạn); đoán lấy phần tử đầu là im lặng
 * gán nhầm phán quyết, tệ hơn hẳn một lệnh gọi hỏng rồi thử lại.
 */
private fun JsonElement.unwrapSingletonArray(): JsonElement =
    (this as? JsonArray)?.singleOrNull() ?: this

/** Trả null cho cả ba trường hợp: thiếu key, JSON null, và chuỗi rỗng */
private fun JsonObject.nullableString(key: String): String? =
    (this[key] as? JsonPrimitive)
        ?.takeIf { it !is JsonNull }
        ?.content
        ?.takeIf { it.isNotBlank() }
