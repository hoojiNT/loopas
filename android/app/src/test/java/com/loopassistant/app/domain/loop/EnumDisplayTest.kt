package com.loopassistant.app.domain.loop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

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

    @Test
    fun `window start counts back from the moment of the run, not a calendar boundary`() {
        // Review chạy trễ vài ngày (máy tắt, mất mạng) vẫn phải bao trọn cửa sổ
        // của mình — bản tổng kết bỏ sót mấy ngày gần nhất là vô dụng.
        val now = Instant.parse("2026-08-04T09:30:00Z")

        assertEquals(Instant.parse("2026-07-28T09:30:00Z"), ReviewCadence.WEEKLY.windowStart(now))
        assertEquals(Instant.parse("2026-05-06T09:30:00Z"), ReviewCadence.QUARTERLY.windowStart(now))
    }

    @Test
    fun `every window is a whole number of days so it maps onto a WorkManager interval`() {
        ReviewCadence.values().forEach { cadence ->
            assertEquals(
                "Cửa sổ của $cadence phải tròn ngày",
                Duration.ofDays(cadence.window.toDays()),
                cadence.window,
            )
        }
    }
}

class LoopTrendTest {

    @Test
    fun `each trend has a distinct non-blank display name`() {
        val names = LoopTrend.values().map { it.displayNameVi }
        names.forEach { assertTrue(it.isNotBlank()) }
        assertEquals(names.size, names.toSet().size)
    }
}
