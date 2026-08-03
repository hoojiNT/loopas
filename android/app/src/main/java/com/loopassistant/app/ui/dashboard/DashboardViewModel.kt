package com.loopassistant.app.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.loopassistant.app.domain.loop.LoopEntryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val loopEntryRepository: LoopEntryRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DashboardUiState())
    val uiState: StateFlow<DashboardUiState> = _uiState

    init {
        viewModelScope.launch {
            loopEntryRepository.observeRecentEntries()
                .catch { e -> _uiState.value = _uiState.value.copy(isLoading = false, error = e.message) }
                .collect { entries -> _uiState.value = DashboardUiState(entries = entries, isLoading = false) }
        }
    }

    fun submitTranscript(transcript: String) {
        viewModelScope.launch {
            loopEntryRepository.submitTranscript(transcript)
        }
    }
}
