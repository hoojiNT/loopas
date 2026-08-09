package com.loopassistant.app.ui.navigation

object LoopAssistantDestinations {
    const val DASHBOARD = "dashboard"
    const val SETTINGS = "settings"
    const val REVIEWS = "reviews"
    const val HISTORY = "history"

    const val LOOP_ID_ARG = "loopId"
    const val LOOP_DETAIL = "loop/{$LOOP_ID_ARG}"

    fun loopDetail(loopId: String) = "loop/$loopId"
}
