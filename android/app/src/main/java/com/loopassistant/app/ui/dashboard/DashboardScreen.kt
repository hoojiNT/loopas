package com.loopassistant.app.ui.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.loopassistant.app.domain.loop.LoopSummary
import com.loopassistant.app.ui.common.formatShort
import com.loopassistant.app.ui.entry.LoopEntryCard
import com.loopassistant.app.ui.entry.ManualEntryDialog
import com.loopassistant.app.ui.loop.StuckAtExecutionWarning
import com.loopassistant.app.ui.loop.healthHeadline

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    onOpenSettings: () -> Unit,
    onOpenReviews: () -> Unit,
    onOpenLoop: (String) -> Unit,
    viewModel: DashboardViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsState()
    var showManualEntryDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.error) {
        uiState.error?.let { snackbarHostState.showSnackbar(it) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Loop Assistant") },
                actions = {
                    IconButton(onClick = onOpenReviews) {
                        Icon(Icons.Filled.DateRange, contentDescription = "Nhịp review")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = "Settings")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            FloatingActionButton(onClick = { showManualEntryDialog = true }) {
                Icon(Icons.Filled.Add, contentDescription = "Add entry")
            }
        },
    ) { padding ->
        DashboardContent(uiState = uiState, padding = padding, onOpenLoop = onOpenLoop)
    }

    if (showManualEntryDialog) {
        ManualEntryDialog(
            onDismiss = { showManualEntryDialog = false },
            onSubmit = { transcript ->
                viewModel.submitTranscript(transcript)
                showManualEntryDialog = false
            },
        )
    }
}

@Composable
private fun DashboardContent(
    uiState: DashboardUiState,
    padding: PaddingValues,
    onOpenLoop: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!uiState.isLoading && uiState.isEmpty) {
            item {
                Text(
                    "Chưa có ghi nhận nào. Vuốt gesture rồi nói, hoặc bấm + để nhập tay.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        if (uiState.loops.isNotEmpty()) {
            item { SectionHeader("Vòng lặp đang chạy") }
            items(uiState.loops, key = { it.loop.id }) { summary ->
                LoopSummaryCard(summary = summary, onClick = { onOpenLoop(summary.loop.id) })
            }
        }

        if (uiState.ungroupedEntries.isNotEmpty()) {
            item { SectionHeader("Chưa gom nhóm") }
            items(uiState.ungroupedEntries, key = { it.id }) { entry -> LoopEntryCard(entry) }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun LoopSummaryCard(summary: LoopSummary, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth(), onClick = onClick) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(summary.loop.label, style = MaterialTheme.typography.titleMedium)
            Text(healthHeadline(summary.health), style = MaterialTheme.typography.bodyMedium)

            summary.lastEntryAt?.let {
                Text(
                    "Gần nhất: ${it.formatShort()}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            if (summary.health.stuckAtExecution) {
                StuckAtExecutionWarning(summary.health, Modifier.padding(top = 8.dp))
            }
        }
    }
}
