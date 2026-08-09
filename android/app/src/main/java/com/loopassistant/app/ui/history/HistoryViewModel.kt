package com.loopassistant.app.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.loopassistant.app.domain.loop.LoopEntry
import com.loopassistant.app.domain.loop.LoopEntryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class HistoryUiState(
    val query: String = "",
    val entries: List<LoopEntry> = emptyList(),
    val isLoading: Boolean = true,
) {
    val isEmpty: Boolean get() = !isLoading && entries.isEmpty()
}

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class HistoryViewModel @Inject constructor(
    repository: LoopEntryRepository,
) : ViewModel() {

    private val query = MutableStateFlow("")

    val uiState: StateFlow<HistoryUiState> =
        combine(
            query,
            // debounce vì mỗi ký tự gõ vào là một truy vấn Room mới; 200ms là
            // dưới ngưỡng người dùng cảm nhận được nhưng đủ để một lần gõ nhanh
            // không sinh ra chục lần quét bảng.
            query.debounce(SEARCH_DEBOUNCE_MS).flatMapLatest(repository::searchEntries),
        ) { current, entries ->
            HistoryUiState(query = current, entries = entries, isLoading = false)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = HistoryUiState(),
        )

    fun onQueryChange(value: String) {
        query.value = value
    }

    private companion object {
        const val SEARCH_DEBOUNCE_MS = 200L
    }
}
