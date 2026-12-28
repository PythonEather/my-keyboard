package com.expressive.keyboard

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 12.2.1 beta 45: with any accessibility service on, Compose walks and sorts the keyboard's semantics tree after changes, even for a
 * service that never looks at it (one that only locks the screen, say). A deep profile showed this as about a fifth of the busy main
 * thread on a slow phone. [hidden] is true only when every enabled service can neither read window content nor asks for any
 * accessibility event, and touch exploration is off. When in doubt the tree stays.
 */
internal object KeyTree {
    var hidden by mutableStateOf(false)
        private set
    private var watching = false

    /** Asked each time the keyboard starts on a field, and when touch exploration changes. */
    fun refresh(context: Context) {
        val app = context.applicationContext
        val am = app.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager ?: return
        if (!watching) {
            watching = true
            runCatching { am.addTouchExplorationStateChangeListener { refresh(app) } }
        }
        hidden = runCatching { nobodyReads(am) }.getOrDefault(false)
    }

    private fun nobodyReads(am: AccessibilityManager): Boolean {
        if (am.isTouchExplorationEnabled) return false
        val services = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        // an empty list: Compose does no work then, and test tools that are not listed can still read the keys
        return services.isNotEmpty() && services.all {
            it.eventTypes == 0 && (it.capabilities and AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT) == 0
        }
    }
}
