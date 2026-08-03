package com.loopassistant.app.domain.loop

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoopEntryTest {

    @Test
    fun `entry with null classification is unclassified`() {
        val entry = LoopEntry(
            id = "1",
            createdAt = Instant.EPOCH,
            rawTranscript = "Đọc sách",
            loopId = null,
            classification = null,
        )

        assertTrue(entry.isUnclassified)
    }

    @Test
    fun `entry with classification is not unclassified`() {
        val entry = LoopEntry(
            id = "1",
            createdAt = Instant.EPOCH,
            rawTranscript = "Đọc sách",
            loopId = "loop-1",
            classification = LoopClassification(
                loopType = LoopType.GROWTH,
                interventionLevel = null,
                criteria = GrowthLoopCriteria(true, true, true),
                summary = "Đọc sách kỹ thuật, có ghi chú và áp dụng lại",
                classifiedByModel = "claude-haiku",
                source = ClassificationSource.LLM,
            ),
        )

        assertFalse(entry.isUnclassified)
        assertEquals("loop-1", entry.loopId)
    }

    @Test
    fun `blank summary does not invalidate the rest of the classification`() {
        // Có chủ đích: loại loop, tiêu chí và cấp can thiệp vẫn có giá trị
        // nghiệp vụ kể cả khi LLM trả về summary trống — không đánh đổi cả
        // kết quả phân loại để lấy một dòng mô tả.
        val classification = LoopClassification(
            loopType = LoopType.DECAY,
            interventionLevel = InterventionLevel.EXECUTION,
            criteria = GrowthLoopCriteria(false, false, false),
            summary = "   ",
            classifiedByModel = "claude-haiku",
            source = ClassificationSource.LLM,
        )

        assertEquals(LoopType.DECAY, classification.loopType)
        assertEquals(InterventionLevel.EXECUTION, classification.interventionLevel)
    }

    @Test
    fun `user-corrected classification carries no model attribution`() {
        val classification = LoopClassification(
            loopType = LoopType.GROWTH,
            interventionLevel = null,
            criteria = GrowthLoopCriteria(true, true, true),
            summary = "Người dùng tự gắn nhãn",
            classifiedByModel = null,
            source = ClassificationSource.USER,
        )

        assertEquals(ClassificationSource.USER, classification.source)
        assertEquals(null, classification.classifiedByModel)
    }
}
