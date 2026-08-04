package com.loopassistant.app.ui.review

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.loopassistant.app.domain.loop.LoopReview
import com.loopassistant.app.ui.common.formatShort

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(
    onBack: () -> Unit,
    viewModel: ReviewViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.message) {
        uiState.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.messageShown()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Nhịp review") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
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
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    viewModel.cadences.forEach { cadence ->
                        OutlinedButton(
                            onClick = { viewModel.runNow(cadence) },
                            enabled = !uiState.isRunning(cadence),
                        ) {
                            Text(
                                if (uiState.isRunning(cadence)) {
                                    "Đang chạy…"
                                } else {
                                    "Tổng kết ${cadence.displayNameVi.lowercase()}"
                                },
                            )
                        }
                    }
                }
            }

            item {
                Text(
                    "Mỗi lần tổng kết gộp toàn bộ ghi nhận trong kỳ thành một lệnh gọi model " +
                        "duy nhất, nên chạy lại nhiều lần là tốn tiền thật.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }

            if (uiState.reviews.isEmpty() && !uiState.isLoading) {
                item {
                    Text(
                        "Chưa có bản tổng kết nào. Bản hằng tuần sẽ tự chạy, hoặc bấm nút ở trên.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            items(uiState.reviews, key = { it.id }) { review -> ReviewCard(review) }
        }
    }
}

@Composable
private fun ReviewCard(review: LoopReview) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                "${review.cadence.displayNameVi} · ${review.createdAt.formatShort()}",
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                "${review.entryCount} ghi nhận" +
                    (review.generatedByModel?.let { " · $it" } ?: ""),
                style = MaterialTheme.typography.labelSmall,
            )
            Text(
                review.summary,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}
