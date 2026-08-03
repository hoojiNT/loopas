package com.loopassistant.app.domain.loop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LoopTypeTest {

    @Test
    fun `each LoopType has a non-blank Vietnamese display name`() {
        LoopType.values().forEach { type ->
            assertTrue(type.displayNameVi.isNotBlank())
        }
    }

    @Test
    fun `display names are distinct`() {
        val names = LoopType.values().map { it.displayNameVi }
        assertEquals(names.size, names.toSet().size)
    }
}

class InterventionLevelTest {

    @Test
    fun `each level has non-blank display name and guiding question`() {
        InterventionLevel.values().forEach { level ->
            assertTrue(level.displayNameVi.isNotBlank())
            assertTrue(level.guidingQuestionVi.isNotBlank())
        }
    }

    @Test
    fun `levels progress from EXECUTION to EXISTENCE`() {
        val ordered = InterventionLevel.values().toList()
        assertEquals(
            listOf(InterventionLevel.EXECUTION, InterventionLevel.STRUCTURE, InterventionLevel.EXISTENCE),
            ordered,
        )
    }
}

class ReviewCadenceTest {

    @Test
    fun `DAILY does not batch LLM calls`() {
        assertEquals(false, ReviewCadence.DAILY.shouldBatchLlmCall)
    }

    @Test
    fun `WEEKLY and QUARTERLY batch LLM calls`() {
        assertEquals(true, ReviewCadence.WEEKLY.shouldBatchLlmCall)
        assertEquals(true, ReviewCadence.QUARTERLY.shouldBatchLlmCall)
    }

    @Test
    fun `each cadence has a non-blank prompt`() {
        ReviewCadence.values().forEach { cadence ->
            assertTrue(cadence.promptVi.isNotBlank())
        }
    }
}
