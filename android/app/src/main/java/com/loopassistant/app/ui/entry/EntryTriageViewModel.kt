package com.loopassistant.app.ui.entry

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.loopassistant.app.domain.loop.Loop
import com.loopassistant.app.domain.loop.LoopEntryRepository
import com.loopassistant.app.domain.loop.LoopRepository
import com.loopassistant.app.domain.loop.ManualVerdict
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Hậu trường của [EntryTriageSheet] — nơi người dùng sửa tay một ghi nhận.
 *
 * Dùng chung cho cả màn hình chính lẫn chi tiết loop: hàng chờ chưa gom nhóm ở
 * màn hình chính và một entry lỗi nằm giữa lịch sử của một loop cần đúng những
 * thao tác như nhau.
 */
@HiltViewModel
class EntryTriageViewModel @Inject constructor(
    private val entryRepository: LoopEntryRepository,
    private val loopRepository: LoopRepository,
) : ViewModel() {

    /** Ứng viên để gom cụm — loop đã lưu trữ không xuất hiện, đúng như khi LLM gom */
    val activeLoops: StateFlow<List<Loop>> = loopRepository.observeLoops()
        .map { loops -> loops.sortedBy { it.label.lowercase() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    /**
     * Một lần lưu duy nhất cho cả phán quyết lẫn chỗ đứng của entry: hai thao
     * tác riêng biệt sẽ khiến người dùng lưu nửa vời rồi đóng màn hình.
     *
     * [newLoopLabel] thắng [loopId] khi cả hai cùng có — người vừa gõ tên loop
     * mới rõ ràng đang muốn tạo nó.
     */
    fun save(
        entryId: String,
        verdict: ManualVerdict?,
        loopId: String?,
        newLoopLabel: String,
    ) {
        viewModelScope.launch {
            val label = newLoopLabel.trim()
            val targetLoopId = if (label.isNotEmpty()) {
                loopRepository.findOrCreateByLabel(label).id
            } else {
                loopId
            }

            entryRepository.assignToLoop(entryId, targetLoopId)
            // Sau assignToLoop, để phán quyết đọc lại loopId vừa ghi thay vì
            // giữ bản chụp cũ trong bộ nhớ.
            verdict?.let { entryRepository.applyManualVerdict(entryId, it) }
        }
    }

    fun reclassify(entryId: String) {
        viewModelScope.launch { entryRepository.requestReclassification(entryId) }
    }

    fun delete(entryId: String) {
        viewModelScope.launch { entryRepository.delete(entryId) }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
