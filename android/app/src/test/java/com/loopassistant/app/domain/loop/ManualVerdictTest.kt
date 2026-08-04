package com.loopassistant.app.domain.loop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ManualVerdictTest {

    @Test
    fun `all three criteria make it growth`() {
        val verdict = ManualVerdict.EMPTY.withAllCriteria()

        assertEquals(LoopType.GROWTH, verdict.loopType)
        assertEquals(LoopType.GROWTH, verdict.toClassification().loopType)
    }

    @Test
    fun `missing one criterion is decay, not half growth`() {
        val verdict = ManualVerdict.EMPTY.copy(
            criteria = GrowthLoopCriteria(
                stateRetained = true,
                hasFeedbackSignal = true,
                adjustsBasedOnFeedback = false,
            ),
        )

        assertEquals(LoopType.DECAY, verdict.loopType)
    }

    @Test
    fun `maintenance overrides the criteria dimension entirely`() {
        // MAINTENANCE nằm ngoài chiều growth/decay: ba tiêu chí đều đúng cũng
        // không kéo nó thành GROWTH được.
        val verdict = ManualVerdict.EMPTY.withAllCriteria().copy(isMaintenance = true)

        assertEquals(LoopType.MAINTENANCE, verdict.loopType)
    }

    @Test
    fun `maintenance drops the intervention level, same rule as the LLM path`() {
        val classification = ManualVerdict.EMPTY
            .copy(isMaintenance = true, interventionLevel = InterventionLevel.STRUCTURE)
            .toClassification()

        assertNull(classification.interventionLevel)
    }

    @Test
    fun `non-maintenance keeps the intervention level`() {
        val classification = ManualVerdict.EMPTY
            .copy(interventionLevel = InterventionLevel.EXISTENCE)
            .toClassification()

        assertEquals(InterventionLevel.EXISTENCE, classification.interventionLevel)
    }

    @Test
    fun `hand written verdict is marked USER with no model attributed`() {
        // `source` là cột duy nhất đánh dấu entry đã phân loại, còn
        // classifiedByModel chỉ phục vụ theo dõi chi phí — gán tên model cho một
        // phán quyết không tốn token nào là báo cáo sai chi phí.
        val classification = ManualVerdict.EMPTY.withAllCriteria().toClassification()

        assertEquals(ClassificationSource.USER, classification.source)
        assertNull(classification.classifiedByModel)
    }

    @Test
    fun `summary is trimmed and may be blank`() {
        val classification = ManualVerdict.EMPTY.copy(summary = "  ghi chú  ").toClassification()
        assertEquals("ghi chú", classification.summary)

        assertEquals("", ManualVerdict.EMPTY.toClassification().summary)
    }

    @Test
    fun `reopening an existing verdict round trips it`() {
        val original = LoopClassification(
            loopType = LoopType.DECAY,
            interventionLevel = InterventionLevel.EXECUTION,
            criteria = GrowthLoopCriteria(
                stateRetained = true,
                hasFeedbackSignal = false,
                adjustsBasedOnFeedback = false,
            ),
            summary = "chạy nhanh một thứ sai",
            classifiedByModel = "claude-haiku",
            source = ClassificationSource.LLM,
        )

        val reopened = ManualVerdict.from(original).toClassification()

        assertEquals(original.loopType, reopened.loopType)
        assertEquals(original.interventionLevel, reopened.interventionLevel)
        assertEquals(original.criteria, reopened.criteria)
        assertEquals(original.summary, reopened.summary)
        // Sửa tay rồi thì thẩm quyền chuyển về người dùng, kể cả khi không đổi gì.
        assertEquals(ClassificationSource.USER, reopened.source)
        assertNull(reopened.classifiedByModel)
    }

    @Test
    fun `reopening a maintenance verdict keeps its criteria visible`() {
        // Bỏ cờ duy trì phải thấy lại đúng thứ model đã suy ra, không phải bảng trắng.
        val maintenance = LoopClassification(
            loopType = LoopType.MAINTENANCE,
            interventionLevel = null,
            criteria = GrowthLoopCriteria(
                stateRetained = true,
                hasFeedbackSignal = true,
                adjustsBasedOnFeedback = true,
            ),
            summary = "",
            classifiedByModel = "claude-haiku",
            source = ClassificationSource.LLM,
        )

        val reopened = ManualVerdict.from(maintenance)

        assertEquals(LoopType.MAINTENANCE, reopened.loopType)
        assertEquals(LoopType.GROWTH, reopened.copy(isMaintenance = false).loopType)
    }

    private fun ManualVerdict.withAllCriteria() = copy(
        criteria = GrowthLoopCriteria(
            stateRetained = true,
            hasFeedbackSignal = true,
            adjustsBasedOnFeedback = true,
        ),
    )
}
