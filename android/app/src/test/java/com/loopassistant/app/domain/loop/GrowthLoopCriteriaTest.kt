package com.loopassistant.app.domain.loop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GrowthLoopCriteriaTest {

    @Test
    fun `all three conditions true resolves to GROWTH`() {
        val criteria = GrowthLoopCriteria(
            stateRetained = true,
            hasFeedbackSignal = true,
            adjustsBasedOnFeedback = true,
        )

        assertEquals(LoopType.GROWTH, criteria.resolveLoopType())
        assertTrue(criteria.missingConditions().isEmpty())
    }

    @Test
    fun `missing any single condition resolves to DECAY`() {
        val allTrue = Triple(true, true, true)
        val variants = listOf(
            GrowthLoopCriteria(false, allTrue.second, allTrue.third),
            GrowthLoopCriteria(allTrue.first, false, allTrue.third),
            GrowthLoopCriteria(allTrue.first, allTrue.second, false),
        )

        variants.forEach { criteria ->
            assertEquals(LoopType.DECAY, criteria.resolveLoopType())
        }
    }

    @Test
    fun `all conditions false resolves to DECAY`() {
        val criteria = GrowthLoopCriteria(
            stateRetained = false,
            hasFeedbackSignal = false,
            adjustsBasedOnFeedback = false,
        )

        assertEquals(LoopType.DECAY, criteria.resolveLoopType())
    }

    @Test
    fun `missingConditions reports each failing condition`() {
        val criteria = GrowthLoopCriteria(
            stateRetained = false,
            hasFeedbackSignal = true,
            adjustsBasedOnFeedback = false,
        )

        val missing = criteria.missingConditions()

        assertEquals(2, missing.size)
        assertTrue(missing.any { it.contains("giữ lại") })
        assertTrue(missing.any { it.contains("điều chỉnh") })
    }

    @Test
    fun `missingConditions is empty only when loop type is GROWTH`() {
        val criteria = GrowthLoopCriteria(true, true, true)

        assertTrue(criteria.missingConditions().isEmpty())
    }
}
