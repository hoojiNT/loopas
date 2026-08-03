package com.loopassistant.app.domain.loop

import java.time.Instant
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LoopEntryTest {

    @Test
    fun `entry with null classification is unclassified`() {
        val entry = LoopEntry(
            id = "1",
            createdAt = Instant.EPOCH,
            rawTranscript = "Đọc sách",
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
            classification = LoopClassification(
                loopType = LoopType.GROWTH,
                interventionLevel = null,
                criteria = GrowthLoopCriteria(true, true, true),
                summary = "Đọc sách kỹ thuật, có ghi chú và áp dụng lại",
                classifiedByModel = "claude-haiku",
            ),
        )

        assertFalse(entry.isUnclassified)
    }

    @Test
    fun `blank summary is rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            LoopClassification(
                loopType = LoopType.DECAY,
                interventionLevel = InterventionLevel.EXECUTION,
                criteria = GrowthLoopCriteria(false, false, false),
                summary = "   ",
                classifiedByModel = "claude-haiku",
            )
        }
    }
}
