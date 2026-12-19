package net.alummahnow.core.bridge.auth

import net.alummahnow.core.bridge.studio.core.OAuthClientSettings
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Test

class NativeLogoutTest {
    @Test
    fun signOutUsesTheNativeClientAndItsAppReturn() {
        for (scheme in listOf("alummahnow-studio", "alummahnow-admin", "alummahnow")) {
            val settings = OAuthClientSettings(
                issuer = "https://auth.example.org/",
                clientId = "client-$scheme",
                redirectUri = "$scheme://auth/callback"
            )

            val url = settings.logoutUrl.toHttpUrl()

            assertEquals("auth.example.org", url.host)
            assertEquals("/logout", url.encodedPath)
            assertEquals(settings.clientId, url.queryParameter("client_id"))
            assertEquals("$scheme://auth/logout", url.queryParameter("post_logout_redirect_uri"))
        }
    }
}
