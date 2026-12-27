package com.savoo.scclient.ui.haptics

actual object PlatformHaptics {
    actual fun impact(style: Int, intensity: Float, delayMs: Long) = Unit
}
