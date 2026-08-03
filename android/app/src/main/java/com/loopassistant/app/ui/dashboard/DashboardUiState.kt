package com.loopassistant.app.ui.dashboard

import com.loopassistant.app.domain.loop.LoopEntry

data class DashboardUiState(
    val entries: List<LoopEntry> = emptyList(),
    val isLoading: Boolean = true,
    val error: String? = null,
)
