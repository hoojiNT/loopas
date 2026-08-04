package com.loopassistant.app.ui.dashboard

import com.loopassistant.app.domain.loop.LoopEntry
import com.loopassistant.app.domain.loop.LoopSummary

data class DashboardUiState(
    val loops: List<LoopSummary> = emptyList(),
    val ungroupedEntries: List<LoopEntry> = emptyList(),
    val isLoading: Boolean = true,
    val error: String? = null,
) {
    val isEmpty: Boolean get() = loops.isEmpty() && ungroupedEntries.isEmpty()
}
