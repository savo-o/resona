package com.savoo.scclient.compat

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import javax.swing.Timer

/**
 * Placeholder until a Chromium based view is wired in: pages do not load, so signing in,
 * likes, comments and captcha solving do not work on Windows yet.
 */
actual class WebView actual constructor(context: Context) {
    actual val settings: WebSettings = WebSettings()
    actual var webViewClient: WebViewClient = WebViewClient()
    actual var webChromeClient: WebChromeClient? = null
    actual var alpha: Float = 1f

    actual fun loadUrl(url: String) = Unit
    actual fun loadDataWithBaseURL(baseUrl: String?, data: String, mimeType: String?, encoding: String?, historyUrl: String?) = Unit
    actual fun reload() = Unit

    actual fun evaluateJavascript(script: String, resultCallback: ((String?) -> Unit)?) {
        resultCallback?.invoke(null)
    }

    actual fun destroy() = Unit

    actual fun postDelayed(action: () -> Unit, delayMillis: Long): Boolean {
        Timer(delayMillis.toInt()) { action() }.apply { isRepeats = false }.start()
        return true
    }
}

actual class CookieManager private constructor() {
    private val cookies = java.util.concurrent.ConcurrentHashMap<String, String>()

    actual fun setCookie(url: String, value: String) {
        cookies[url + "|" + value.substringBefore('=')] = value.substringBefore(';')
    }

    actual fun getCookie(url: String): String? =
        cookies.filterKeys { it.startsWith("$url|") }.values.joinToString("; ").ifEmpty { null }

    actual fun removeAllCookies(callback: ((Boolean) -> Unit)?) {
        cookies.clear()
        callback?.invoke(true)
    }

    actual fun flush() = Unit

    actual companion object {
        private val instance = CookieManager()
        actual fun getInstance(): CookieManager = instance
    }
}

@Composable
actual fun AndroidView(
    factory: (Context) -> WebView,
    modifier: Modifier,
    update: (WebView) -> Unit,
    onRelease: (WebView) -> Unit,
) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(
            "Вход через браузер пока не работает в версии для Windows\nBrowser sign-in is not available on Windows yet",
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
