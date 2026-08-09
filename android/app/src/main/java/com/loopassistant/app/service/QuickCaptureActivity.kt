package com.loopassistant.app.service

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.loopassistant.app.ui.theme.LoopAssistantTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@AndroidEntryPoint
class QuickCaptureActivity : ComponentActivity() {

    private val viewModel: QuickCaptureViewModel by viewModels()
    private lateinit var speechRecognitionManager: SpeechRecognitionManager

    private val requestAudioPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            startListening()
        } else {
            viewModel.onRecognitionFailed("Chưa có quyền micro — bật trong Cài đặt để ghi nhận bằng giọng nói.")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        speechRecognitionManager = SpeechRecognitionManager(applicationContext)

        setContent {
            LoopAssistantTheme {
                Surface {
                    QuickCaptureScreen(viewModel = viewModel, onFinish = { finish() })
                }
            }
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            startListening()
        } else {
            requestAudioPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun startListening() {
        lifecycleScope.launch {
            runCatching { speechRecognitionManager.listen(onPartial = viewModel::onPartialTranscript) }
                .onSuccess { transcript -> viewModel.submit(transcript) }
                .onFailure { viewModel.onRecognitionFailed(it.message ?: "Không nhận được giọng nói.") }
        }
    }
}

private const val AUTO_FINISH_DELAY_MS = 900L

@Composable
private fun QuickCaptureScreen(viewModel: QuickCaptureViewModel, onFinish: () -> Unit) {
    val uiState by viewModel.uiState.collectAsState()

    LaunchedEffect(uiState) {
        if (uiState is QuickCaptureUiState.Saved) {
            delay(AUTO_FINISH_DELAY_MS)
            onFinish()
        }
    }

    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        when (val state = uiState) {
            is QuickCaptureUiState.Listening -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Đang nghe…", style = MaterialTheme.typography.headlineSmall)
                if (state.partial.isNotBlank()) {
                    Text(state.partial, style = MaterialTheme.typography.bodyLarge)
                }
            }
            is QuickCaptureUiState.Saving -> CircularProgressIndicator()
            // Chỉ báo đã lưu rồi đóng ngay — phán quyết phân loại sẽ tới sau
            // bằng notification, không giữ người dùng lại chờ.
            is QuickCaptureUiState.Saved ->
                Text("Đã lưu · đang phân loại", style = MaterialTheme.typography.headlineSmall)
            is QuickCaptureUiState.Error ->
                Text(state.message, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
