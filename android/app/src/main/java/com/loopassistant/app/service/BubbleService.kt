package com.loopassistant.app.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.loopassistant.app.R
import com.loopassistant.app.ui.MainActivity

private const val CHANNEL_ID = "bubble"
private const val NOTIFICATION_ID = 1001
private const val TAG = "BubbleService"

/**
 * Giữ bong bóng nổi sống khi người dùng đang ở app khác.
 *
 * Trước đây việc này do một `AccessibilityService` làm, mà `onAccessibilityEvent`
 * của nó là no-op: service chỉ tồn tại để có một process sống mà treo bong bóng
 * vào. Dùng Accessibility API cho mục đích không phải trợ năng là lý do bị gỡ
 * khỏi Google Play, và nó bắt người dùng qua màn hình Cài đặt → Trợ năng —
 * bước rụng đắt nhất trong onboarding Android — để đổi lấy một service không xử
 * lý sự kiện nào.
 *
 * Foreground service kiểu `specialUse` là cái giá thay thế: một notification
 * thường trực. Đắt hơn về mặt hiển thị nhưng trung thực — app đang thực sự giữ
 * một thứ chạy nền, và người dùng có đúng một chỗ để tắt nó.
 */
class BubbleService : Service() {

    private lateinit var bubble: OverlayBubbleController

    override fun onCreate() {
        super.onCreate()
        bubble = OverlayBubbleController(applicationContext)
    }

    /**
     * `InlinedApi`: `FOREGROUND_SERVICE_TYPE_SPECIAL_USE` chỉ có từ API 34
     * nhưng là compile-time constant nên được nội tuyến — trên máy cũ hơn nó
     * chỉ là một số mà `ServiceCompat` bỏ qua, không phải một lời gọi API không
     * tồn tại.
     */
    @SuppressLint("InlinedApi")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Quyền có thể bị thu hồi giữa hai lần chạy. Không có nó thì bong bóng
        // không dựng được, mà một foreground service không làm gì lại càng khó
        // giải thích hơn là không có service nào.
        if (!canDrawOverlayBubble()) {
            stopSelf()
            return START_NOT_STICKY
        }

        ensureChannel()
        // Từ API 34 type phải khai báo cả lúc gọi chứ không chỉ trong manifest;
        // ServiceCompat lo phần rẽ nhánh theo phiên bản.
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        bubble.show()
        return START_STICKY
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.bubble_notification_title))
            .setContentText(getString(R.string.bubble_notification_body))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setContentIntent(openApp)
            .build()
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.bubble_channel_name),
                // LOW: notification này là điều kiện để bong bóng sống, không
                // phải một tin cần đọc. IMPORTANCE mặc định sẽ kêu mỗi lần bật.
                NotificationManager.IMPORTANCE_LOW,
            ).apply { description = getString(R.string.bubble_channel_description) },
        )
    }

    override fun onDestroy() {
        bubble.hide()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        /**
         * Chỉ gọi được khi app đang ở tiền cảnh — từ Android 12 việc khởi động
         * foreground service từ nền ném [android.app.ForegroundServiceStartNotAllowedException].
         * Bọc `runCatching` vì bong bóng là tiện ích phụ: không dựng được thì
         * người dùng vẫn mở app ghi tay được, làm sập app thì không.
         */
        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, BubbleService::class.java))
            }.onFailure { Log.w(TAG, "Không khởi động được bong bóng nổi", it) }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, BubbleService::class.java))
        }
    }
}
