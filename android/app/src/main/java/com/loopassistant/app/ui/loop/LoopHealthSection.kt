package com.loopassistant.app.ui.loop

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.loopassistant.app.domain.loop.LoopHealth
import com.loopassistant.app.domain.loop.LoopTrend
import kotlin.math.roundToInt

/**
 * Dòng cảnh báo khi loop mắc kẹt ở cấp EXECUTION — cờ trung tâm của framework.
 * Hiện ở cả màn hình chính lẫn chi tiết vì đây chính là thứ người dùng cần
 * thấy mà không phải đi tìm.
 */
@Composable
fun StuckAtExecutionWarning(health: LoopHealth, modifier: Modifier = Modifier) {
    Text(
        text = "Mắc kẹt ở cấp Thực thi ${health.consecutiveExecutionCount} vòng liên tiếp — " +
            "đã đến lúc xem lại Cấu trúc, không phải cố gắng thêm.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
        modifier = modifier,
    )
}

/** Một dòng tóm tắt sức khỏe, đủ ngắn để nằm trong card ở danh sách */
fun healthHeadline(health: LoopHealth): String {
    if (health.classifiedCount == 0) {
        return if (health.unclassifiedCount == 0) {
            "Chưa có ghi nhận nào"
        } else {
            "${health.unclassifiedCount} ghi nhận chưa phân loại"
        }
    }

    val evaluated = health.growthCount + health.decayCount
    val ratio = if (evaluated == 0) {
        // Loop toàn MAINTENANCE: không có chiều growth/decay để nói phần trăm.
        "Duy trì ${health.maintenanceCount}"
    } else {
        "Phát triển ${health.growthCount}/$evaluated (${(health.growthRatio * 100).roundToInt()}%)"
    }

    return "$ratio · ${health.trend.displayNameVi}"
}

/** Bảng chỉ số đầy đủ — chỉ dùng ở màn hình chi tiết, nơi có đủ chỗ */
@Composable
fun LoopHealthCard(health: LoopHealth, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(modifier = Modifier.fillMaxWidth()) {
                HealthStat("Phát triển", health.growthCount.toString(), Modifier.weight(1f))
                HealthStat("Trì trệ", health.decayCount.toString(), Modifier.weight(1f))
                HealthStat("Duy trì", health.maintenanceCount.toString(), Modifier.weight(1f))
                HealthStat("Chưa rõ", health.unclassifiedCount.toString(), Modifier.weight(1f))
            }

            Text(
                text = "Xu hướng: ${health.trend.displayNameVi}" +
                    if (health.trend == LoopTrend.INSUFFICIENT_DATA) {
                        " (cần ${LoopHealth.MIN_ENTRIES_FOR_TREND} ghi nhận có chiều growth/decay)"
                    } else {
                        ""
                    },
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 12.dp),
            )

            health.dominantInterventionLevel?.let { level ->
                Text(
                    text = "Cấp can thiệp hay gặp: ${level.displayNameVi}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = level.guidingQuestionVi,
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            if (health.stuckAtExecution) {
                StuckAtExecutionWarning(health, Modifier.padding(top = 12.dp))
            }

            // Đặt sau cảnh báo mắc kẹt vì nó trả lời đúng câu hỏi mà cảnh báo
            // kia để ngỏ: biết là có vấn đề rồi, nhưng sửa ở đâu.
            health.criteriaFailure.diagnosis?.let { diagnosis ->
                Text(
                    text = "Chẩn đoán: ${diagnosis.displayNameVi}",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 12.dp),
                )
                Text(
                    text = diagnosis.explanationVi,
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = "Nên can thiệp ở cấp: ${diagnosis.suggestedLevel.displayNameVi}",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun HealthStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
