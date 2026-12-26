package com.savoo.scclient.data.remote

import com.savoo.scclient.compat.*
import com.savoo.scclient.debug.DebugLog
import com.savoo.scclient.compat.Log
import com.savoo.scclient.auth.TokenStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Runs like/unlike through a real (headless) WebView's `fetch()` instead of a plain HTTP client,
 * since SoundCloud's edge protection (DataDome) blocks the "create a like" write from a bare
 * OkHttp client even with browser-shaped headers, but allows it from an actual browser/WebView
 * JS engine's own fetch. Must stay attached to a window (see MainActivity) - Android throttles
 * JS timers on unattached WebViews, which otherwise makes calls fail unpredictably.
 */
class WebViewApiBridge(
    private val clientIdProvider: ClientIdProvider,
    private val tokenStore: TokenStore,
    private val challenge: DataDomeChallenge,
) {
    private var webView: WebView? = null
    private var pageGeneration = 0
    private val callMutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var nextCallId = 0
    private var staleSessionChecked = false

    @Volatile
    var lastResponseBody: String? = null
        private set

    @Volatile
    var lastResponsePayload: JSONObject? = null
        private set

    @Volatile
    private var cachedAppVersion: String? = null

    private val TAG = "WebViewApiBridge"

    fun setWebView(wv: WebView) {
        wv.settings.javaScriptEnabled = true
        wv.settings.domStorageEnabled = true
        wv.settings.javaScriptCanOpenWindowsAutomatically = false
        wv.settings.setSupportMultipleWindows(false)
        wv.settings.userAgentString = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        webView = wv
        if (!staleSessionChecked) {
            staleSessionChecked = true
            if (!tokenStore.isLoggedIn.value) {
                runCatching {
                    CookieManager.getInstance().removeAllCookies(null)
                    WebStorage.getInstance().deleteAllData()
                }
                DebugLog.log(TAG, "signed out at start: cleared leftover web session")
            }
        }
        wv.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                Log.d(TAG, "page loaded: $url")
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val host = request.url.host.orEmpty()
                val allowed = host == "soundcloud.com" || host.endsWith(".soundcloud.com") ||
                    host.endsWith(".captcha-delivery.com")
                if (!allowed) Log.w(TAG, "blocked navigation to $host")
                return !allowed
            }
        }
        syncCookiesToWebView()
        wv.loadUrl(BRIDGE_PAGE_URL)

        // This page loads once at cold start, usually before the user has logged in. Reload it
        // (with freshly-synced cookies) whenever login state changes to true, so the bridge's
        // fetches run in an authenticated page context instead of being stuck on the pre-login
        // session for the rest of the process's lifetime.
        tokenStore.isLoggedIn
            .onEach { loggedIn ->
                if (loggedIn) {
                    webView?.let { reloadBridgePage(it) }
                }
            }
            .launchIn(scope)
    }

    private fun syncCookiesToWebView() {
        val cookies = tokenStore.webCookies ?: return
        val cookieManager = CookieManager.getInstance()
        cookies.split(";").forEach { pair ->
            val trimmed = pair.trim()
            if (trimmed.isNotEmpty() && !trimmed.startsWith("datadome=")) {
                cookieManager.setCookie("https://soundcloud.com", trimmed)
            }
        }
        cookieManager.flush()
    }

    // Returns the real HTTP status code (0 if the request never completed at all - timeout/JS
    // error/no page) so callers can tell "404, already in the desired state" apart from a real
    // failure, rather than collapsing everything into a single success/failure bit.
    suspend fun likeTrack(userId: Long, trackId: Long): Int = executeFetch(
        method = "PUT",
        url = "https://api-v2.soundcloud.com/users/$userId/track_likes/$trackId"
    )

    suspend fun likeTrackResponse(userId: Long, trackId: Long): BridgeResponse = executeRequest(
        method = "PUT",
        url = "https://api-v2.soundcloud.com/users/$userId/track_likes/$trackId",
        solveChallenge = false,
    )

    suspend fun ackSpamWarning(urn: String): BridgeResponse = executeRequest(
        method = "POST",
        url = "https://api-v2.soundcloud.com/me/spam_warnings/${Uri.encode(urn)}/ack",
    )

    suspend fun unlikeTrack(userId: Long, trackId: Long): Int = executeFetch(
        method = "DELETE",
        url = "https://api-v2.soundcloud.com/users/$userId/track_likes/$trackId"
    )

    suspend fun deleteComment(commentId: Long): Int = executeFetch(
        method = "DELETE",
        url = "https://api-v2.soundcloud.com/comments/$commentId",
    )

    suspend fun postComment(trackId: Long, body: String, timestampMs: Long): Int {
        val query = "body=" + URLEncoder.encode(body, "UTF-8") + "&timestamp=$timestampMs"
        return executeFetch(
            method = "POST",
            url = "https://api-v2.soundcloud.com/tracks/$trackId/comments",
            extraQuery = query,
        )
    }

    suspend fun updateMe(json: String): BridgeResponse = executeRequest(
        method = "PUT",
        url = "https://api-v2.soundcloud.com/me",
        jsonBody = json,
    )

    suspend fun uploadAvatar(base64: String): BridgeResponse = executeRequest(
        method = "PUT",
        url = "https://api-v2.soundcloud.com/me/profile/avatar",
        jsonBody = JSONObject().put("image_data", base64).toString(),
        timeoutMs = 45_000,
    )

    suspend fun deleteAvatar(): BridgeResponse = executeRequest(
        method = "DELETE",
        url = "https://api-v2.soundcloud.com/me/profile/avatar",
    )

    suspend fun createPlaylist(json: String): BridgeResponse = executeRequest(
        method = "POST",
        url = "https://api-v2.soundcloud.com/playlists",
        jsonBody = json,
    )

    suspend fun updatePlaylist(playlistId: Long, json: String): BridgeResponse = executeRequest(
        method = "PUT",
        url = "https://api-v2.soundcloud.com/playlists/$playlistId",
        jsonBody = json,
    )

    suspend fun deletePlaylist(playlistId: Long): BridgeResponse = executeRequest(
        method = "DELETE",
        url = "https://api-v2.soundcloud.com/playlists/$playlistId",
    )

    private suspend fun executeFetch(
        method: String,
        url: String,
        jsonBody: String? = null,
        contentType: String = "application/json",
        extraQuery: String? = null,
    ): Int = executeRequest(method, url, jsonBody, contentType, extraQuery).code

    // Serialized (callMutex) so two near-simultaneous taps can't clobber each other's result via
    // the shared window state, and polled (not a fixed delay) so a slow-but-successful request
    // isn't misread as a failure.
    private suspend fun executeRequest(
        method: String,
        url: String,
        jsonBody: String? = null,
        contentType: String = "application/json",
        extraQuery: String? = null,
        timeoutMs: Long = 10_000,
        solveChallenge: Boolean = true,
    ): BridgeResponse {
        val first = executeOnce(method, url, jsonBody, contentType, extraQuery, timeoutMs)
        if (method != "GET") challenge.recordWrite(first.code, first.body, afterSolve = false)
        if (!solveChallenge) return first
        val challengeUrl = DataDomeChallenge.challengeUrl(first.code, first.body) ?: return first
        if (!challenge.solve(challengeUrl)) return first
        val retried = executeOnce(method, url, jsonBody, contentType, extraQuery, timeoutMs)
        if (method != "GET") challenge.recordWrite(retried.code, retried.body, afterSolve = true)
        return retried
    }

    private suspend fun executeOnce(
        method: String,
        url: String,
        jsonBody: String?,
        contentType: String,
        extraQuery: String?,
        timeoutMs: Long,
    ): BridgeResponse {
        val queuedAt = SystemClock.elapsedRealtime()
        return callMutex.withLock {
            val lockedAt = SystemClock.elapsedRealtime()
            val wv = webView ?: return@withLock BridgeResponse(0, null)
            var generation = awaitPage(wv, 6000)
            if (generation == null) {
                // A heavy SoundCloud page can stay in `loading` forever (or land on an error
                // document after a bad network transition). Reload once so the next poll gets a
                // fresh JS context instead of failing every write for the rest of the process.
                val host = wv.url?.let { Uri.parse(it).host }
                DebugLog.log(TAG, "$method ${url.substringAfter("soundcloud.com")}: bridge page not ready (host=$host), reloading")
                reloadBridgePage(wv)
                generation = awaitPage(wv, 12000)
            }
            if (generation == null) {
                val host = wv.url?.let { Uri.parse(it).host }
                DebugLog.log(TAG, "$method ${url.substringAfter("soundcloud.com")}: bridge page unavailable, host=$host")
                return@withLock BridgeResponse(0, null)
            }
            val readyAt = SystemClock.elapsedRealtime()

            val version = appVersion(generation)
            if (webView !== wv || pageGeneration != generation) return@withLock BridgeResponse(0, null)
            val clientId = clientIdProvider.cachedOrFallback()
            val token = tokenStore.accessToken.orEmpty()
            val fullUrl = buildString {
                append(url)
                append("?client_id=").append(clientId)
                if (version != null) append("&app_version=").append(version)
                append("&app_locale=en")
                if (extraQuery != null) append("&").append(extraQuery)
            }
            val slot = "__bridgeCall${nextCallId++}"

            val headersJs = if (jsonBody == null) {
                "{ 'Authorization': ${JSONObject.quote("OAuth $token")} }"
            } else {
                "{ 'Authorization': ${JSONObject.quote("OAuth $token")}, 'Content-Type': ${JSONObject.quote(contentType)} }"
            }
            val bodyJs = if (jsonBody == null) "" else ", body: ${JSONObject.quote(jsonBody)}"

            val js = """
                (function() {
                    window.$slot = { done: false, result: null };
                    if (!($PAGE_READY_JS)) {
                        window.$slot.result = JSON.stringify({code: 0, ok: false, error: 'page_unavailable'});
                        window.$slot.done = true;
                        return;
                    }
                    fetch(${JSONObject.quote(fullUrl)}, {
                        method: ${JSONObject.quote(method)},
                        credentials: 'include',
                        headers: $headersJs$bodyJs
                    }).then(function(resp) {
                        return resp.text().then(function(body) {
                            window.$slot.result = JSON.stringify({code: resp.status, ok: resp.ok, body: body});
                            window.$slot.done = true;
                        });
                    }).catch(function(e) {
                        window.$slot.result = JSON.stringify({code: 0, ok: false, error: e.message});
                        window.$slot.done = true;
                    });
                })()
            """.trimIndent()

            withContext(Dispatchers.Main) { wv.evaluateJavascript(js, null) }

            val readJs = "(function() { var s = window.$slot; return (s && s.done) ? s.result : null; })()"
            val raw = withTimeoutOrNull(timeoutMs) {
                var result: String? = null
                while (result == null) {
                    result = evalOnMain(wv, readJs)
                    if (result == null) delay(250)
                }
                result
            }
            // Clean up the per-call slot so it doesn't accumulate on the page's window object.
            withContext(Dispatchers.Main) { wv.evaluateJavascript("delete window.$slot;", null) }

            val decoded = runCatching { JSONTokener(raw.orEmpty()).nextValue() as? String }.getOrNull()
                ?: raw?.removeSurrounding("\"")?.replace("\\\"", "\"")
            lastResponseBody = decoded
            lastResponsePayload = runCatching {
                JSONObject(JSONObject(decoded.orEmpty()).getString("body"))
            }.getOrNull()
            Log.d(TAG, "$method $url -> ${decoded?.take(500)}")
            val code = Regex("\"code\":(\\d+)").find(decoded.orEmpty())?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val body = runCatching { JSONObject(decoded.orEmpty()).optString("body") }.getOrNull()
            val finishedAt = SystemClock.elapsedRealtime()
            DebugLog.log(
                TAG,
                "$method ${url.substringAfter("soundcloud.com")} -> $code, queue ${lockedAt - queuedAt} ms, page ${readyAt - lockedAt} ms, fetch ${finishedAt - readyAt} ms",
            )
            BridgeResponse(code, body)
        }
    }

    private suspend fun reloadBridgePage(wv: WebView) {
        if (webView !== wv) return
        pageGeneration++
        cachedAppVersion = null
        withContext(Dispatchers.Main) {
            syncCookiesToWebView()
            wv.loadUrl(BRIDGE_PAGE_URL)
        }
    }

    // Only the committed origin matters here: waiting for readyState to leave `loading`
    // can hang forever if one of the page's subresources never finishes.
    private suspend fun awaitPage(wv: WebView, timeoutMs: Long): Int? = withTimeoutOrNull(timeoutMs) {
        while (webView === wv) {
            val generation = pageGeneration
            if (evalOnMain(wv, PAGE_READY_JS) == "true" && webView === wv && pageGeneration == generation) {
                return@withTimeoutOrNull generation
            }
            delay(250)
        }
        null
    }

    private suspend fun appVersion(generation: Int): String? {
        cachedAppVersion?.let { return it }
        val wv = webView ?: return null
        val raw = evalOnMain(wv, "(function() { return window.__sc_version || (window.webpackJsonp && window.__sc_version) || null; })()")
        val value = raw?.removeSurrounding("\"")?.takeIf { it.isNotBlank() && it != "null" }
        Log.d(TAG, "app_version from page: $value")
        if (webView === wv && pageGeneration == generation) cachedAppVersion = value
        return value
    }

    private suspend fun evalOnMain(wv: WebView, js: String): String? = withContext(Dispatchers.Main) {
        val deferred = CompletableDeferred<String?>()
        wv.evaluateJavascript(js) { result -> deferred.complete(result?.takeIf { it != "null" }) }
        withTimeoutOrNull(3000) { deferred.await() }
    }

    private companion object {
        const val BRIDGE_PAGE_URL = "https://soundcloud.com/discover"
        const val PAGE_READY_JS =
            "(location.origin === 'https://soundcloud.com' || location.origin === 'https://m.soundcloud.com')"
    }
}

data class BridgeResponse(val code: Int, val body: String?) {
    val isSuccess: Boolean get() = code in 200..299
}
