package com.loopassistant.app.work

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Trước Android 13 không có quyền POST_NOTIFICATIONS, nên mặc định là được gửi.
 * Dùng chung cho mọi notifier để quy tắc này chỉ tồn tại ở một chỗ.
 */
fun Context.canPostNotifications(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
