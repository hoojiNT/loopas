package com.loopassistant.app.service

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.net.toUri

/**
 * Quyền vẽ đè lên ứng dụng khác — thứ duy nhất bong bóng nổi thực sự cần.
 *
 * Tách ra khỏi [OverlayBubbleController] vì ba nơi cùng phải hỏi: service
 * (không dựng bong bóng khi chưa có quyền), màn hình Cài đặt (bật công tắc thì
 * phải xin), và [com.loopassistant.app.ui.MainActivity] (khôi phục bong bóng
 * lúc mở app). Ba bản kiểm tra khác nhau là ba cơ hội để chúng lệch nhau.
 */
fun Context.canDrawOverlayBubble(): Boolean = Settings.canDrawOverlays(this)

/**
 * Không có API xin quyền tại chỗ cho overlay — bắt buộc đá người dùng sang màn
 * hình hệ thống, nên nơi gọi phải dùng launcher và kiểm tra lại khi quay về
 * thay vì tin vào kết quả trả về.
 */
fun overlayPermissionIntent(context: Context): Intent =
    Intent(
        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
        "package:${context.packageName}".toUri(),
    )
