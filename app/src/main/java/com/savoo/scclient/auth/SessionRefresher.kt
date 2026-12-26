package com.savoo.scclient.auth

import android.util.Base64
import com.savoo.scclient.data.model.TokenResponse
import com.savoo.scclient.data.remote.BROWSER_USER_AGENT
import com.savoo.scclient.data.remote.soundCloudHydration
import com.savoo.scclient.debug.DebugLog
import com.savoo.scclient.di.PlainHttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SessionRefresher @Inject constructor(
    private val tokenStore: TokenStore,
    @PlainHttpClient private val client: OkHttpClient,
) {
    private val mutex = Mutex()
    private var lastFailedToken: String? = null
    private var lastFailedAt = 0L

    suspend fun refresh(
        rejectedToken: String,
        clientId: String,
        accountRejected: Boolean = false,
    ): String? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = tokenStore.accessToken ?: return@withLock null
            if (current != rejectedToken) return@withLock current
            val now = System.currentTimeMillis()
            if (lastFailedToken == current && now - lastFailedAt < 30000L) return@withLock null
            val oauth = attempt { refreshOAuth(clientId, rejectedToken) }
            val refreshed = oauth.getOrNull() ?: attempt {
                refreshWebSession(clientId, rejectedToken).also { token ->
                    if (token == null && oauth.isSuccess &&
                        (accountRejected || verifyAccount(clientId, rejectedToken) == 401)
                    ) {
                        tokenStore.expireIfCurrent(rejectedToken)
                    }
                }
            }.getOrNull()
            if (refreshed == null) {
                lastFailedToken = current
                lastFailedAt = now
            } else {
                lastFailedToken = null
            }
            refreshed
        }
    }

    private fun refreshOAuth(clientId: String, rejectedToken: String): String? {
        val refreshToken = tokenStore.refreshToken ?: return null
        val authToken = cookieValue(tokenStore.webCookies, "oauth_token") ?: rejectedToken
        val jwtClientId = jwtClientId(authToken)
        val refreshClientId = jwtClientId ?: clientId
        val request = Request.Builder().url(OAuthConfig.TOKEN_URL)
            .header("User-Agent", BROWSER_USER_AGENT)
            .post(FormBody.Builder()
                .add("grant_type", "refresh_token")
                .add("client_id", refreshClientId)
                .add("refresh_token", refreshToken)
                .build())
            .build()
        return client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val error = runCatching { JSONObject(body).optString("error") }.getOrNull()
                if (response.code == 400 && (error == "invalid_grant" || error == "invalid_client")) {
                    DebugLog.log(TAG, "OAuth refresh rejected ($error) using ${if (jwtClientId != null) "token client_id" else "fallback client_id"}")
                    return@use null
                }
                error("OAuth refresh failed: ${response.code}")
            }
            val json = JSONObject(body)
            val access = json.optString("access_token").takeIf { it.isNotBlank() && it != "null" }
                ?: error("Missing access token")
            DebugLog.log(TAG, "OAuth refresh succeeded using ${if (jwtClientId != null) "token client_id" else "fallback client_id"}")
            tokenStore.saveRefreshedSession(
                rejectedToken,
                TokenResponse(
                    access,
                    json.optString("refresh_token").takeIf { it.isNotBlank() && it != "null" } ?: refreshToken,
                    json.optLong("expires_in"),
                    json.optString("scope"),
                ),
            )
        }
    }

    private fun refreshWebSession(clientId: String, rejectedToken: String): String? {
        val cookies = tokenStore.webCookies?.takeIf { it.isNotBlank() } ?: return null
        val request = Request.Builder().url("https://soundcloud.com/")
            .header("User-Agent", BROWSER_USER_AGENT)
            .header("Cookie", cookies)
            .header("Cache-Control", "no-cache")
            .build()
        return client.newCall(request).execute().use { response ->
            check(response.isSuccessful || response.code == 401)
            if (response.code == 401) return@use null
            val html = response.body?.string() ?: error("Missing session page")
            val updatedCookies = response.headers.values("Set-Cookie").map { it.substringBefore(';') }
            val token = updatedCookies.firstOrNull { it.startsWith("oauth_token=") }
                ?.substringAfter('=')?.takeIf { it.isNotBlank() && it != rejectedToken }
                ?: sessionToken(html)
                ?: return@use null
            if (token == rejectedToken) return@use null
            val status = verifyAccount(clientId, token)
            if (status == 401) return@use null
            check(status in 200..299)
            val refresh = updatedCookies.firstOrNull { it.startsWith("oauth_refresh_token=") }
                ?.substringAfter('=')?.takeIf { it.isNotBlank() } ?: tokenStore.refreshToken
            tokenStore.saveRefreshedSession(rejectedToken, TokenResponse(token, refresh, 0, null), updatedCookies)
        }
    }

    private fun verifyAccount(clientId: String, token: String): Int {
        val request = Request.Builder()
            .url("https://api-v2.soundcloud.com/me?client_id=$clientId")
            .header("User-Agent", BROWSER_USER_AGENT)
            .header("Authorization", "OAuth $token")
            .build()
        return client.newCall(request).execute().use { response ->
            if (response.isSuccessful) {
                check(JSONObject(response.body?.string().orEmpty()).optLong("id") > 0)
            }
            response.code
        }
    }

    private inline fun <T> attempt(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Result.failure(failure)
    }

    private fun sessionToken(html: String): String? {
        for (entry in soundCloudHydration(html)) {
            val session = entry.optJSONObject("data")?.optJSONObject("session") ?: continue
            for (key in listOf("oauth_token", "access_token")) {
                session.optString(key).takeIf { it.isNotBlank() && it != "null" }?.let { return it }
            }
        }
        return null
    }

    private companion object {
        const val TAG = "SessionRefresher"

        fun cookieValue(cookies: String?, name: String): String? =
            cookies?.split(';')
                ?.map { it.trim() }
                ?.firstOrNull { it.startsWith("$name=") }
                ?.substringAfter('=')
                ?.takeIf { it.isNotBlank() }

        fun jwtClientId(token: String?): String? {
            val payload = token?.split('.')?.takeIf { it.size >= 2 }?.get(1) ?: return null
            return runCatching {
                val bytes = Base64.decode(payload, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
                JSONObject(String(bytes, Charsets.UTF_8))
                    .optString("client_id")
                    .takeIf { it.isNotBlank() && it != "null" }
            }.getOrNull()
        }
    }
}
