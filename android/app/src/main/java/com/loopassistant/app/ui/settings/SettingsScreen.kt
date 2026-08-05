package com.loopassistant.app.ui.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.loopassistant.app.BuildConfig
import com.loopassistant.app.data.llm.LlmProvider

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsState()
    val config = state.config

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Cài đặt") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Nhà cung cấp LLM", style = MaterialTheme.typography.titleMedium)

            // FlowRow chứ không phải Row: các chip không vừa một dòng, dùng Row
            // thì chip "Tuỳ chỉnh" bị đẩy ra ngoài màn hình và không bấm được.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LlmPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = state.preset == preset,
                        onClick = { viewModel.applyPreset(preset) },
                        label = { Text(preset.labelVi) },
                    )
                }
            }

            OutlinedTextField(
                value = config.baseUrl,
                onValueChange = { new -> viewModel.edit { it.copy(baseUrl = new) } },
                label = { Text("Base URL") },
                supportingText = {
                    if (config.provider == LlmProvider.OPENAI_COMPAT) {
                        Text("Trên emulator, 10.0.2.2 là loopback của máy host (127.0.0.1)")
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = config.apiKey,
                onValueChange = { new -> viewModel.edit { it.copy(apiKey = new) } },
                label = { Text("API key") },
                supportingText = {
                    // Điều kiện đọc từ chính provider chứ không so với OPENAI_COMPAT:
                    // OpenRouter cũng nói giao thức đó nhưng bắt buộc phải có key.
                    if (!config.provider.requiresApiKey) {
                        Text("Để trống nếu server local không đòi xác thực")
                    } else if (config.apiKey.isBlank()) {
                        Text(
                            "Bắt buộc — thiếu key thì mọi lần ghi nhận đều nằm lại ở hàng chờ",
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            HorizontalDivider()

            // Model riêng cho từng tác vụ: phân loại là việc đơn giản nên đáng
            // dùng model rẻ/nhanh, còn tổng hợp pattern qua nhiều entry mới cần
            // model mạnh — chạy theo batch nên chịu được chậm.
            Text("Model theo tác vụ", style = MaterialTheme.typography.titleMedium)

            OutlinedTextField(
                value = config.classifyModel,
                onValueChange = { new -> viewModel.edit { it.copy(classifyModel = new) } },
                label = { Text("Phân loại (mỗi lần ghi nhận)") },
                supportingText = { Text("Nên là model instruct nhỏ, KHÔNG reasoning") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = config.summarizeModel,
                onValueChange = { new -> viewModel.edit { it.copy(summarizeModel = new) } },
                label = { Text("Tổng hợp (theo tuần/quý)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = config.classifyMaxTokens.toString(),
                    onValueChange = { new ->
                        new.toIntOrNull()?.let { n -> viewModel.edit { it.copy(classifyMaxTokens = n) } }
                    },
                    label = { Text("Trần token phân loại") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                    ),
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = config.summarizeMaxTokens.toString(),
                    onValueChange = { new ->
                        new.toIntOrNull()?.let { n -> viewModel.edit { it.copy(summarizeMaxTokens = n) } }
                    },
                    label = { Text("Trần token tổng hợp") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                    ),
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }

            Text(
                "Model reasoning tiêu phần lớn ngân sách token cho suy luận trước khi trả lời — " +
                    "đặt trần quá thấp sẽ nhận về nội dung rỗng.",
                style = MaterialTheme.typography.bodySmall,
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(onClick = viewModel::save) { Text("Lưu") }
                OutlinedButton(
                    onClick = viewModel::testConnection,
                    enabled = state.connectionTest !is ConnectionTest.Running,
                ) { Text("Kiểm tra kết nối") }
                if (state.saved) Text("Đã lưu", style = MaterialTheme.typography.bodySmall)
            }

            when (val test = state.connectionTest) {
                is ConnectionTest.Idle -> Unit
                is ConnectionTest.Running -> Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.padding(4.dp))
                    Text("Đang gọi… model local có thể mất vài phút.")
                }
                is ConnectionTest.Success -> Text(
                    "Kết nối được: ${test.modelId} (${test.elapsedMs / 1000}s)",
                    style = MaterialTheme.typography.bodyMedium,
                )
                is ConnectionTest.Failure -> Text(
                    test.message,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            HorizontalDivider()

            SpendSection(
                state = state,
                onRefreshCredit = viewModel::refreshCreditBalance,
            )

            HorizontalDivider()

            Button(onClick = {
                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }) {
                Text("Bật bong bóng nổi (Trợ năng)")
            }

            Text("Phiên bản ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall)
        }
    }
}

/**
 * Chi phí LLM đã đo được. Mục 3.3 architecture.md nói rất nhiều về tối ưu chi phí
 * nhưng trước đây không có chỗ nào hiện lên một con số thật — nên không ai biết
 * model tiering hay prompt caching có tác dụng hay không.
 */
@Composable
private fun SpendSection(
    state: SettingsUiState,
    onRefreshCredit: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Chi phí đã đo", style = MaterialTheme.typography.titleMedium)

        val spend = state.spend
        Text(
            when {
                spend.callCount == 0 -> "Chưa có lệnh gọi nào."
                // null ≠ 0.0: server local và Anthropic không báo tiền, hiện
                // "$0.00" cho chúng là nói dối chứ không phải làm tròn.
                spend.totalCostUsd == null ->
                    "${spend.callCount} lệnh gọi — nhà cung cấp không báo chi phí."
                else -> "%s qua %d lệnh gọi (%s / lệnh)".format(
                    spend.totalCostUsd.formatUsd(),
                    spend.callCount,
                    (spend.totalCostUsd / spend.callCount).formatUsd(),
                )
            },
            style = MaterialTheme.typography.bodyMedium,
        )

        if (spend.callCount > 0) {
            Text(
                "%,d token vào · %,d token ra · %,d đọc lại từ cache".format(
                    spend.totalInputTokens,
                    spend.totalOutputTokens,
                    spend.totalCachedInputTokens,
                ),
                style = MaterialTheme.typography.bodySmall,
            )
        }

        state.spendByModel.forEach { row ->
            Text(
                "· ${row.provider} · ${row.modelId} · ${row.task} — ${row.callCount} lệnh, " +
                    "${row.totalCostUsd?.formatUsd() ?: "—"}, ~${row.medianLatencyMs / 1000}s",
                style = MaterialTheme.typography.bodySmall,
            )
        }

        if (state.config.provider == LlmProvider.OPENROUTER) {
            OutlinedButton(
                onClick = onRefreshCredit,
                enabled = state.creditBalance !is CreditBalance.Running,
            ) { Text("Xem số dư OpenRouter") }

            when (val balance = state.creditBalance) {
                is CreditBalance.Idle -> Unit
                is CreditBalance.Running -> Text("Đang hỏi…", style = MaterialTheme.typography.bodySmall)
                is CreditBalance.Known -> Text(
                    listOfNotNull(
                        balance.remainingUsd?.let { "Còn ${it.formatUsd()}" },
                        balance.usedUsd?.let { "đã tiêu ${it.formatUsd()}" },
                    ).joinToString(", ").ifBlank { "Key không có trần riêng — dùng chung số dư tài khoản." },
                    style = MaterialTheme.typography.bodyMedium,
                )
                is CreditBalance.Failure -> Text(
                    balance.message,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

/**
 * Bốn chữ số thập phân, không phải hai: một lần phân loại tốn khoảng $0.0002, làm
 * tròn kiểu tiền tệ sẽ biến toàn bộ sổ thành $0.00 và vô dụng.
 */
private fun Double.formatUsd(): String = "$%.4f".format(this)
