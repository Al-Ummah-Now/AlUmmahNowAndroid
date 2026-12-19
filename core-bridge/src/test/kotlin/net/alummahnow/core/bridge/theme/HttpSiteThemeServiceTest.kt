package net.alummahnow.core.bridge.theme

import kotlinx.coroutines.test.runTest
import net.alummahnow.core.bridge.CoreError
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** admin-api `GET /public/site-theme`, read the way the web apps read it. */
class HttpSiteThemeServiceTest {
    private val server = MockWebServer()
    private lateinit var service: HttpSiteThemeService

    @Before fun setUp() {
        server.start()
        service = HttpSiteThemeService(server.url("/").toString())
    }

    @After fun tearDown() = server.shutdown()

    private fun answer(code: Int, body: String) =
        server.enqueue(MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body))

    @Test fun `reads the built-in theme from the public endpoint`() = runTest {
        answer(200, """{"theme":"nahas"}""")
        assertEquals("nahas", service.siteTheme())
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/public/site-theme", request.path)
        assertEquals(null, request.getHeader("Authorization"))
    }

    @Test fun `a theme package answers its own id`() = runTest {
        answer(200, """{"theme":"ramadan","package":{"id":"ramadan","version":"1.0.0","css":"https://x/theme.css"}}""")
        assertEquals("ramadan", service.siteTheme())
    }

    @Test fun `a base URL with a path keeps it`() = runTest {
        service = HttpSiteThemeService(server.url("/admin/").toString())
        answer(200, """{"theme":"zujaj"}""")
        service.siteTheme()
        assertEquals("/admin/public/site-theme", server.takeRequest().path)
    }

    @Test fun `a 503 is an error, not the default`() = runTest {
        answer(503, """{"success":false}""")
        val error = runCatching { service.siteTheme() }.exceptionOrNull()
        assertTrue(error is CoreError.Http && error.code == 503)
    }

    @Test fun `an answer without a theme is an error`() = runTest {
        answer(200, """{"theme":7}""")
        assertTrue(runCatching { service.siteTheme() }.exceptionOrNull() is CoreError.Decode)
        answer(200, "not json")
        assertTrue(runCatching { service.siteTheme() }.exceptionOrNull() is CoreError.Decode)
    }

    @Test fun `no network is a network error`() = runTest {
        server.shutdown()
        assertTrue(runCatching { service.siteTheme() }.exceptionOrNull() is CoreError.Network)
    }
}
