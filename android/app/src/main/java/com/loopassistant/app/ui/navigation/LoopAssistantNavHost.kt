package com.loopassistant.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.loopassistant.app.ui.dashboard.DashboardScreen
import com.loopassistant.app.ui.history.HistoryScreen
import com.loopassistant.app.ui.loop.LoopDetailScreen
import com.loopassistant.app.ui.review.ReviewScreen
import com.loopassistant.app.ui.settings.SettingsScreen

@Composable
fun LoopAssistantNavHost() {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = LoopAssistantDestinations.DASHBOARD) {
        composable(LoopAssistantDestinations.DASHBOARD) {
            DashboardScreen(
                onOpenSettings = { navController.navigate(LoopAssistantDestinations.SETTINGS) },
                onOpenReviews = { navController.navigate(LoopAssistantDestinations.REVIEWS) },
                onOpenHistory = { navController.navigate(LoopAssistantDestinations.HISTORY) },
                onOpenLoop = { loopId ->
                    navController.navigate(LoopAssistantDestinations.loopDetail(loopId))
                },
            )
        }
        composable(LoopAssistantDestinations.SETTINGS) {
            SettingsScreen(onBack = { navController.popBackStack() })
        }
        composable(LoopAssistantDestinations.REVIEWS) {
            ReviewScreen(onBack = { navController.popBackStack() })
        }
        composable(LoopAssistantDestinations.HISTORY) {
            HistoryScreen(onBack = { navController.popBackStack() })
        }
        composable(
            route = LoopAssistantDestinations.LOOP_DETAIL,
            arguments = listOf(
                navArgument(LoopAssistantDestinations.LOOP_ID_ARG) { type = NavType.StringType },
            ),
        ) {
            LoopDetailScreen(onBack = { navController.popBackStack() })
        }
    }
}
