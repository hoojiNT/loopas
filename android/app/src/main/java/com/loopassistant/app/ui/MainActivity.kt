package com.loopassistant.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Surface
import com.loopassistant.app.ui.navigation.LoopAssistantNavHost
import com.loopassistant.app.ui.theme.LoopAssistantTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            LoopAssistantTheme {
                Surface {
                    LoopAssistantNavHost()
                }
            }
        }
    }
}
