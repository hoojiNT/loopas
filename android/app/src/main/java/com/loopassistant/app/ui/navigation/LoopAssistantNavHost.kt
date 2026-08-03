package com.loopassistant.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.loopassistant.app.ui.dashboard.DashboardScreen
import com.loopassistant.app.ui.settings.SettingsScreen

@Composable
fun LoopAssistantNavHost() {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = LoopAssistantDestinations.DASHBOARD) {
        composable(LoopAssistantDestinations.DASHBOARD) {
            DashboardScreen(onOpenSettings = { navController.navigate(LoopAssistantDestinations.SETTINGS) })
        }
        composable(LoopAssistantDestinations.SETTINGS) {
            SettingsScreen(onBack = { navController.popBackStack() })
        }
    }
}
