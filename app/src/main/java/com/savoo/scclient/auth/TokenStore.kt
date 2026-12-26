package com.savoo.scclient.auth

import android.content.Context
import android.content.SharedPreferences
import com.savoo.scclient.data.local.createSecurePrefs
import com.savoo.scclient.data.model.TokenResponse
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TokenStore internal constructor(private val prefs: SharedPreferences) {
    @Inject constructor(@ApplicationContext context: Context) :
        this(createSecurePrefs(context, "sc_auth_secure_prefs"))

    private val _isLoggedIn = MutableStateFlow(accessToken != null)
    val isLoggedIn = _isLoggedIn.asStateFlow()

    private val _sessionExpired = MutableStateFlow(prefs.getBoolean(KEY_EXPIRED, false))
    val sessionExpired = _sessionExpired.asStateFlow()

    private val lock = Any()

    var accessToken: String?
        get() = prefs.getString(KEY_ACCESS, null)
        private set(value) { prefs.edit().putString(KEY_ACCESS, value).apply() }

    var refreshToken: String?
        get() = prefs.getString(KEY_REFRESH, null)
            ?: webCookies?.split(';')?.map { it.trim() }
                ?.firstOrNull { it.startsWith("oauth_refresh_token=") }
                ?.substringAfter('=')?.takeIf { it.isNotBlank() }
        private set(value) { prefs.edit().putString(KEY_REFRESH, value).apply() }

    fun save(token: TokenResponse) = synchronized(lock) {
        accessToken = token.accessToken
        refreshToken = token.refreshToken
        syncAuthCookies(token.accessToken, token.refreshToken)
        acknowledgeSessionExpiry()
        _isLoggedIn.value = true
    }

    fun saveWebSession(accessTokenValue: String, cookies: String?) = synchronized(lock) {
        if (cookies != null) webCookies = cookies
        val cookieRefresh = cookieValue(webCookies, "oauth_refresh_token")
        accessToken = accessTokenValue
        refreshToken = cookieRefresh
        syncAuthCookies(accessTokenValue, cookieRefresh)
        acknowledgeSessionExpiry()
        _isLoggedIn.value = true
    }

    fun saveWebToken(accessTokenValue: String) = synchronized(lock) {
        accessToken = accessTokenValue
        refreshToken = null
        syncAuthCookies(accessTokenValue, null)
        acknowledgeSessionExpiry()
        _isLoggedIn.value = true
    }

    fun saveCookies(cookies: String) = synchronized(lock) {
        webCookies = cookies
    }

    fun replaceCookie(pair: String) = synchronized(lock) {
        val name = pair.substringBefore("=")
        val kept = webCookies.orEmpty().split(";")
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.substringBefore("=") != name }
        webCookies = (kept + pair).joinToString("; ")
    }

    var webCookies: String?
        get() = prefs.getString(KEY_COOKIES, null)
        private set(value) { prefs.edit().putString(KEY_COOKIES, value).apply() }

    fun clear() = synchronized(lock) {
        prefs.edit().clear().apply()
        _sessionExpired.value = false
        _isLoggedIn.value = false
    }

    fun acknowledgeSessionExpiry() = synchronized(lock) {
        prefs.edit().remove(KEY_EXPIRED).apply()
        _sessionExpired.value = false
    }

    internal fun expireIfCurrent(rejectedToken: String) = synchronized(lock) {
        if (accessToken != rejectedToken) return@synchronized
        prefs.edit().clear().putBoolean(KEY_EXPIRED, true).apply()
        _isLoggedIn.value = false
        _sessionExpired.value = true
    }

    internal fun saveRefreshedSession(
        rejectedToken: String,
        token: TokenResponse,
        cookies: List<String> = emptyList(),
    ): String? = synchronized(lock) {
        if (accessToken != rejectedToken) return@synchronized accessToken
        cookies.forEach(::replaceCookie)
        save(token)
        token.accessToken
    }

    private fun syncAuthCookies(access: String?, refresh: String?) {
        if (webCookies.isNullOrBlank()) return
        if (!access.isNullOrBlank()) replaceCookie("oauth_token=$access")
        if (!refresh.isNullOrBlank()) replaceCookie("oauth_refresh_token=$refresh")
    }

    private fun cookieValue(cookies: String?, name: String): String? =
        cookies?.split(';')
            ?.map { it.trim() }
            ?.firstOrNull { it.startsWith("$name=") }
            ?.substringAfter('=')
            ?.takeIf { it.isNotBlank() }

    companion object {
        private const val KEY_EXPIRED = "session_expired"
        private const val KEY_ACCESS = "access_token"
        private const val KEY_REFRESH = "refresh_token"
        private const val KEY_COOKIES = "web_cookies"
    }
}
