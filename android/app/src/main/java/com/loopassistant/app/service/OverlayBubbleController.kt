package com.loopassistant.app.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.ImageView
import kotlin.math.abs
import androidx.core.graphics.toColorInt
import androidx.core.net.toUri
import com.loopassistant.app.R

/**
 * Bong bóng nổi kéo thả được. Chạm vào mở [QuickCaptureActivity]. Giai đoạn 1:
 * chạy được nhưng chưa trau chuốt (chưa có icon riêng, chưa có animation).
 */
class OverlayBubbleController(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var bubbleView: View? = null

    fun hasOverlayPermission(): Boolean = Settings.canDrawOverlays(context)

    fun requestOverlayPermission() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            "package:${context.packageName}".toUri(),
        ).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
        context.startActivity(intent)
    }

    /**
     * Lint đòi override `performClick` cho "custom view" — nhưng đây là
     * `ImageView` chuẩn: nó đã có `performClick` thật, và listener chạm bên dưới
     * gọi đúng vào đó, nên yêu cầu accessibility đằng sau cảnh báo này đã được
     * đáp ứng.
     */
    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        if (bubbleView != null || !hasOverlayPermission()) return

        val view = ImageView(context).apply {
            setImageResource(android.R.drawable.ic_btn_speak_now)
            setBackgroundColor("#6650A4".toColorInt())
            // Bong bóng là cửa vào chính của app — không có nhãn thì trình đọc
            // màn hình chỉ đọc được "hình ảnh", và nó nằm đè lên mọi ứng dụng khác.
            contentDescription = context.getString(R.string.overlay_bubble_description)
            setOnClickListener { openQuickCapture() }
        }

        val overlayType = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        val params = WindowManager.LayoutParams(
            /* w = */ 140,
            /* h = */ 140,
            /* type = */ overlayType,
            /* flags = */ WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            /* format = */ PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 200
        }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false

        view.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - initialTouchX
                    val dy = event.rawY - initialTouchY
                    // Chỉ tính là kéo khi vượt touch slop: ngón tay luôn rung
                    // vài pixel, coi mọi rung đó là kéo thì cú chạm bị nuốt mất
                    // và bong bóng gần như không bấm được.
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) moved = true
                    params.x = initialX + dx.toInt()
                    params.y = initialY + dy.toInt()
                    windowManager.updateViewLayout(v, params)
                    true
                }
                // Đi qua performClick thay vì gọi thẳng startActivity: đó là
                // đường mà trình đọc màn hình kích hoạt view, nên nếu bỏ qua nó
                // thì bong bóng chỉ dùng được bằng ngón tay.
                MotionEvent.ACTION_UP -> {
                    if (!moved) v.performClick()
                    true
                }
                else -> false
            }
        }

        windowManager.addView(view, params)
        bubbleView = view
    }

    private fun openQuickCapture() {
        val intent = Intent(context, QuickCaptureActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    }

    fun hide() {
        bubbleView?.let { runCatching { windowManager.removeView(it) } }
        bubbleView = null
    }
}
