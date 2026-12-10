package com.savoo.scclient.security

/** No Windows Hello yet: the app lock falls back to the PIN. */
actual object PlatformBiometrics {
    actual fun isAvailable(): Boolean = false
    actual fun enrollmentState(): String? = null
    actual fun authenticate(reason: String, fallbackTitle: String, onResult: (Boolean) -> Unit) = onResult(false)
}
