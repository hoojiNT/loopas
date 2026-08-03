package com.loopassistant.app.domain.loop

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoopHealthTest {

    @Test
    fun `counts each loop type separately from unclassified entries`() {
        val health = LoopHealth.from(
            listOf(
                entry(1, LoopType.GROWTH),
                entry(2, LoopType.DECAY),
                entry(3, LoopType.DECAY),
                entry(4, LoopType.MAINTENANCE),
                unclassifiedEntry(5),
            ),
        )

        assertEquals(1, health.growthCount)
        assertEquals(2, health.decayCount)
        assertEquals(1, health.maintenanceCount)
        assertEquals(1, health.unclassifiedCount)
        assertEquals(4, health.classifiedCount)
        assertEquals(5, health.totalCount)
    }

    @Test
    fun `growth ratio ignores maintenance entries`() {
        // MAINTENANCE không có chiều growth/decay để đánh giá, nên không được
        // pha loãng tỉ lệ — 1 growth / 1 decay là 50%, không phải 33%.
        val health = LoopHealth.from(
            listOf(
                entry(1, LoopType.GROWTH),
                entry(2, LoopType.DECAY),
                entry(3, LoopType.MAINTENANCE),
            ),
        )

        assertEquals(0.5f, health.growthRatio, 0.001f)
    }

    @Test
    fun `growth ratio is zero when nothing has been evaluated`() {
        val health = LoopHealth.from(listOf(unclassifiedEntry(1), entry(2, LoopType.MAINTENANCE)))

        assertEquals(0f, health.growthRatio, 0.001f)
    }

    @Test
    fun `empty entry list yields an empty health snapshot`() {
        val health = LoopHealth.from(emptyList())

        assertEquals(0, health.totalCount)
        assertEquals(null, health.dominantInterventionLevel)
        assertEquals(LoopTrend.INSUFFICIENT_DATA, health.trend)
        assertFalse(health.stuckAtExecution)
    }

    @Test
    fun `stuck at execution once the threshold of consecutive entries is reached`() {
        val entries = (1..LoopHealth.STUCK_AT_EXECUTION_THRESHOLD).map {
            entry(it, LoopType.DECAY, InterventionLevel.EXECUTION)
        }

        val health = LoopHealth.from(entries)

        assertEquals(LoopHealth.STUCK_AT_EXECUTION_THRESHOLD, health.consecutiveExecutionCount)
        assertTrue(health.stuckAtExecution)
    }

    @Test
    fun `a non-execution entry breaks the consecutive streak`() {
        // Chuỗi chỉ tính từ entry mới nhất ngược về — một lần leo lên STRUCTURE
        // rồi lại rơi xuống EXECUTION không được cộng dồn với chuỗi cũ.
        val health = LoopHealth.from(
            listOf(
                entry(1, LoopType.DECAY, InterventionLevel.EXECUTION),
                entry(2, LoopType.DECAY, InterventionLevel.EXECUTION),
                entry(3, LoopType.DECAY, InterventionLevel.STRUCTURE),
                entry(4, LoopType.DECAY, InterventionLevel.EXECUTION),
            ),
        )

        assertEquals(1, health.consecutiveExecutionCount)
        assertFalse(health.stuckAtExecution)
    }

    @Test
    fun `an unclassified entry also breaks the consecutive streak`() {
        val health = LoopHealth.from(
            listOf(
                entry(1, LoopType.DECAY, InterventionLevel.EXECUTION),
                entry(2, LoopType.DECAY, InterventionLevel.EXECUTION),
                entry(3, LoopType.DECAY, InterventionLevel.EXECUTION),
                unclassifiedEntry(4),
            ),
        )

        assertEquals(0, health.consecutiveExecutionCount)
        assertFalse(health.stuckAtExecution)
    }

    @Test
    fun `entries are ordered chronologically regardless of input order`() {
        val health = LoopHealth.from(
            listOf(
                entry(3, LoopType.DECAY, InterventionLevel.EXECUTION),
                entry(1, LoopType.DECAY, InterventionLevel.EXECUTION),
                entry(2, LoopType.DECAY, InterventionLevel.STRUCTURE),
            ),
        )

        // Mới nhất là #3 (EXECUTION), trước đó #2 (STRUCTURE) cắt chuỗi.
        assertEquals(1, health.consecutiveExecutionCount)
    }

    @Test
    fun `dominant intervention level is the most frequent one`() {
        val health = LoopHealth.from(
            listOf(
                entry(1, LoopType.DECAY, InterventionLevel.EXECUTION),
                entry(2, LoopType.DECAY, InterventionLevel.STRUCTURE),
                entry(3, LoopType.DECAY, InterventionLevel.STRUCTURE),
            ),
        )

        assertEquals(InterventionLevel.STRUCTURE, health.dominantInterventionLevel)
    }

    @Test
    fun `ties on intervention level resolve to the higher level`() {
        // Mắc kẹt ở cấp thấp là thất bại điển hình framework muốn chặn,
        // nên khi hòa thì nghiêng về cấp cao hơn.
        val health = LoopHealth.from(
            listOf(
                entry(1, LoopType.DECAY, InterventionLevel.EXECUTION),
                entry(2, LoopType.DECAY, InterventionLevel.EXISTENCE),
            ),
        )

        assertEquals(InterventionLevel.EXISTENCE, health.dominantInterventionLevel)
    }

    @Test
    fun `trend needs a minimum number of evaluated entries`() {
        val entries = (1 until LoopHealth.MIN_ENTRIES_FOR_TREND).map { entry(it, LoopType.GROWTH) }

        assertEquals(LoopTrend.INSUFFICIENT_DATA, LoopHealth.from(entries).trend)
    }

    @Test
    fun `maintenance entries do not count toward the trend threshold`() {
        val health = LoopHealth.from(
            listOf(
                entry(1, LoopType.GROWTH),
                entry(2, LoopType.GROWTH),
                entry(3, LoopType.MAINTENANCE),
                entry(4, LoopType.MAINTENANCE),
            ),
        )

        assertEquals(LoopTrend.INSUFFICIENT_DATA, health.trend)
    }

    @Test
    fun `trend improves when the recent half has more growth`() {
        val health = LoopHealth.from(
            listOf(
                entry(1, LoopType.DECAY),
                entry(2, LoopType.DECAY),
                entry(3, LoopType.GROWTH),
                entry(4, LoopType.GROWTH),
            ),
        )

        assertEquals(LoopTrend.IMPROVING, health.trend)
    }

    @Test
    fun `trend worsens when the recent half has less growth`() {
        val health = LoopHealth.from(
            listOf(
                entry(1, LoopType.GROWTH),
                entry(2, LoopType.GROWTH),
                entry(3, LoopType.DECAY),
                entry(4, LoopType.DECAY),
            ),
        )

        assertEquals(LoopTrend.WORSENING, health.trend)
    }

    @Test
    fun `trend is stable when both halves look the same`() {
        val health = LoopHealth.from(
            listOf(
                entry(1, LoopType.GROWTH),
                entry(2, LoopType.DECAY),
                entry(3, LoopType.GROWTH),
                entry(4, LoopType.DECAY),
            ),
        )

        assertEquals(LoopTrend.STABLE, health.trend)
    }

    private fun entry(
        seconds: Int,
        loopType: LoopType,
        interventionLevel: InterventionLevel? = null,
    ) = LoopEntry(
        id = "entry-$seconds",
        createdAt = Instant.EPOCH.plusSeconds(seconds.toLong()),
        rawTranscript = "transcript $seconds",
        loopId = "loop-1",
        classification = LoopClassification(
            loopType = loopType,
            interventionLevel = interventionLevel,
            criteria = GrowthLoopCriteria(
                stateRetained = loopType == LoopType.GROWTH,
                hasFeedbackSignal = loopType == LoopType.GROWTH,
                adjustsBasedOnFeedback = loopType == LoopType.GROWTH,
            ),
            summary = "summary $seconds",
            classifiedByModel = "claude-haiku",
            source = ClassificationSource.LLM,
        ),
    )

    private fun unclassifiedEntry(seconds: Int) = LoopEntry(
        id = "entry-$seconds",
        createdAt = Instant.EPOCH.plusSeconds(seconds.toLong()),
        rawTranscript = "transcript $seconds",
        loopId = null,
        classification = null,
    )
}
