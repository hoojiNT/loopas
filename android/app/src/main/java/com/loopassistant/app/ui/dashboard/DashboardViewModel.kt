package com.loopassistant.app.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.loopassistant.app.data.settings.LlmSettingsRepository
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
    settings: LlmSettingsRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DashboardUiState())
    val uiState: StateFlow<DashboardUiState> = _uiState

    init {
        viewModelScope.launch {
            observeLoopOverview()
                .catch { e -> _uiState.value = _uiState.value.copy(isLoading = false, error = e.message) }
                .collect { overview ->
                    _uiState.value = _uiState.value.copy(
                        loops = overview.loops,
                        archivedLoops = overview.archivedLoops,
                        ungroupedEntries = overview.ungroupedEntries,
                        isLoading = false,
                    )
                }
        }

        // Chưa cấu hình nhà cung cấp thì mọi ghi nhận đều nằm lại ở trạng thái
        // chưa phân loại và không có gì báo cho người dùng biết vì sao — phân
        // loại chạy ở nền, thất bại của nó im lặng theo đúng thiết kế.
        viewModelScope.launch {
            settings.config.collect { config ->
                _uiState.value = _uiState.value.copy(isLlmConfigured = config.isConfigured)
            }
        }
    }

    fun submitTranscript(transcript: String) {
        viewModelScope.launch {
            loopEntryRepository.submitTranscript(transcript)
        }
    }

    /** Sau khi sửa Cài đặt: kéo lại toàn bộ hàng chờ thay vì chạm từng entry */
    fun retryAllUnclassified() {
        viewModelScope.launch {
            val count = loopEntryRepository.retryAllUnclassified()
            _uiState.value = _uiState.value.copy(
                message = if (count == 0) {
                    "Không còn ghi nhận nào đang chờ phân loại."
                } else {
                    "Đã xếp lại $count ghi nhận — kết quả sẽ báo bằng thông báo."
                },
            )
        }
    }

    fun messageShown() {
        _uiState.value = _uiState.value.copy(message = null)
    }
}
