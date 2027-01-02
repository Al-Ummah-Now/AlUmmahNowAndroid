package net.alummahnow.core.bridge.ads

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** What leaves the device: the whole of it, so a field or header that somebody adds later fails here. */
class HttpAdsApiTest {
    private val server = MockWebServer()
    private lateinit var api: HttpAdsApi

    @Before fun setUp() {
        server.start()
        api = HttpAdsApi(server.url("/").toString())
    }

    @Test fun `its client is made for the first request`() {
        val client = HttpAdsApi::class.java.getDeclaredField("client\$delegate").apply { isAccessible = true }
        assertEquals(false, (client.get(api) as Lazy<*>).isInitialized())
    }

    @After fun tearDown() = server.shutdown()

    private fun RecordedRequest.headerNames() = headers.names().map { it.lowercase() }.toSet()

    @Test fun `asks with the place, the platform and the language, and nothing else`() = runTest {
        server.enqueue(MockResponse().setHeader("Set-Cookie", "a=b").setBody(answer(AD_JSON)))
        server.enqueue(MockResponse().setBody(answer()))
        assertEquals(listOf(AD_ID), api.ads(AdSurface.HOME, AdLanguage.ENGLISH).map { it.id })
        assertEquals(emptyList<AdItem>(), api.ads(AdSurface.WATCH, AdLanguage.ARABIC))
        val first = server.takeRequest()
        assertEquals("GET", first.method)
        assertEquals("/api/v1/ads?surface=home&platform=android&lang=en", first.path)
        assertEquals(PLAIN, first.headerNames())
        assertEquals(true, first.getHeader("User-Agent")?.startsWith("okhttp/"))
        // A cookie from an answer is not sent back
        val second = server.takeRequest()
        assertEquals("/api/v1/ads?surface=watch&platform=android&lang=ar", second.path)
        assertEquals(PLAIN, second.headerNames())
    }

    @Test fun `any failure is no ads`() = runTest {
        listOf(400, 401, 429, 500, 503).forEach {
            server.enqueue(MockResponse().setResponseCode(it).setBody(answer(AD_JSON)))
            assertEquals("$it", emptyList<AdItem>(), api.ads(AdSurface.HOME, AdLanguage.ENGLISH))
        }
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "https://elsewhere.example/"))
        assertEquals(emptyList<AdItem>(), api.ads(AdSurface.HOME, AdLanguage.ENGLISH))
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        assertEquals(emptyList<AdItem>(), api.ads(AdSurface.HOME, AdLanguage.ENGLISH))
    }

    @Test fun `counts with exactly five fields`() = runTest {
        for (event in AdCountEvent.entries) {
            server.enqueue(MockResponse().setResponseCode(204))
            api.count(AD_ID, AdSurface.WATCH, AdLanguage.ARABIC, event)
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/api/v1/ads/count", request.path)
            assertEquals("application/json", request.getHeader("Content-Type"))
            assertEquals(PLAIN + setOf("content-type", "content-length"), request.headerNames())
            val sent = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
            val expected = mapOf(
                "creative" to AD_ID,
                "surface" to "watch",
                "platform" to "android",
                "language" to "ar",
                "event" to event.key
            )
            assertEquals(expected.mapValues { JsonPrimitive(it.value) }, sent.toMap())
        }
        assertEquals(listOf("shown", "opened"), AdCountEvent.entries.map { it.key })
    }

    @Test fun `a count that fails is not sent again`() = runTest {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        api.count(AD_ID, AdSurface.HOME, AdLanguage.ENGLISH, AdCountEvent.SHOWN)
        server.enqueue(MockResponse().setResponseCode(500))
        api.count(AD_ID, AdSurface.HOME, AdLanguage.ENGLISH, AdCountEvent.SHOWN)
        assertEquals(2, server.requestCount)
    }

    private companion object {
        /** What every OkHttp request has. */
        val PLAIN = setOf("host", "connection", "accept-encoding", "user-agent")
    }
}
