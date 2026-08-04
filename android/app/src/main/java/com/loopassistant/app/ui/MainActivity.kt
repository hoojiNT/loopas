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
import com.loopassistant.app.ui.navigation.LoopAssistantNavHost
import com.loopassistant.app.ui.theme.LoopAssistantTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val requestNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* từ chối cũng không sao */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestNotificationPermissionIfNeeded()
        setContent {
            LoopAssistantTheme {
                Surface {
                    LoopAssistantNavHost()
                }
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
