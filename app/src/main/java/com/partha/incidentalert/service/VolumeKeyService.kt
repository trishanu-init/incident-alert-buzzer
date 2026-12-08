package com.partha.incidentalert.service

import android.accessibilityservice.AccessibilityService
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.partha.incidentalert.buzzer.Buzzer

/**
 * Accessibility service whose only job is to watch volume keys.
 * While the buzzer rings, a volume press stops it and is swallowed.
 * The rest of the time every key passes through untouched.
 */
class VolumeKeyService : AccessibilityService() {

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val isVolume = event.keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
            event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
            event.keyCode == KeyEvent.KEYCODE_VOLUME_MUTE
        if (!isVolume || !Buzzer.isRinging) return false
        if (event.action == KeyEvent.ACTION_DOWN) Buzzer.stop("volume key")
        return true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
}
