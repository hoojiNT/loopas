package com.loopassistant.app.domain.loop

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ObserveLoopOverviewTest {

    @Test
    fun `groups entries under their loop and leaves the rest ungrouped`() {
        val overview = overviewOf(
            loops = listOf(loop("loop-1"), loop("loop-2")),
            entries = listOf(
                entry("a", loopId = "loop-1", seconds = 10, loopType = LoopType.GROWTH),
                entry("b", loopId = "loop-1", seconds = 20, loopType = LoopType.DECAY),
                entry("c", loopId = "loop-2", seconds = 30, loopType = LoopType.GROWTH),
                unclassified("d", seconds = 40),
            ),
        )

        val loop1 = overview.loops.single { it.loop.id == "loop-1" }
        assertEquals(1, loop1.health.growthCount)
        assertEquals(1, loop1.health.decayCount)
        assertEquals(Instant.EPOCH.plusSeconds(20), loop1.lastEntryAt)

        assertEquals(listOf("d"), overview.ungroupedEntries.map { it.id })
    }

    @Test
    fun `loop with no entries still appears, with empty health`() {
        // Loop tạo tay hoặc loop vừa bị xoá hết entry vẫn phải hiện ra, nếu
        // không người dùng mất đường vào để lưu trữ nó.
        val overview = overviewOf(loops = listOf(loop("loop-1")), entries = emptyList())

        val summary = overview.loops.single()
        assertEquals(0, summary.health.totalCount)
        assertEquals(null, summary.lastEntryAt)
    }

    @Test
    fun `loop stuck at execution is sorted above a more recent healthy loop`() {
        // Sắp thuần theo thời gian sẽ chôn đúng loop đang có vấn đề, vì mắc
        // kẹt thường đi kèm bỏ bê — tức entry cũ hơn.
        val overview = overviewOf(
            loops = listOf(loop("stuck"), loop("healthy")),
            entries = listOf(
                entry("s1", "stuck", 1, LoopType.DECAY, InterventionLevel.EXECUTION),
                entry("s2", "stuck", 2, LoopType.DECAY, InterventionLevel.EXECUTION),
                entry("s3", "stuck", 3, LoopType.DECAY, InterventionLevel.EXECUTION),
                entry("h1", "healthy", 100, LoopType.GROWTH),
            ),
        )

        assertTrue(overview.loops.first().health.stuckAtExecution)
        assertEquals(listOf("stuck", "healthy"), overview.loops.map { it.loop.id })
    }

    @Test
    fun `among loops needing no attention the most recent comes first`() {
        val overview = overviewOf(
            loops = listOf(loop("older"), loop("newer")),
            entries = listOf(
                entry("o", "older", 10, LoopType.GROWTH),
                entry("n", "newer", 99, LoopType.GROWTH),
            ),
        )

        assertEquals(listOf("newer", "older"), overview.loops.map { it.loop.id })
    }

    @Test
    fun `archived loops come back separately, not mixed into the running ones`() {
        // Lưu trữ là can thiệp cấp EXISTENCE — một quyết định phải xem lại được,
        // và là đường duy nhất để mở lại một loop đóng nhầm.
        val overview = overviewOf(
            loops = listOf(loop("running"), loop("stopped", status = LoopStatus.ARCHIVED)),
            entries = listOf(
                entry("r", "running", 10, LoopType.GROWTH),
                entry("s", "stopped", 20, LoopType.DECAY),
            ),
        )

        assertEquals(listOf("running"), overview.loops.map { it.loop.id })
        assertEquals(listOf("stopped"), overview.archivedLoops.map { it.loop.id })
        assertEquals(1, overview.archivedLoops.single().health.decayCount)
    }

    @Test
    fun `ungrouped entries come back newest first`() {
        val overview = overviewOf(
            loops = emptyList(),
            entries = listOf(unclassified("old", 1), unclassified("new", 2)),
        )

        assertEquals(listOf("new", "old"), overview.ungroupedEntries.map { it.id })
    }

    private fun overviewOf(loops: List<Loop>, entries: List<LoopEntry>): LoopOverview = runBlocking {
        ObserveLoopOverview(FakeLoopRepository(loops), FakeLoopEntryRepository(entries)).invoke().first()
    }

    private fun loop(id: String, status: LoopStatus = LoopStatus.ACTIVE) = Loop(
        id = id,
        label = "Loop $id",
        createdAt = Instant.EPOCH,
        status = status,
    )

    private fun entry(
        id: String,
        loopId: String,
        seconds: Int,
        loopType: LoopType,
        interventionLevel: InterventionLevel? = null,
    ) = LoopEntry(
        id = id,
        createdAt = Instant.EPOCH.plusSeconds(seconds.toLong()),
        rawTranscript = "transcript $id",
        loopId = loopId,
        classification = LoopClassification(
            loopType = loopType,
            interventionLevel = interventionLevel,
            criteria = GrowthLoopCriteria(
                stateRetained = loopType == LoopType.GROWTH,
                hasFeedbackSignal = loopType == LoopType.GROWTH,
                adjustsBasedOnFeedback = loopType == LoopType.GROWTH,
            ),
            summary = "summary $id",
            classifiedByModel = "claude-haiku",
            source = ClassificationSource.LLM,
        ),
    )

    private fun unclassified(id: String, seconds: Int) = LoopEntry(
        id = id,
        createdAt = Instant.EPOCH.plusSeconds(seconds.toLong()),
        rawTranscript = "transcript $id",
        loopId = null,
        classification = null,
    )

    private class FakeLoopRepository(private val loops: List<Loop>) : LoopRepository {
        override fun observeLoops(status: LoopStatus): Flow<List<Loop>> =
            flowOf(loops.filter { it.status == status })

        override fun observeAllLoops(): Flow<List<Loop>> = flowOf(loops)

        override fun observeById(loopId: String): Flow<Loop?> =
            flowOf(loops.firstOrNull { it.id == loopId })

        override suspend fun getActiveLoops(): List<Loop> = loops.filter { it.isActive }

        override suspend fun getById(loopId: String): Loop? = loops.firstOrNull { it.id == loopId }

        override suspend fun findOrCreateByLabel(label: String): Loop = error("not used")

        override suspend fun rename(loopId: String, label: String) = error("not used")

        override suspend fun setStatus(loopId: String, status: LoopStatus) = error("not used")

        override suspend fun merge(sourceId: String, targetId: String): Int = error("not used")
    }

    private class FakeLoopEntryRepository(private val entries: List<LoopEntry>) : LoopEntryRepository {
        override fun observeAllEntries(): Flow<List<LoopEntry>> = flowOf(entries)

        override fun observeEntriesForLoop(loopId: String): Flow<List<LoopEntry>> =
            flowOf(entries.filter { it.loopId == loopId })

        override fun searchEntries(query: String): Flow<List<LoopEntry>> =
            flowOf(entries.filter { it.rawTranscript.contains(query, ignoreCase = true) })

        override suspend fun getEntry(entryId: String): LoopEntry? = entries.firstOrNull { it.id == entryId }

        override suspend fun oldestEntryAt(): Instant? = entries.minOfOrNull { it.createdAt }

        override suspend fun getEntriesBetween(from: Instant, to: Instant): List<LoopEntry> =
            entries.filter { it.createdAt >= from && it.createdAt < to }

        override suspend fun submitTranscript(transcript: String): Result<LoopEntry> = error("not used")

        override suspend fun applyClassification(
            entryId: String,
            loopId: String?,
            classification: LoopClassification,
        ) = error("not used")

        override suspend fun applyManualVerdict(entryId: String, verdict: ManualVerdict) =
            error("not used")

        override suspend fun assignToLoop(entryId: String, loopId: String?) = error("not used")

        override suspend fun requestReclassification(entryId: String) = error("not used")

        override suspend fun retryAllUnclassified(): Int = error("not used")

        override suspend fun delete(entryId: String) = error("not used")
    }
}
