package com.loopassistant.app.ui.loop

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.loopassistant.app.domain.loop.LoopEntryRepository
import com.loopassistant.app.domain.loop.LoopHealth
import com.loopassistant.app.domain.loop.LoopRepository
import com.loopassistant.app.domain.loop.LoopStatus
import com.loopassistant.app.ui.navigation.LoopAssistantDestinations
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class LoopDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val loopRepository: LoopRepository,
    entryRepository: LoopEntryRepository,
) : ViewModel() {

    private val loopId: String =
        checkNotNull(savedStateHandle[LoopAssistantDestinations.LOOP_ID_ARG]) {
            "Thiếu ${LoopAssistantDestinations.LOOP_ID_ARG} khi mở màn hình chi tiết loop"
        }

    val uiState: StateFlow<LoopDetailUiState> = combine(
        loopRepository.observeById(loopId),
        entryRepository.observeEntriesForLoop(loopId),
    ) { loop, entries ->
        LoopDetailUiState(
            loop = loop,
            entries = entries,
            health = LoopHealth.from(entries),
            isLoading = false,
        )
    }
        .catch { e -> emit(LoopDetailUiState(isLoading = false, error = e.message)) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = LoopDetailUiState(),
        )

    fun rename(label: String) {
        val trimmed = label.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch { loopRepository.rename(loopId, trimmed) }
    }

    /**
     * Lưu trữ chính là can thiệp cấp EXISTENCE. Không xoá dữ liệu: loop biến
     * khỏi danh sách ứng viên khi gom cụm entry mới, nhưng lịch sử vẫn còn để
     * mở lại nếu người dùng đổi ý.
     */
    fun setArchived(archived: Boolean) {
        viewModelScope.launch {
            loopRepository.setStatus(
                loopId,
                if (archived) LoopStatus.ARCHIVED else LoopStatus.ACTIVE,
            )
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
