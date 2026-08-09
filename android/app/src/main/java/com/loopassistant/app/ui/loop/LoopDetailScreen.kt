package com.loopassistant.app.ui.loop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.loopassistant.app.domain.loop.Loop
import com.loopassistant.app.domain.loop.LoopEntry
import com.loopassistant.app.ui.entry.EntryTriageSheet
import com.loopassistant.app.ui.entry.LoopEntryCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoopDetailScreen(
    onBack: () -> Unit,
    viewModel: LoopDetailViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var showMenu by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showMergeDialog by remember { mutableStateOf(false) }
    var triageEntry by remember { mutableStateOf<LoopEntry?>(null) }

    LaunchedEffect(uiState.error) {
        uiState.error?.let { snackbarHostState.showSnackbar(it) }
    }

    LaunchedEffect(uiState.message) {
        uiState.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.messageShown()
        }
    }

    val loop = uiState.loop

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(loop?.label ?: "Vòng lặp") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                    }
                },
                actions = {
                    if (loop != null) {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Tuỳ chọn")
                        }
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("Đổi tên") },
                                onClick = {
                                    showMenu = false
                                    showRenameDialog = true
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(if (loop.isActive) "Lưu trữ (dừng hẳn)" else "Mở lại")
                                },
                                onClick = {
                                    showMenu = false
                                    viewModel.setArchived(loop.isActive)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Gộp vào vòng lặp khác") },
                                enabled = uiState.mergeCandidates.isNotEmpty(),
                                onClick = {
                                    showMenu = false
                                    showMergeDialog = true
                                },
                            )
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (loop != null && !loop.isActive) {
                item {
                    Text(
                        "Loop này đã lưu trữ — không còn được gợi ý khi gom cụm ghi nhận mới.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            item { LoopHealthCard(uiState.health) }

            if (uiState.entries.isEmpty() && !uiState.isLoading) {
                item {
                    Text(
                        "Chưa có ghi nhận nào thuộc loop này.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            } else {
                item {
                    Text(
                        "Ghi nhận (${uiState.entries.size})",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                items(uiState.entries, key = { it.id }) { entry ->
                    LoopEntryCard(entry, onClick = { triageEntry = entry })
                }
            }
        }
    }

    triageEntry?.let { entry ->
        EntryTriageSheet(entry = entry, onDismiss = { triageEntry = null })
    }

    if (showRenameDialog && loop != null) {
        RenameLoopDialog(
            currentLabel = loop.label,
            onDismiss = { showRenameDialog = false },
            onConfirm = { label ->
                viewModel.rename(label)
                showRenameDialog = false
            },
        )
    }

    if (showMergeDialog && loop != null) {
        MergeLoopDialog(
            sourceLabel = loop.label,
            entryCount = uiState.entries.size,
            candidates = uiState.mergeCandidates,
            onDismiss = { showMergeDialog = false },
            onConfirm = { targetId ->
                showMergeDialog = false
                viewModel.mergeInto(targetId, onMerged = onBack)
            },
        )
    }
}

/**
 * Chọn loop đích để gộp vào.
 *
 * Nói rõ hai điều trước khi làm, vì thao tác này **xoá** loop hiện tại và không
 * hoàn tác được: bao nhiêu ghi nhận sẽ chuyển đi, và loop nào biến mất. Người
 * dùng tới đây chính vì đang có hai loop trùng, tức là đang lẫn lộn — hộp thoại
 * phải nêu tên cả hai chứ không chỉ hỏi "chắc chưa?".
 */
@Composable
private fun MergeLoopDialog(
    sourceLabel: String,
    entryCount: Int,
    candidates: List<Loop>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var selectedId by remember { mutableStateOf<String?>(null) }
    val selected = candidates.firstOrNull { it.id == selectedId }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Gộp \"$sourceLabel\" vào") },
        text = {
            Column {
                Text(
                    "$entryCount ghi nhận sẽ chuyển sang vòng lặp bạn chọn, " +
                        "và \"$sourceLabel\" bị xoá. Không hoàn tác được.",
                    style = MaterialTheme.typography.bodySmall,
                )
                // Chặn trần chiều cao: danh sách loop có thể dài, mà nút "Gộp"
                // bị đẩy khỏi màn hình thì hộp thoại thành ngõ cụt.
                LazyColumn(
                    modifier = Modifier
                        .padding(top = 12.dp)
                        .heightIn(max = 280.dp),
                ) {
                    items(candidates, key = { it.id }) { candidate ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedId = candidate.id }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = candidate.id == selectedId,
                                onClick = { selectedId = candidate.id },
                            )
                            Text(
                                // Nói rõ loop đích đang lưu trữ: gộp vào một
                                // loop đã dừng thì entry mới cũng không được
                                // gom vào đó nữa.
                                if (candidate.isActive) {
                                    candidate.label
                                } else {
                                    "${candidate.label} (đã lưu trữ)"
                                },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { selected?.let { onConfirm(it.id) } },
                enabled = selected != null,
            ) {
                Text("Gộp")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Huỷ") }
        },
    )
}

@Composable
private fun RenameLoopDialog(
    currentLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var label by remember { mutableStateOf(currentLabel) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Đổi tên vòng lặp") },
        text = {
            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                singleLine = true,
                label = { Text("Tên loop") },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(label) },
                enabled = label.isNotBlank(),
            ) {
                Text("Lưu")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Huỷ") }
        },
    )
}
