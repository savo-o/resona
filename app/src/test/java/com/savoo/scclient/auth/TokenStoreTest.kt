package com.savoo.scclient.auth

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.savoo.scclient.data.model.TokenResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class TokenStoreTest {
    private lateinit var tokens: TokenStore

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("test_token_store", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        tokens = TokenStore(prefs)
    }

    @Test fun refreshPersistsRotatedTokensAndSyncedCookies() {
        tokens.save(TokenResponse("old", "old-refresh", 3600, null))
        tokens.saveCookies("oauth_token=old; oauth_refresh_token=old-refresh; session=keep")
        val saved = tokens.saveRefreshedSession(
            "old",
            TokenResponse("new", "new-refresh", 3600, null),
            listOf("oauth_token=new", "oauth_refresh_token=new-refresh"),
        )

        assertEquals("new", saved)
        assertEquals("new", tokens.accessToken)
        assertEquals("new-refresh", tokens.refreshToken)
        assertEquals("new", tokens.cookie("oauth_token"))
        assertEquals("new-refresh", tokens.cookie("oauth_refresh_token"))
        assertEquals("keep", tokens.cookie("session"))
        assertTrue(tokens.isLoggedIn.value)
    }

    @Test fun staleRefreshDoesNotOverwriteNewerSession() {
        tokens.save(TokenResponse("newer", "newer-refresh", 3600, null))
        tokens.saveCookies("oauth_token=newer; oauth_refresh_token=newer-refresh")
        val saved = tokens.saveRefreshedSession(
            "older",
            TokenResponse("stale", "stale-refresh", 3600, null),
            listOf("oauth_token=stale", "oauth_refresh_token=stale-refresh"),
        )

        assertEquals("newer", saved)
        assertEquals("newer", tokens.accessToken)
        assertEquals("newer-refresh", tokens.refreshToken)
        assertEquals("newer", tokens.cookie("oauth_token"))
        assertEquals("newer-refresh", tokens.cookie("oauth_refresh_token"))
    }

    @Test fun webSessionReplacesCookiesFirstAndRestoresRefreshToken() {
        tokens.saveWebToken("old")
        tokens.expireIfCurrent("old")
        assertTrue(tokens.sessionExpired.value)
        tokens.saveWebSession(
            "new",
            "oauth_token=new; oauth_refresh_token=new-refresh; session=keep",
        )

        assertEquals("new", tokens.accessToken)
        assertEquals("new-refresh", tokens.refreshToken)
        assertEquals("new", tokens.cookie("oauth_token"))
        assertEquals("new-refresh", tokens.cookie("oauth_refresh_token"))
        assertEquals("keep", tokens.cookie("session"))
        assertFalse(tokens.sessionExpired.value)
        assertTrue(tokens.isLoggedIn.value)
    }

    private fun TokenStore.cookie(name: String): String? =
        webCookies?.split(';')
            ?.map { it.trim() }
            ?.firstOrNull { it.startsWith("$name=") }
            ?.substringAfter('=')
}
