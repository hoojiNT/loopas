package com.loopassistant.app.domain.loop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CriteriaFailureProfileTest {

    @Test
    fun `maintenance entries are not counted as failures`() {
        // MAINTENANCE không có ba tiêu chí này để mà hỏng — đếm chúng vào sẽ
        // chẩn đoán "trì trệ" cho một loop chỉ gồm ăn và ngủ.
        val profile = CriteriaFailureProfile.from(
            listOf(
                classification(LoopType.MAINTENANCE, false, false, false),
                classification(LoopType.MAINTENANCE, false, false, false),
                classification(LoopType.MAINTENANCE, false, false, false),
            ),
        )

        assertEquals(0, profile.evaluatedCount)
        assertEquals(0, profile.stateRetainedMisses)
        assertNull(profile.diagnosis)
    }

    @Test
    fun `a criterion missing at exactly half is not chronic`() {
        // Ngưỡng là "quá nửa", không phải "từ nửa trở lên": 2/4 là chia đều,
        // và chia đều thì chưa nói lên hướng nào.
        val profile = CriteriaFailureProfile.from(
            listOf(
                classification(LoopType.DECAY, stateRetained = false),
                classification(LoopType.DECAY, stateRetained = false),
                classification(LoopType.GROWTH),
                classification(LoopType.GROWTH),
            ),
        )

        assertTrue(profile.chronicallyMissing.isEmpty())
        assertNull(profile.diagnosis)
    }

    @Test
    fun `chronically missing feedback signal reads as blind accumulation`() {
        val profile = CriteriaFailureProfile.from(
            List(3) { classification(LoopType.DECAY, hasFeedbackSignal = false) },
        )

        assertEquals(setOf(GrowthCriterion.FEEDBACK_SIGNAL), profile.chronicallyMissing)
        assertEquals(LoopDiagnosis.BLIND_ACCUMULATION, profile.diagnosis)
        assertEquals(InterventionLevel.STRUCTURE, profile.diagnosis?.suggestedLevel)
    }

    @Test
    fun `missing adjustment on top of missing feedback still reads as blind accumulation`() {
        // Chuỗi nhân quả: không có phản hồi thì "không điều chỉnh theo phản hồi"
        // là hệ quả, không phải một vấn đề thứ hai. Chẩn đoán phải trỏ vào cái
        // nằm trước trong chuỗi, nếu không người dùng đi sửa phần ngọn.
        val profile = CriteriaFailureProfile.from(
            List(3) {
                classification(
                    LoopType.DECAY,
                    hasFeedbackSignal = false,
                    adjustsBasedOnFeedback = false,
                )
            },
        )

        assertEquals(LoopDiagnosis.BLIND_ACCUMULATION, profile.diagnosis)
    }

    @Test
    fun `only adjustment missing reads as feedback ignored and stays at execution level`() {
        val profile = CriteriaFailureProfile.from(
            List(3) { classification(LoopType.DECAY, adjustsBasedOnFeedback = false) },
        )

        assertEquals(LoopDiagnosis.FEEDBACK_IGNORED, profile.diagnosis)
        assertEquals(InterventionLevel.EXECUTION, profile.diagnosis?.suggestedLevel)
    }

    @Test
    fun `nothing retained and nothing measured reads as a consumption loop`() {
        val profile = CriteriaFailureProfile.from(
            List(4) {
                classification(
                    LoopType.DECAY,
                    stateRetained = false,
                    hasFeedbackSignal = false,
                )
            },
        )

        assertEquals(LoopDiagnosis.CONSUMPTION_LOOP, profile.diagnosis)
        assertEquals(InterventionLevel.EXISTENCE, profile.diagnosis?.suggestedLevel)
    }

    @Test
    fun `all three missing reads as total stagnation`() {
        val profile = CriteriaFailureProfile.from(
            List(3) { classification(LoopType.DECAY, false, false, false) },
        )

        assertEquals(LoopDiagnosis.TOTAL_STAGNATION, profile.diagnosis)
        assertEquals(InterventionLevel.EXISTENCE, profile.diagnosis?.suggestedLevel)
    }

    @Test
    fun `too few entries yields no diagnosis even when every criterion fails`() {
        // Phán quyết per-entry chỉ là ảnh chụp; hai ảnh chụp chưa phải một
        // thuộc tính "qua mỗi vòng".
        val profile = CriteriaFailureProfile.from(
            List(2) { classification(LoopType.DECAY, false, false, false) },
        )

        assertEquals(setOf(
            GrowthCriterion.STATE_RETAINED,
            GrowthCriterion.FEEDBACK_SIGNAL,
            GrowthCriterion.ADJUSTS_ON_FEEDBACK,
        ), profile.chronicallyMissing)
        assertNull(profile.diagnosis)
    }

    @Test
    fun `a healthy loop gets no diagnosis`() {
        val profile = CriteriaFailureProfile.from(List(5) { classification(LoopType.GROWTH) })

        assertNull(profile.diagnosis)
    }

    @Test
    fun `LoopHealth exposes the profile it computed`() {
        val entries = List(3) { index ->
            LoopEntry(
                id = "entry-$index",
                createdAt = java.time.Instant.EPOCH.plusSeconds(index.toLong()),
                rawTranscript = "transcript $index",
                loopId = "loop-1",
                classification = classification(LoopType.DECAY, hasFeedbackSignal = false),
            )
        }

        assertEquals(
            LoopDiagnosis.BLIND_ACCUMULATION,
            LoopHealth.from(entries).criteriaFailure.diagnosis,
        )
    }

    private fun classification(
        loopType: LoopType,
        stateRetained: Boolean = true,
        hasFeedbackSignal: Boolean = true,
        adjustsBasedOnFeedback: Boolean = true,
    ) = LoopClassification(
        loopType = loopType,
        interventionLevel = null,
        criteria = GrowthLoopCriteria(
            stateRetained = stateRetained,
            hasFeedbackSignal = hasFeedbackSignal,
            adjustsBasedOnFeedback = adjustsBasedOnFeedback,
        ),
        summary = "summary",
        classifiedByModel = "claude-haiku",
        source = ClassificationSource.LLM,
    )
}
