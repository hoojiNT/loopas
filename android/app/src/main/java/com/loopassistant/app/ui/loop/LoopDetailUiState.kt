package com.loopassistant.app.ui.loop

import com.loopassistant.app.domain.loop.Loop
import com.loopassistant.app.domain.loop.LoopEntry
import com.loopassistant.app.domain.loop.LoopHealth

data class LoopDetailUiState(
    val loop: Loop? = null,
    val entries: List<LoopEntry> = emptyList(),
    val health: LoopHealth = LoopHealth.from(emptyList()),
    val isLoading: Boolean = true,
    val error: String? = null,
)
