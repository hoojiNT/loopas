package com.loopassistant.app.ui.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.loopassistant.app.domain.loop.LoopEntryRepository
import com.loopassistant.app.domain.loop.LoopReviewRepository
import com.loopassistant.app.domain.loop.ReviewCadence
import com.loopassistant.app.work.ReviewScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.time.Instant
import javax.inject.Inject

@HiltViewModel
class ReviewViewModel @Inject constructor(
    private val entryRepository: LoopEntryRepository,
    reviewRepository: LoopReviewRepository,
    private val scheduler: ReviewScheduler,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ReviewUiState())
    val uiState: StateFlow<ReviewUiState> = _uiState

    /** Cadence hiện lên UI — DAILY đã chạy real-time sau mỗi ghi nhận, không cần nút riêng */
    val cadences: List<ReviewCadence> = ReviewCadence.entries.filter { it.shouldBatchLlmCall }

    init {
        viewModelScope.launch {
            reviewRepository.observeReviews()
                .catch { e -> _uiState.value = _uiState.value.copy(isLoading = false, message = e.message) }
                .collect { reviews ->
                    _uiState.value = _uiState.value.copy(reviews = reviews, isLoading = false)
                }
        }

        viewModelScope.launch {
            combine(cadences.map { cadence -> scheduler.observeRunning(cadence) }) { flags ->
                cadences.filterIndexed { index, _ -> flags[index] }.toSet()
            }.collect { running -> _uiState.value = _uiState.value.copy(running = running) }
        }
    }

    /**
     * Kiểm tra cửa sổ dữ liệu trước khi enqueue: người dùng bấm nút thì phải
     * nhận được phản hồi ngay, mà một worker không có gì để tổng kết sẽ kết
     * thúc im lặng (đúng như thiết kế cho lần chạy theo lịch).
     */
    fun runNow(cadence: ReviewCadence) {
        viewModelScope.launch {
            val now = Instant.now()
            val entries = entryRepository.getEntriesBetween(cadence.windowStart(now), now)
            if (entries.isEmpty()) {
                _uiState.value = _uiState.value.copy(
                    message = "Chưa có ghi nhận nào trong ${cadence.window.toDays()} ngày qua.",
                )
                return@launch
            }

            scheduler.runNow(cadence)
            _uiState.value = _uiState.value.copy(
                message = "Đang tổng kết ${entries.size} ghi nhận ở nền — sẽ báo khi xong.",
            )
        }
    }

    fun messageShown() {
        _uiState.value = _uiState.value.copy(message = null)
    }
}
