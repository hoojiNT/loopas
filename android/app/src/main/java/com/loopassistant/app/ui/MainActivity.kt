package com.loopassistant.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Surface
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.loopassistant.app.data.settings.CapturePreferences
import com.loopassistant.app.service.BubbleService
import com.loopassistant.app.service.canDrawOverlayBubble
import com.loopassistant.app.ui.navigation.LoopAssistantNavHost
import com.loopassistant.app.ui.theme.LoopAssistantTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var capturePreferences: CapturePreferences

    private val requestNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* từ chối cũng không sao */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestNotificationPermissionIfNeeded()
        restoreBubbleIfEnabled()
        setContent {
            LoopAssistantTheme {
                Surface {
                    LoopAssistantNavHost()
                }
            }
        }
    }

    /**
     * Bong bóng nổi phải sống lại sau khi hệ thống thu hồi process.
     *
     * Đặt ở đây chứ không ở `Application.onCreate` vì từ Android 12 khởi động
     * một foreground service khi app chưa ở tiền cảnh sẽ ném
     * `ForegroundServiceStartNotAllowedException` — lúc `Application.onCreate`
     * chạy thì Activity còn chưa dựng. Cố tình không dùng
     * `RECEIVE_BOOT_COMPLETED`: đổi một quyền lấy một quyền thì không giải quyết
     * gì, và bong bóng sống lại ở lần mở app kế tiếp là đủ cho một app ghi chú
     * cá nhân.
     */
    private fun restoreBubbleIfEnabled() {
        lifecycleScope.launch {
            if (capturePreferences.isBubbleEnabled() && canDrawOverlayBubble()) {
                BubbleService.start(this@MainActivity)
            }
        }
    }

    /**
     * Phân loại chạy ở nền, nên notification là kênh DUY NHẤT đưa phán quyết
     * trở lại người dùng. Từ API 33 quyền này phải xin lúc chạy — khai báo
     * trong manifest thôi là không đủ, và nếu thiếu thì notification bị nuốt
     * im lặng, không có lỗi nào để lần ra.
     */
    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
