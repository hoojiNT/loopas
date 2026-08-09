package com.loopassistant.app.domain.loop

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalReviewDigestTest {

    @Test
    fun `names the diagnosis and the level to intervene at`() {
        val entries = List(4) { entry(it, "loop-1", hasFeedbackSignal = false) }

        val digest = LocalReviewDigest.build(
            cadence = ReviewCadence.WEEKLY,
            windowEntries = entries,
            loopLabels = mapOf("loop-1" to "Đọc sách"),
            entriesByLoop = mapOf("loop-1" to entries),
        )

        assertTrue(digest.contains("Đọc sách"))
        assertTrue(digest.contains(LoopDiagnosis.BLIND_ACCUMULATION.displayNameVi))
        assertTrue(digest.contains(InterventionLevel.STRUCTURE.displayNameVi))
    }

    @Test
    fun `says so out loud when nothing is chronically broken`() {
        // Một bản review trống và một bản review chưa chạy trông giống hệt nhau
        // nếu không nói ra.
        val entries = List(4) { entry(it, "loop-1") }

        val digest = LocalReviewDigest.build(
            cadence = ReviewCadence.WEEKLY,
            windowEntries = entries,
            loopLabels = mapOf("loop-1" to "Đọc sách"),
            entriesByLoop = mapOf("loop-1" to entries),
        )

        assertTrue(digest.contains("Không có vòng lặp nào hỏng kinh niên"))
    }

    @Test
    fun `diagnosis uses full loop history, not just the window`() {
        // Chẩn đoán là thuộc tính "qua nhiều vòng". Cửa sổ tuần này chỉ có một
        // entry — không đủ để chẩn đoán — nhưng lịch sử loop thì đủ.
        val history = List(5) { entry(it, "loop-1", hasFeedbackSignal = false) }

        val digest = LocalReviewDigest.build(
            cadence = ReviewCadence.WEEKLY,
            windowEntries = listOf(history.last()),
            loopLabels = mapOf("loop-1" to "Đọc sách"),
            entriesByLoop = mapOf("loop-1" to history),
        )

        assertTrue(digest.contains(LoopDiagnosis.BLIND_ACCUMULATION.displayNameVi))
    }

    @Test
    fun `counts the unclassified queue because that is actionable today`() {
        val digest = LocalReviewDigest.build(
            cadence = ReviewCadence.WEEKLY,
            windowEntries = listOf(unclassifiedEntry(1), unclassifiedEntry(2)),
            loopLabels = emptyMap(),
            entriesByLoop = emptyMap(),
        )

        assertTrue(digest.contains("2 ghi nhận chưa phân loại"))
    }

    @Test
    fun `a loop with no label is skipped rather than shown as a dangling id`() {
        // Loop bị xoá sau khi entry đã ghi: hiện một uuid trần cho người dùng
        // còn tệ hơn là không hiện gì.
        val entries = List(4) { entry(it, "loop-gone", hasFeedbackSignal = false) }

        val digest = LocalReviewDigest.build(
            cadence = ReviewCadence.WEEKLY,
            windowEntries = entries,
            loopLabels = emptyMap(),
            entriesByLoop = mapOf("loop-gone" to entries),
        )

        assertFalse(digest.contains("loop-gone"))
        assertTrue(digest.contains("Không có vòng lặp nào hỏng kinh niên"))
    }

    @Test
    fun `catch-up is due on the first run once entries are older than the window`() {
        val now = Instant.parse("2026-08-09T00:00:00Z")

        // Chưa từng review lần nào: mốc là entry cũ nhất. Không có nhánh này
        // thì QUARTERLY chờ chính cái nó phải tạo ra và không bao giờ chạy.
        assertTrue(
            ReviewCadence.QUARTERLY.isCatchUpDue(
                lastReviewAt = null,
                oldestEntryAt = now.minusSeconds(100 * 86_400L),
                now = now,
            ),
        )
        assertFalse(
            ReviewCadence.QUARTERLY.isCatchUpDue(
                lastReviewAt = null,
                oldestEntryAt = now.minusSeconds(10 * 86_400L),
                now = now,
            ),
        )
    }

    @Test
    fun `catch-up is not due for a brand new install`() {
        val now = Instant.parse("2026-08-09T00:00:00Z")

        assertFalse(
            ReviewCadence.QUARTERLY.isCatchUpDue(
                lastReviewAt = null,
                oldestEntryAt = null,
                now = now,
            ),
        )
    }

    @Test
    fun `the last review wins over the oldest entry as the baseline`() {
        val now = Instant.parse("2026-08-09T00:00:00Z")

        assertFalse(
            ReviewCadence.QUARTERLY.isCatchUpDue(
                lastReviewAt = now.minusSeconds(86_400L),
                oldestEntryAt = now.minusSeconds(400 * 86_400L),
                now = now,
            ),
        )
    }

    @Test
    fun `only quarterly catches up on launch`() {
        assertEquals(
            listOf(ReviewCadence.QUARTERLY),
            ReviewCadence.entries.filter { it.shouldCatchUpOnLaunch },
        )
        assertEquals(
            listOf(ReviewCadence.WEEKLY),
            ReviewCadence.entries.filter { it.shouldSchedulePeriodic },
        )
    }

    private fun entry(
        seconds: Int,
        loopId: String,
        stateRetained: Boolean = true,
        hasFeedbackSignal: Boolean = true,
        adjustsBasedOnFeedback: Boolean = true,
    ) = LoopEntry(
        id = "entry-$seconds",
        createdAt = Instant.EPOCH.plusSeconds(seconds.toLong()),
        rawTranscript = "transcript $seconds",
        loopId = loopId,
        classification = LoopClassification(
            loopType = GrowthLoopCriteria(
                stateRetained,
                hasFeedbackSignal,
                adjustsBasedOnFeedback,
            ).resolveLoopType(),
            interventionLevel = null,
            criteria = GrowthLoopCriteria(stateRetained, hasFeedbackSignal, adjustsBasedOnFeedback),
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
