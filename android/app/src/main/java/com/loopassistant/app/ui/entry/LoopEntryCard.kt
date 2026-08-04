package com.loopassistant.app.ui.entry

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.loopassistant.app.domain.loop.LoopEntry

/**
 * Dùng chung giữa màn hình chính và màn hình chi tiết loop.
 *
 * [onClick] mở [EntryTriageSheet] — mọi ghi nhận đều sửa tay được, kể cả cái đã
 * có phán quyết của model, vì model chỉ nhìn thấy một transcript còn người dùng
 * biết vòng lặp thật sự đã diễn ra thế nào.
 */
@Composable
fun LoopEntryCard(entry: LoopEntry, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val classification = entry.classification

    Card(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(entry.rawTranscript, style = MaterialTheme.typography.bodyLarge)
            Text(
                if (classification != null) {
                    classification.loopType.displayNameVi +
                        (classification.interventionLevel?.let { " · ${it.displayNameVi}" } ?: "")
                } else {
                    // Nói thẳng lối ra: đây là hàng chờ review thủ công, không
                    // phải một trạng thái chết mà người dùng chỉ biết nhìn.
                    "Chưa phân loại · chạm để sửa tay"
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            classification?.summary
                ?.takeIf { it.isNotBlank() }
                ?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}
