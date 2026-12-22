package com.akirou.amusic

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent

/**
 * Only here so the island can sit above the status bar: an accessibility overlay may, a normal one may not.
 * It asks for no events and cannot read the screen.
 */
class IslandService : AccessibilityService() {
    companion object {
        var instance: IslandService? = null
            private set
    }

    override fun onServiceConnected() {
        instance = this
        IslandPref.onChange?.invoke()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        IslandPref.onChange?.invoke()
        return false
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
}
