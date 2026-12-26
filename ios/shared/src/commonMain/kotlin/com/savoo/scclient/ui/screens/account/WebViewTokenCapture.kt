package com.savoo.scclient.ui.screens.account

import com.savoo.scclient.compat.*
import com.savoo.scclient.compat.Log
import com.savoo.scclient.debug.DebugLog

private const val LOG_TAG = "ResonaLogin"

/** Hosts a SoundCloud login flow may need to leave soundcloud.com for (Google/Facebook/Apple
 * consent screens). Everything else stays blocked so this never turns into an open browser. */
private val ALLOWED_AUTH_HOSTS = listOf(
    "soundcloud.com",
    "captcha-delivery.com",
    "accounts.google.com",
    "appleid.apple.com",
    "www.facebook.com",
    "m.facebook.com",
)

private fun isAllowedAuthHost(host: String): Boolean =
    ALLOWED_AUTH_HOSTS.any { host == it || host.endsWith(".$it") }

/**
 * Shared SoundCloud web-session sniffing: pulls the OAuth token either off the `Authorization`
 * header of the page's own API calls, or out of the `window.__sc_hydration` JS blob once the
 * page has loaded, plus the session cookies. Used by both the visible (manual) and hidden
 * (auto-fill) login WebViews so the capture logic only lives in one place.
 */
class WebViewTokenCapture(
    private val onTokenCaptured: (String) -> Unit = {},
    private val onCookiesCaptured: (String) -> Unit = {},
    private val onPageLoaded: (() -> Unit)? = null,
) {
    private var mobilePageUrl: String? = null
    var currentToken: String? = null
        private set
    var currentCookies: String? = null
        private set
    var returnedFromSignIn = false
        private set

    fun cookiesFromManager(): String? {
        val manager = CookieManager.getInstance()
        val primary = manager.getCookie("https://soundcloud.com/")
        val mobile = manager.getCookie("https://m.soundcloud.com/")
        return mergeAuthCookies(primary, mobile)
    }

    fun mobilePageToken(): String? = mobilePageUrl?.let { url ->
        oauthTokenFromCookies(CookieManager.getInstance().getCookie(url))
    }

    fun newClient(): WebViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val host = request.url.host.orEmpty()
            val allowed = isAllowedAuthHost(host)
            if (!request.isForMainFrame) return !allowed
            DebugLog.log(LOG_TAG, "navigation to $host -> ${if (allowed) "allowed" else "blocked"}")
            return !allowed
        }

        override fun shouldInterceptRequest(
            view: WebView,
            request: WebResourceRequest,
        ): WebResourceResponse? {
            val url = request.url.toString()
            val auth = request.requestHeaders?.get("Authorization")
            if (auth != null && auth.startsWith("OAuth ") && currentToken == null &&
                url.contains("api-v2.soundcloud.com")
            ) {
                val t = auth.removePrefix("OAuth ")
                if (t.length > 20) {
                    DebugLog.log(LOG_TAG, "token captured from Authorization header on ${request.url.host}${request.url.path}")
                    captureToken(t)
                }
            }
            return super.shouldInterceptRequest(view, request)
        }

        override fun onPageFinished(view: WebView, url: String?) {
            DebugLog.log(LOG_TAG, "page finished: ${url?.substringBefore('?')?.substringBefore('#')}")
            onPageLoaded?.invoke()
            val uri = url?.let { Uri.parse(it) }
            val soundCloudPage = isSoundCloudWebPage(uri)
            val pageUrl = url?.substringBefore('?')?.substringBefore('#')
            if (uri?.scheme == "https" && uri.host == "m.soundcloud.com" && pageUrl != null) {
                mobilePageUrl = pageUrl
            }
            if (uri != null && soundCloudPage && (uri.host == "soundcloud.com" || uri.host == "m.soundcloud.com") &&
                uri.path == "/signin/post-signin-redirect"
            ) {
                returnedFromSignIn = true
            }
            val canCapture = returnedFromSignIn || (soundCloudPage && uri != null && !isAuthFlowPage(uri))
            if (soundCloudPage && currentToken == null && canCapture) {
                val cookieToken = mobilePageToken() ?: pageUrl?.let {
                    oauthTokenFromCookies(CookieManager.getInstance().getCookie(it))
                } ?: oauthTokenFromCookies(cookiesFromManager())
                if (cookieToken != null && captureToken(cookieToken)) {
                    DebugLog.log(LOG_TAG, "token captured from SoundCloud session cookie")
                    return
                }
                extractHydrationToken(view) { t ->
                    DebugLog.log(LOG_TAG, "hydration extraction result: ${if (t != null) "found token" else "none"}")
                    if (t != null && currentToken == null) captureToken(t)
                }
            }
        }
    }

    private fun captureToken(token: String): Boolean {
        if (currentToken != null) return false
        currentToken = token
        currentCookies = withCookieValue(cookiesFromManager(), "oauth_token", token)
        currentCookies?.let(onCookiesCaptured)
        onTokenCaptured(token)
        return true
    }
}

internal fun isSoundCloudWebPage(url: Uri?): Boolean =
    url?.scheme == "https" && url.host?.let { it == "soundcloud.com" || it.endsWith(".soundcloud.com") } == true

private fun isAuthFlowPage(url: Uri): Boolean {
    val host = url.host.orEmpty().lowercase()
    if (host == "secure.soundcloud.com" || host.startsWith("api-auth.")) return true
    val path = url.path.orEmpty()
    return host.endsWith("soundcloud.com") &&
        path.startsWith("/signin") &&
        path != "/signin/post-signin-redirect"
}

private fun mergeAuthCookies(primary: String?, mobile: String?): String? {
    val kept = primary.orEmpty().split(';').map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
    val names = kept.map { it.substringBefore('=') }.toMutableSet()
    mobile.orEmpty().split(';').map { it.trim() }.forEach { pair ->
        val name = pair.substringBefore('=')
        if (pair.isNotEmpty() && name in setOf("oauth_token", "oauth_refresh_token") &&
            pair.substringAfter('=', "").isNotBlank() && names.add(name)
        ) {
            kept += pair
        }
    }
    return kept.joinToString("; ").ifEmpty { null }
}

private fun withCookieValue(cookies: String?, name: String, value: String): String {
    val kept = cookies.orEmpty().split(';')
        .map { it.trim() }
        .filter { it.isNotEmpty() && it.substringBefore('=') != name }
    return (kept + "$name=$value").joinToString("; ")
}

private fun extractHydrationToken(view: WebView, onResult: (String?) -> Unit) {
    val js = """
        (function() {
            try {
                var scripts = document.querySelectorAll('script');
                for (var i = 0; i < scripts.length; i++) {
                    var t = scripts[i].textContent || '';
                    if (t.indexOf('__sc_hydration') === -1) continue;
                    var re = /window\.__sc_hydration\s*=\s*(\[[\s\S]*?\])\s*;?\s*$/m;
                    var m = re.exec(t);
                    if (!m) continue;
                    var d = JSON.parse(m[1]);
                    for (var j = 0; j < d.length; j++) {
                        var s = d[j].data && d[j].data.session;
                        if (s && s.oauth_token) return 'token:' + s.oauth_token;
                        if (s && s.access_token) return 'token:' + s.access_token;
                    }
                }
            } catch(e) {}
            return 'none';
        })()
    """.trimIndent()

    view.evaluateJavascript(js) { result ->
        val raw = result?.removeSurrounding("\"")
            ?.replace("\\\"", "\"")
        when {
            raw?.startsWith("token:") == true -> onResult(raw.removePrefix("token:"))
            else -> onResult(null)
        }
    }
}
