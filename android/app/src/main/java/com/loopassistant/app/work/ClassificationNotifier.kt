package com.loopassistant.app.work

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.loopassistant.app.R
import com.loopassistant.app.domain.loop.LoopClassification
import com.loopassistant.app.domain.loop.LoopType
import com.loopassistant.app.ui.MainActivity
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

private const val CHANNEL_ID = "classification"

/**
 * Vì phân loại chạy ở nền, notification là kênh duy nhất đưa phán quyết trở lại
 * người dùng — và quan trọng hơn, đưa *câu hỏi dẫn dắt* tới đúng lúc họ còn nhớ
 * bối cảnh. Framework chỉ có tác dụng nếu nó nói chuyện lại với người dùng.
 */
@Singleton
class ClassificationNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    @SuppressLint("MissingPermission")
    fun notifyClassified(entryId: String, classification: LoopClassification, loopLabel: String?) {
        if (!canNotify()) return
        ensureChannel()

        val title = buildString {
            append(classification.loopType.displayNameVi)
            loopLabel?.let { append(" · $it") }
        }

        // Với loop có vấn đề, thứ đáng hiện không phải bản tóm tắt mà là điều
        // kiện đang thiếu và câu hỏi phải tự trả lời.
        val body = when (classification.loopType) {
            LoopType.MAINTENANCE -> classification.summary
            else -> buildString {
                classification.criteria.missingConditions().firstOrNull()?.let { appendLine(it) }
                classification.interventionLevel?.let { append(it.guidingQuestionVi) }
            }.trim().ifBlank { classification.summary }
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            entryId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        NotificationManagerCompat.from(context).notify(entryId.hashCode(), notification)
    }

    private fun canNotify(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED

    private fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Kết quả phân loại",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Báo khi một lần ghi nhận đã được phân loại xong"
            },
        )
    }
}
