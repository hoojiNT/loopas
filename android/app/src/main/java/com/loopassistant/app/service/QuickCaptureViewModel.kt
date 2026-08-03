package com.loopassistant.app.service

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.loopassistant.app.domain.loop.LoopEntryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface QuickCaptureUiState {
    data object Listening : QuickCaptureUiState
    data object Submitting : QuickCaptureUiState
    data object Done : QuickCaptureUiState
    data object DoneUnclassified : QuickCaptureUiState
    data class Error(val message: String) : QuickCaptureUiState
}

@HiltViewModel
class QuickCaptureViewModel @Inject constructor(
    private val loopEntryRepository: LoopEntryRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow<QuickCaptureUiState>(QuickCaptureUiState.Listening)
    val uiState: StateFlow<QuickCaptureUiState> = _uiState

    fun submit(transcript: String) {
        viewModelScope.launch {
            _uiState.value = QuickCaptureUiState.Submitting
            loopEntryRepository.submitTranscript(transcript)
                .onSuccess { entry ->
                    _uiState.value = if (entry.isUnclassified) {
                        QuickCaptureUiState.DoneUnclassified
                    } else {
                        QuickCaptureUiState.Done
                    }
                }
                .onFailure { _uiState.value = QuickCaptureUiState.Error(it.message ?: "Unknown error") }
        }
    }

    fun onRecognitionFailed(message: String) {
        _uiState.value = QuickCaptureUiState.Error(message)
    }
}
