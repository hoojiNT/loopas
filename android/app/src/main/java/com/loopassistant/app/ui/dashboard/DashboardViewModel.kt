package com.loopassistant.app.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.loopassistant.app.domain.loop.LoopEntryRepository
import com.loopassistant.app.domain.loop.ObserveLoopOverview
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val loopEntryRepository: LoopEntryRepository,
    observeLoopOverview: ObserveLoopOverview,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DashboardUiState())
    val uiState: StateFlow<DashboardUiState> = _uiState

    init {
        viewModelScope.launch {
            observeLoopOverview()
                .catch { e -> _uiState.value = _uiState.value.copy(isLoading = false, error = e.message) }
                .collect { overview ->
                    _uiState.value = DashboardUiState(
                        loops = overview.loops,
                        ungroupedEntries = overview.ungroupedEntries,
                        isLoading = false,
                    )
                }
        }
    }

    fun submitTranscript(transcript: String) {
        viewModelScope.launch {
            loopEntryRepository.submitTranscript(transcript)
        }
    }
}
