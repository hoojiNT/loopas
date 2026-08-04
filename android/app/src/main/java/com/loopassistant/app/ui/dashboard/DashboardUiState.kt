package com.loopassistant.app.ui.dashboard

import com.loopassistant.app.domain.loop.LoopEntry
import com.loopassistant.app.domain.loop.LoopSummary

data class DashboardUiState(
    val loops: List<LoopSummary> = emptyList(),
    val archivedLoops: List<LoopSummary> = emptyList(),
    val ungroupedEntries: List<LoopEntry> = emptyList(),
    /**
     * Mặc định `true` để không loé lên cảnh báo "chưa cấu hình" trong khoảnh
     * khắc trước khi đọc xong DataStore.
     */
    val isLlmConfigured: Boolean = true,
    val isLoading: Boolean = true,
    val error: String? = null,
    val message: String? = null,
) {
    val isEmpty: Boolean
        get() = loops.isEmpty() && archivedLoops.isEmpty() && ungroupedEntries.isEmpty()
}
