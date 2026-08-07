package com.loopassistant.app.data.llm

import com.loopassistant.app.domain.loop.ClassificationSource
import com.loopassistant.app.domain.loop.InterventionLevel
import com.loopassistant.app.domain.loop.LoopType
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassificationResponseParserTest {

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    private fun parse(payload: String, modelId: String = "claude-haiku-4-5") =
        parseClassificationResponse(
            json,
            LlmResponse(text = payload, modelId = modelId, finishReason = FinishReason.STOP),
        )

    @Test
    fun `all three criteria true resolves to GROWTH`() {
        val outcome = parse(
            """
            {"isMaintenance":false,"stateRetained":true,"hasFeedbackSignal":true,
             "adjustsBasedOnFeedback":true,"interventionLevel":null,
             "loopLabel":"đọc sách kỹ thuật","matchedLoopId":null,"summary":"Có ghi chú và áp dụng lại"}
            """.trimIndent(),
        ).getOrThrow()

        assertEquals(LoopType.GROWTH, outcome.classification.loopType)
        assertEquals("đọc sách kỹ thuật", outcome.loopLabel)
        assertNull(outcome.matchedLoopId)
    }

    @Test
    fun `one missing criterion resolves to DECAY`() {
        val outcome = parse(
            """
            {"isMaintenance":false,"stateRetained":true,"hasFeedbackSignal":false,
             "adjustsBasedOnFeedback":true,"interventionLevel":"STRUCTURE",
             "loopLabel":"đọc sách","summary":"Thiếu tín hiệu phản hồi"}
            """.trimIndent(),
        ).getOrThrow()

        assertEquals(LoopType.DECAY, outcome.classification.loopType)
        assertEquals(InterventionLevel.STRUCTURE, outcome.classification.interventionLevel)
    }

    @Test
    fun `isMaintenance overrides the criteria`() {
        val outcome = parse(
            """
            {"isMaintenance":true,"stateRetained":false,"hasFeedbackSignal":false,
             "adjustsBasedOnFeedback":false,"interventionLevel":null,
             "loopLabel":"ăn trưa","summary":"Bữa trưa bình thường"}
            """.trimIndent(),
        ).getOrThrow()

        assertEquals(LoopType.MAINTENANCE, outcome.classification.loopType)
        assertNull(outcome.classification.interventionLevel)
    }

    @Test
    fun `maintenance drops an intervention level the model wrongly supplied`() {
        // Luật cứng của framework: MAINTENANCE không cần cấp can thiệp nào.
        // Model nhỏ hay vi phạm chỗ này, nên ép ở parser thay vì tin prompt.
        val outcome = parse(
            """
            {"isMaintenance":true,"stateRetained":false,"hasFeedbackSignal":false,
             "adjustsBasedOnFeedback":false,"interventionLevel":"EXECUTION",
             "loopLabel":"ăn trưa","summary":"x"}
            """.trimIndent(),
        ).getOrThrow()

        assertEquals(LoopType.MAINTENANCE, outcome.classification.loopType)
        assertNull(outcome.classification.interventionLevel)
    }

    @Test
    fun `non-maintenance keeps the intervention level the model supplied`() {
        val outcome = parse(
            """
            {"isMaintenance":false,"stateRetained":true,"hasFeedbackSignal":true,
             "adjustsBasedOnFeedback":true,"interventionLevel":"EXECUTION",
             "loopLabel":"x","summary":"y"}
            """.trimIndent(),
        ).getOrThrow()

        // GROWTH được phép có cấp can thiệp — "đang phát triển nhưng thực thi
        // chưa tốt" là trạng thái hợp lệ trong framework.
        assertEquals(LoopType.GROWTH, outcome.classification.loopType)
        assertEquals(InterventionLevel.EXECUTION, outcome.classification.interventionLevel)
    }

    @Test
    fun `classifiedByModel records the model that actually answered`() {
        val outcome = parse(
            """
            {"isMaintenance":false,"stateRetained":true,"hasFeedbackSignal":true,
             "adjustsBasedOnFeedback":true,"loopLabel":"x","summary":"y"}
            """.trimIndent(),
            modelId = "prism-ml/bonsai-27b",
        ).getOrThrow()

        // Trước đây đây là hằng số biên dịch CLASSIFICATION_MODEL, tức nó nói dối
        // ngay khi provider đổi. Cột này phục vụ theo dõi chi phí nên phải thật.
        assertEquals("prism-ml/bonsai-27b", outcome.classification.classifiedByModel)
        assertEquals(ClassificationSource.LLM, outcome.classification.source)
    }

    @Test
    fun `blank summary does not fail the whole classification`() {
        val outcome = parse(
            """
            {"isMaintenance":false,"stateRetained":true,"hasFeedbackSignal":true,
             "adjustsBasedOnFeedback":true,"loopLabel":"x","summary":""}
            """.trimIndent(),
        ).getOrThrow()

        assertEquals("", outcome.classification.summary)
        assertEquals(LoopType.GROWTH, outcome.classification.loopType)
    }

    @Test
    fun `object wrapped in a one-element array is unwrapped`() {
        // Kiểu hỏng đo được ở bake-off: gpt-oss-20b trả `[{...}]` 7 lần ở run 3 và
        // 10 lần ở run 4. Cùng kiểu hỏng với model nhỏ chạy local, vốn là cấu hình
        // app có hỗ trợ — nên đỡ ở parser chứ không loại model.
        val outcome = parse(
            """
            [{"isMaintenance":false,"stateRetained":true,"hasFeedbackSignal":true,
              "adjustsBasedOnFeedback":true,"loopLabel":"chạy bộ","summary":"y"}]
            """.trimIndent(),
        ).getOrThrow()

        assertEquals(LoopType.GROWTH, outcome.classification.loopType)
        assertEquals("chạy bộ", outcome.loopLabel)
    }

    @Test
    fun `array of several objects still fails`() {
        // Nhiều phần tử nghĩa là model hiểu sang việc khác. Lấy bừa phần tử đầu là
        // im lặng gán nhầm phán quyết cho entry — tệ hơn hẳn một lần hỏng rồi
        // ClassifyWorker thử lại.
        assertTrue(
            parse(
                """
                [{"isMaintenance":false,"stateRetained":true,"hasFeedbackSignal":true,
                  "adjustsBasedOnFeedback":true,"loopLabel":"a","summary":""},
                 {"isMaintenance":true,"stateRetained":false,"hasFeedbackSignal":false,
                  "adjustsBasedOnFeedback":false,"loopLabel":"b","summary":""}]
                """.trimIndent(),
            ).isFailure,
        )
    }

    @Test
    fun `malformed json fails rather than throwing`() {
        assertTrue(parse("not json at all").isFailure)
    }

    @Test
    fun `missing required field fails rather than throwing`() {
        assertTrue(parse("""{"isMaintenance":false}""").isFailure)
    }
}
