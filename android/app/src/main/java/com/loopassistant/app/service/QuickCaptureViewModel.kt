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
    /**
     * @param partial những gì engine nghe được cho tới lúc này. Hiện nó ra là
     *   cách duy nhất để người dùng phân biệt "máy đang nghe" với "máy đứng
     *   hình" — không có phản hồi nào khác trong lúc nói.
     */
    data class Listening(val partial: String = "") : QuickCaptureUiState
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

    private val _uiState = MutableStateFlow<QuickCaptureUiState>(QuickCaptureUiState.Listening())
    val uiState: StateFlow<QuickCaptureUiState> = _uiState

    /**
     * Bỏ qua nếu đã rời trạng thái nghe: kết quả tạm thời cuối cùng có thể tới
     * sau [submit] và sẽ kéo màn hình ngược về "đang nghe".
     */
    fun onPartialTranscript(text: String) {
        if (_uiState.value is QuickCaptureUiState.Listening) {
            _uiState.value = QuickCaptureUiState.Listening(text)
        }
    }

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
