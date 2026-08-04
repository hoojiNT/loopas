package com.loopassistant.app.ui.review

import com.loopassistant.app.domain.loop.LoopReview
import com.loopassistant.app.domain.loop.ReviewCadence

data class ReviewUiState(
    val reviews: List<LoopReview> = emptyList(),
    /** Cadence đang chạy — để nút bấm phản ánh đúng việc đang diễn ra ở nền */
    val running: Set<ReviewCadence> = emptySet(),
    val isLoading: Boolean = true,
    val message: String? = null,
) {
    fun isRunning(cadence: ReviewCadence): Boolean = cadence in running
}
