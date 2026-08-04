package com.loopassistant.app.ui.entry

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.loopassistant.app.domain.loop.ClassificationSource
import com.loopassistant.app.domain.loop.GrowthLoopCriteria
import com.loopassistant.app.domain.loop.InterventionLevel
import com.loopassistant.app.domain.loop.LoopEntry
import com.loopassistant.app.domain.loop.LoopType
import com.loopassistant.app.domain.loop.ManualVerdict
import com.loopassistant.app.ui.common.formatShort

/**
 * Sửa tay một ghi nhận: gắn phán quyết, gom vào loop, gọi lại model, hoặc xoá.
 *
 * Đây là lối ra của hàng chờ chưa phân loại. Không có nó, entry bị
 * `InputPreFilter` chặn hoặc bị model từ chối sẽ nằm lại vĩnh viễn — và
 * `ClassificationSource.USER`, vốn được cả `ClassifyWorker` lẫn migration v1→v2
 * tính đến, không bao giờ xảy ra trong thực tế.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EntryTriageSheet(
    entry: LoopEntry,
    onDismiss: () -> Unit,
    viewModel: EntryTriageViewModel = hiltViewModel(),
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val loops by viewModel.activeLoops.collectAsState()

    // `key(entry.id)`: mở entry khác thì bắt đầu lại từ phán quyết của entry đó,
    // không mang theo lựa chọn dở dang của lần trước.
    var verdict by remember(entry.id) {
        mutableStateOf(entry.classification?.let(ManualVerdict::from) ?: ManualVerdict.EMPTY)
    }
    // Chỉ ghi phán quyết khi người dùng thật sự động vào phần phân loại. Người
    // vào đây chỉ để gom entry vào một loop mà bị đóng dấu "Trì trệ · tự gắn"
    // là kết luận bịa ra nhân danh họ — và nó ghi đè cả phán quyết của model.
    var verdictTouched by remember(entry.id) { mutableStateOf(false) }
    fun editVerdict(transform: (ManualVerdict) -> ManualVerdict) {
        verdict = transform(verdict)
        verdictTouched = true
    }
    var selectedLoopId by remember(entry.id) { mutableStateOf(entry.loopId) }
    var newLoopLabel by remember(entry.id) { mutableStateOf("") }
    var showDeleteConfirm by remember(entry.id) { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(entry.rawTranscript, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = entry.createdAt.formatShort() + " · " + entryStateLabel(entry),
                style = MaterialTheme.typography.labelMedium,
            )

            HorizontalDivider()

            Text("Tự phân loại", style = MaterialTheme.typography.titleMedium)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Loop duy trì", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Chỉ cần không fail, không cần tối ưu (ăn, ngủ, việc nhà)",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(
                    checked = verdict.isMaintenance,
                    onCheckedChange = { checked -> editVerdict { it.copy(isMaintenance = checked) } },
                )
            }

            // Ba tiêu chí chỉ có nghĩa với loop nằm trên chiều growth/decay —
            // MAINTENANCE đứng ngoài chiều đó, hỏi thêm chỉ gây hiểu nhầm.
            if (!verdict.isMaintenance) {
                CriterionRow(
                    label = "Có gì đó được giữ lại qua mỗi vòng",
                    checked = verdict.criteria.stateRetained,
                    onCheckedChange = { on -> editVerdict { it.withCriterion(stateRetained = on) } },
                )
                CriterionRow(
                    label = "Có tín hiệu phản hồi thật (bằng chứng, không phải cảm giác)",
                    checked = verdict.criteria.hasFeedbackSignal,
                    onCheckedChange = { on -> editVerdict { it.withCriterion(hasFeedbackSignal = on) } },
                )
                CriterionRow(
                    label = "Hành động thực sự được điều chỉnh theo phản hồi đó",
                    checked = verdict.criteria.adjustsBasedOnFeedback,
                    onCheckedChange = { on -> editVerdict { it.withCriterion(adjustsBasedOnFeedback = on) } },
                )
            }

            // Kết quả suy ra ngay tại chỗ: người dùng thấy được vì sao thiếu một
            // tiêu chí là đủ để loop rơi xuống DECAY, thay vì tự chọn nhãn.
            Text(
                text = "→ ${verdict.loopType.displayNameVi}",
                style = MaterialTheme.typography.titleSmall,
                color = if (verdict.loopType == LoopType.DECAY) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )

            if (!verdict.isMaintenance) {
                Text("Cấp can thiệp", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    InterventionLevel.entries.forEach { level ->
                        FilterChip(
                            selected = verdict.interventionLevel == level,
                            // Bấm lại chip đang chọn để bỏ chọn: cấp can thiệp
                            // được phép null, và không có cách nào khác để quay lại.
                            onClick = {
                                editVerdict { current ->
                                    current.copy(
                                        interventionLevel = level.takeIf {
                                            it != current.interventionLevel
                                        },
                                    )
                                }
                            },
                            label = { Text(level.displayNameVi) },
                        )
                    }
                }
                verdict.interventionLevel?.let {
                    Text(it.guidingQuestionVi, style = MaterialTheme.typography.bodySmall)
                }
            }

            OutlinedTextField(
                value = verdict.summary,
                onValueChange = { text -> editVerdict { it.copy(summary = text) } },
                label = { Text("Ghi chú (không bắt buộc)") },
                modifier = Modifier.fillMaxWidth(),
            )

            HorizontalDivider()

            Text("Vòng lặp", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = selectedLoopId == null && newLoopLabel.isBlank(),
                    onClick = {
                        selectedLoopId = null
                        newLoopLabel = ""
                    },
                    label = { Text("Chưa gom nhóm") },
                )
                loops.forEach { loop ->
                    FilterChip(
                        selected = selectedLoopId == loop.id && newLoopLabel.isBlank(),
                        onClick = {
                            selectedLoopId = loop.id
                            newLoopLabel = ""
                        },
                        label = { Text(loop.label) },
                    )
                }
            }

            OutlinedTextField(
                value = newLoopLabel,
                onValueChange = { newLoopLabel = it },
                label = { Text("Hoặc tạo loop mới") },
                supportingText = { Text("Trùng tên với loop sẵn có thì gom vào loop đó") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            HorizontalDivider()

            Button(
                onClick = {
                    viewModel.save(
                        entryId = entry.id,
                        verdict = verdict.takeIf { verdictTouched },
                        loopId = selectedLoopId,
                        newLoopLabel = newLoopLabel,
                    )
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (verdictTouched) "Lưu phán quyết" else "Lưu")
            }

            OutlinedButton(
                onClick = {
                    viewModel.reclassify(entry.id)
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Phân loại lại bằng model")
            }

            TextButton(
                onClick = { showDeleteConfirm = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Xoá ghi nhận", color = MaterialTheme.colorScheme.error)
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Xoá ghi nhận này?") },
            text = { Text("Không khôi phục được. Lưu trữ cả loop là việc khác, làm ở màn hình loop.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        viewModel.delete(entry.id)
                        onDismiss()
                    },
                ) {
                    Text("Xoá", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Huỷ") }
            },
        )
    }
}

@Composable
private fun CriterionRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun entryStateLabel(entry: LoopEntry): String {
    val classification = entry.classification ?: return "Chưa phân loại"
    val by = if (classification.source == ClassificationSource.USER) {
        "tự gắn"
    } else {
        classification.classifiedByModel ?: "model"
    }
    return "${classification.loopType.displayNameVi} · $by"
}

private fun ManualVerdict.withCriterion(
    stateRetained: Boolean = criteria.stateRetained,
    hasFeedbackSignal: Boolean = criteria.hasFeedbackSignal,
    adjustsBasedOnFeedback: Boolean = criteria.adjustsBasedOnFeedback,
): ManualVerdict = copy(
    criteria = GrowthLoopCriteria(
        stateRetained = stateRetained,
        hasFeedbackSignal = hasFeedbackSignal,
        adjustsBasedOnFeedback = adjustsBasedOnFeedback,
    ),
)
