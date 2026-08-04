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
    data object Saving : QuickCaptureUiState

    /**
     * Đã lưu. Phân loại chạy tiếp ở nền và báo lại bằng notification — người
     * dùng không đứng chờ LLM, vốn có thể mất vài phút hoặc cần đợi có mạng.
     */
    data object Saved : QuickCaptureUiState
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
            _uiState.value = QuickCaptureUiState.Saving
            loopEntryRepository.submitTranscript(transcript)
                .onSuccess { _uiState.value = QuickCaptureUiState.Saved }
                .onFailure { _uiState.value = QuickCaptureUiState.Error(it.message ?: "Không lưu được") }
        }
    }

    fun onRecognitionFailed(message: String) {
        _uiState.value = QuickCaptureUiState.Error(message)
    }
}
