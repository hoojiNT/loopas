package com.loopassistant.app.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.loopassistant.app.domain.loop.LoopEntry
import com.loopassistant.app.ui.common.formatShort
import com.loopassistant.app.ui.entry.EntryTriageSheet
import com.loopassistant.app.ui.entry.LoopEntryCard

/**
 * Lịch sử toàn bộ ghi nhận, có tìm kiếm.
 *
 * Trước đây không có màn hình nào đọc lại được dữ liệu đã ghi: dashboard chỉ
 * hiện loop và hàng chờ chưa gom nhóm, và không có truy vấn tìm kiếm nào trong
 * DAO. Nghĩa là app nhận input, giữ lại state, nhưng người dùng không lấy ra
 * được — theo đúng `GrowthLoopCriteria` thì bản thân nó là một DECAY loop.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    onBack: () -> Unit,
    viewModel: HistoryViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsState()
    var triageEntry by remember { mutableStateOf<LoopEntry?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Lịch sử") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = uiState.query,
                onValueChange = viewModel::onQueryChange,
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                singleLine = true,
                label = { Text("Tìm trong ghi nhận") },
            )

            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (uiState.isEmpty) {
                    item {
                        Text(
                            if (uiState.query.isBlank()) {
                                "Chưa có ghi nhận nào."
                            } else {
                                "Không có ghi nhận nào khớp \"${uiState.query}\"."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }

                items(uiState.entries, key = { it.id }) { entry ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        // Thời điểm là thứ người dùng dùng để định vị khi lật
                        // lại — "hôm đó" chứ không phải "cái nào".
                        Text(
                            entry.createdAt.formatShort(),
                            style = MaterialTheme.typography.labelSmall,
                        )
                        LoopEntryCard(entry, onClick = { triageEntry = entry })
                    }
                }
            }
        }
    }

    triageEntry?.let { entry ->
        EntryTriageSheet(entry = entry, onDismiss = { triageEntry = null })
    }
}
