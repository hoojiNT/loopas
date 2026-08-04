package com.loopassistant.app.work

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.loopassistant.app.R
import com.loopassistant.app.domain.loop.LoopReview
import com.loopassistant.app.ui.MainActivity
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

private const val CHANNEL_ID = "review"

/**
 * Kênh riêng, không dùng chung với phân loại: review chạy theo lịch (có thể lúc
 * nửa đêm) và người dùng phải tắt được riêng nó mà không mất luôn phản hồi
 * tức thời sau mỗi lần ghi nhận.
 */
@Singleton
class ReviewNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    @SuppressLint("MissingPermission")
    fun notifyReviewReady(review: LoopReview) {
        if (!context.canPostNotifications()) return
        ensureChannel()

        val title = "Tổng kết ${review.cadence.displayNameVi.lowercase()} đã xong"
        val body = review.summary.ifBlank { review.cadence.promptVi }

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            review.id.hashCode(),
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

        NotificationManagerCompat.from(context).notify(review.id.hashCode(), notification)
    }

    private fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Tổng kết theo nhịp review",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Báo khi bản tổng kết tuần/quý đã sẵn sàng"
            },
        )
    }
}
