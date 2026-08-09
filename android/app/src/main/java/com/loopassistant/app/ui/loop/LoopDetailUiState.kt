package com.loopassistant.app.ui.loop

import com.loopassistant.app.domain.loop.Loop
import com.loopassistant.app.domain.loop.LoopEntry
import com.loopassistant.app.domain.loop.LoopHealth

data class LoopDetailUiState(
    val loop: Loop? = null,
    val entries: List<LoopEntry> = emptyList(),
    val health: LoopHealth = LoopHealth.from(emptyList()),
    /**
     * Ứng viên để gộp vào — mọi loop khác, kể cả đã lưu trữ. Loop trùng hay bị
     * archive đi cho khuất mắt trước khi người dùng biết là gộp được, nên bỏ
     * chúng khỏi danh sách này là chặn đúng ca thường gặp nhất.
     */
    val mergeCandidates: List<Loop> = emptyList(),
    val isLoading: Boolean = true,
    val error: String? = null,
    val message: String? = null,
)
