package com.loopassistant.app.domain.loop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InputPreFilterTest {

    private val filter = InputPreFilter(minWordCount = 3)

    @Test
    fun `empty transcript is skipped as EMPTY`() {
        assertEquals(
            InputPreFilter.SkipReason.EMPTY,
            filter.shouldSkipClassification("   ", previousTranscript = null),
        )
    }

    @Test
    fun `transcript below min word count is skipped as TOO_SHORT`() {
        assertEquals(
            InputPreFilter.SkipReason.TOO_SHORT,
            filter.shouldSkipClassification("chỉ hai", previousTranscript = null),
        )
    }

    @Test
    fun `transcript matching previous is skipped as DUPLICATE`() {
        val previous = "Tôi đang đọc sách kỹ thuật"

        assertEquals(
            InputPreFilter.SkipReason.DUPLICATE,
            filter.shouldSkipClassification(" Tôi đang đọc sách kỹ thuật ", previous),
        )
    }

    @Test
    fun `duplicate check is case insensitive`() {
        val previous = "Đang Học Kotlin"

        assertEquals(
            InputPreFilter.SkipReason.DUPLICATE,
            filter.shouldSkipClassification("đang học kotlin", previous),
        )
    }

    @Test
    fun `valid new transcript is not skipped`() {
        assertNull(
            filter.shouldSkipClassification(
                "Tôi vừa xem xong ba video liên tiếp trên Youtube",
                previousTranscript = "Tôi đang đọc sách",
            ),
        )
    }

    @Test
    fun `valid transcript with no previous is not skipped`() {
        assertNull(
            filter.shouldSkipClassification(
                "Tôi vừa hoàn thành một bài tập lập trình",
                previousTranscript = null,
            ),
        )
    }

    @Test
    fun `custom min word count is respected`() {
        val lenientFilter = InputPreFilter(minWordCount = 1)

        assertNull(lenientFilter.shouldSkipClassification("Đọc", previousTranscript = null))
    }
}
