package com.loopassistant.app.service

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

class LoopAccessibilityService : AccessibilityService() {

    private lateinit var overlayBubbleController: OverlayBubbleController

    override fun onServiceConnected() {
        super.onServiceConnected()
        overlayBubbleController = OverlayBubbleController(applicationContext)
        if (overlayBubbleController.hasOverlayPermission()) {
            overlayBubbleController.show()
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Phase 1: no-op. The overlay bubble is the only trigger surface for now.
    }

    override fun onInterrupt() {
        // Phase 1: no-op.
    }

    override fun onDestroy() {
        if (::overlayBubbleController.isInitialized) {
            overlayBubbleController.hide()
        }
        super.onDestroy()
    }
}
