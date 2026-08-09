package com.loopassistant.app.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.loopassistant.app.BuildConfig
import com.loopassistant.app.data.llm.LlmProvider
import com.loopassistant.app.service.BubbleService
import com.loopassistant.app.service.canDrawOverlayBubble
import com.loopassistant.app.service.overlayPermissionIntent

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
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

            BubbleSection(
                enabled = state.bubbleEnabled,
                onEnabledChange = viewModel::setBubbleEnabled,
            )

            HorizontalDivider()

            ExportSection(
                state = state.export,
                suggestedFileName = viewModel::suggestedExportFileName,
                onExport = viewModel::exportTo,
            )

            ImportSection(
                state = state.import,
                onImport = viewModel::importFrom,
            )

            Text("Phiên bản ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall)
        }
    }
}

/**
 * Xuất dữ liệu.
 *
 * Dùng trình chọn file của hệ thống (SAF) chứ không tự ghi vào một thư mục:
 * không cần thêm quyền bộ nhớ nào, và người dùng chọn được chỗ mà họ thật sự
 * lấy lại được — Drive, thẻ nhớ, máy khác.
 */
@Composable
private fun ExportSection(
    state: ExportState,
    suggestedFileName: () -> String,
    onExport: (Uri) -> Unit,
) {
    val createDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> uri?.let(onExport) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Dữ liệu của bạn", style = MaterialTheme.typography.titleMedium)
        Text(
            "Xuất toàn bộ loop, ghi nhận, review và sổ chi phí ra một file JSON. " +
                "App không đồng bộ lên đâu cả, nên đây là bản sao duy nhất khi bạn đổi máy.",
            style = MaterialTheme.typography.bodySmall,
        )

        OutlinedButton(
            onClick = { createDocument.launch(suggestedFileName()) },
            enabled = state != ExportState.Running,
        ) {
            Text("Xuất dữ liệu ra JSON")
        }

        when (state) {
            is ExportState.Idle -> Unit
            is ExportState.Running -> Text("Đang ghi…", style = MaterialTheme.typography.bodySmall)
            // Nói ra con số: một bản backup rỗng và một bản backup hỏng trông
            // giống hệt nhau nếu chỉ báo "xong".
            is ExportState.Done -> Text(
                "Đã xuất ${state.entryCount} ghi nhận.",
                style = MaterialTheme.typography.bodySmall,
            )
            is ExportState.Failure -> Text(
                state.message,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/**
 * Nhập dữ liệu — **thay thế toàn bộ**, không phải nhập chồng.
 *
 * Vì nó xoá sạch dữ liệu đang có, hộp xác nhận là bắt buộc và phải nói ra hậu
 * quả bằng lời chứ không phải "Bạn chắc chứ?". Người mở màn hình này thường
 * đang khôi phục sau khi mất máy, tức là đang lo — đó là lúc dễ bấm bừa nhất.
 */
@Composable
private fun ImportSection(
    state: ImportState,
    onImport: (Uri) -> Unit,
) {
    var pendingUri by remember { mutableStateOf<Uri?>(null) }

    val openDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> pendingUri = uri }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = { openDocument.launch(arrayOf("application/json")) },
            enabled = state != ImportState.Running,
        ) {
            Text("Nhập từ file JSON")
        }
        Text(
            "Thay thế toàn bộ dữ liệu đang có bằng nội dung file. Dùng khi khôi phục máy mới.",
            style = MaterialTheme.typography.bodySmall,
        )

        when (state) {
            is ImportState.Idle -> Unit
            is ImportState.Running -> Text("Đang nạp…", style = MaterialTheme.typography.bodySmall)
            is ImportState.Done -> Text(
                "Đã nạp ${state.summary.entries} ghi nhận, ${state.summary.loops} vòng lặp, " +
                    "${state.summary.reviews} bản review.",
                style = MaterialTheme.typography.bodySmall,
            )
            is ImportState.Failure -> Text(
                state.message,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }

    pendingUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingUri = null },
            title = { Text("Thay thế toàn bộ dữ liệu?") },
            text = {
                Text(
                    "Mọi vòng lặp, ghi nhận, review và sổ chi phí hiện có sẽ bị xoá và " +
                        "thay bằng nội dung file. Không hoàn tác được.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingUri = null
                    onImport(uri)
                }) {
                    Text("Thay thế")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingUri = null }) { Text("Huỷ") }
            },
        )
    }
}

/**
 * Công tắc bong bóng nổi.
 *
 * Bong bóng cần đúng một quyền — vẽ đè lên ứng dụng khác — nhưng Android không
 * cho xin tại chỗ, phải đá sang màn hình hệ thống rồi tự kiểm tra lại lúc quay
 * về. Vì vậy trạng thái thật của công tắc là **giao** của hai thứ: người dùng
 * muốn bật, và hệ thống cho phép. Lưu mỗi lựa chọn của người dùng thì công tắc
 * sẽ hiện "bật" trong khi chẳng có bong bóng nào.
 */
@Composable
private fun BubbleSection(
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    var hasPermission by remember { mutableStateOf(context.canDrawOverlayBubble()) }

    // Quyền có thể bị đổi ngoài app (Cài đặt hệ thống), nên đọc lại mỗi lần màn
    // hình quay lại tiền cảnh chứ không chỉ lúc dựng.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasPermission = context.canDrawOverlayBubble()
                if (hasPermission && enabled) BubbleService.start(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        // Kết quả trả về luôn là RESULT_CANCELED cho màn hình này — chỉ có cách
        // hỏi lại hệ thống.
        hasPermission = context.canDrawOverlayBubble()
        if (hasPermission) {
            onEnabledChange(true)
            BubbleService.start(context)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Bong bóng ghi nhận", style = MaterialTheme.typography.titleMedium)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Hiện bong bóng nổi trên mọi ứng dụng", modifier = Modifier.weight(1f))
            Switch(
                checked = enabled && hasPermission,
                onCheckedChange = { wantOn ->
                    when {
                        !wantOn -> {
                            onEnabledChange(false)
                            BubbleService.stop(context)
                        }
                        hasPermission -> {
                            onEnabledChange(true)
                            BubbleService.start(context)
                        }
                        else -> permissionLauncher.launch(overlayPermissionIntent(context))
                    }
                },
            )
        }

        Text(
            if (enabled && !hasPermission) {
                "Đã bật nhưng thiếu quyền vẽ đè — chạm công tắc để cấp lại."
            } else {
                "Cần quyền vẽ đè lên ứng dụng khác. Khi bật sẽ có một notification " +
                    "thường trực: đó là điều kiện Android đòi để giữ bong bóng sống."
            },
            style = MaterialTheme.typography.bodySmall,
        )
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
