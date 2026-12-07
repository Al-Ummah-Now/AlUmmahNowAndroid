package net.alummahnow.core.bridge.downloads

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.catalog.AudioStream
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.studio.UserFeatures
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ListenAndDownloadsHttpTest {
    private val server = MockWebServer()
    private lateinit var catalog: TemporaryCatalogRepository
    private lateinit var downloads: HttpDownloadsApi

    @Before fun setUp() {
        AunLog.enabled = false
        server.start()
        catalog = TemporaryCatalogRepository(server.url("/").toString())
        downloads = HttpDownloadsApi(server.url("/").toString())
    }

    @After fun tearDown() = server.close()

    @Test fun `audio stream is refused without a token and never calls the server`() = runTest {
        assertEquals(AudioStream.Refused(401, "unauthorized"), catalog.audioStream("v1", null))
        assertEquals(0, server.requestCount)
    }

    @Test fun `audio stream sends the token and reads the spec url`() = runTest {
        server.enqueue(
            MockResponse(
                body = """{"videoId":"v1","format":"hls","url":"https://media.example/pub/v1/r/a/orig/index.m3u8",""" +
                    """"contentType":"application/vnd.apple.mpegurl","trackId":"orig","tracks":[]}"""
            )
        )
        val stream = catalog.audioStream("v1", "tok")
        val req = server.takeRequest()
        assertEquals("/api/v1/videos/v1/audio", req.url.encodedPath)
        assertEquals("Bearer tok", req.headers["Authorization"])
        assertEquals(AudioStream.Available("https://media.example/pub/v1/r/a/orig/index.m3u8", "orig"), stream)
    }

    @Test fun `audio refusals carry the server code`() = runTest {
        server.enqueue(MockResponse(code = 403, body = """{"success":false,"code":"kids_mode_restricted"}"""))
        server.enqueue(MockResponse(code = 404, body = """{"success":false,"code":"feature_off"}"""))
        server.enqueue(MockResponse(body = """{"audioUrl":"https://legacy.example/a.m4a"}"""))
        assertEquals(AudioStream.Refused(403, "kids_mode_restricted"), catalog.audioStream("v1", "tok"))
        assertEquals(AudioStream.Refused(404, "feature_off"), catalog.audioStream("v1", "tok"))
        // No `url`: not playable, and never a guess from another field.
        assertTrue(catalog.audioStream("v1", "tok") is AudioStream.Refused)
    }

    @Test fun `features tell a failure from an answer`() = runTest {
        server.enqueue(
            MockResponse(body = """{"success":true,"version":3,"features":{"listenMode":true,"offlineDownloads":false}}""")
        )
        server.enqueue(MockResponse(code = 503))
        server.enqueue(MockResponse(code = 401))
        val on = catalog.viewerFeatures("tok")!!
        assertTrue(on.listenMode)
        assertFalse(on.offlineDownloads)
        assertEquals("Bearer tok", server.takeRequest().headers["Authorization"])
        assertNull(catalog.viewerFeatures("tok"))
        assertEquals(UserFeatures.NONE, catalog.viewerFeatures("tok"))
    }

    @Test fun `sync posts ids and parses results`() = runTest {
        server.enqueue(
            MockResponse(
                body = """{"results":[{"videoId":"a","available":true},""" +
                    """{"videoId":"b","available":false,"reason":"unavailable"}]}"""
            )
        )
        val results = downloads.sync(listOf("a", "b"), "tok")
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/api/v1/downloads/sync", req.url.encodedPath)
        assertEquals("""{"videoIds":["a","b"]}""", req.body!!.utf8())
        assertEquals(listOf(AvailabilitySyncDecision("a", true), AvailabilitySyncDecision("b", false, "unavailable")), results)
    }

    @Test fun `revocations page from a cursor and 401 is not signed in`() = runTest {
        server.enqueue(MockResponse(body = """{"items":[{"seq":12,"videoId":"x"}],"nextCursor":12,"hasMore":false}"""))
        server.enqueue(MockResponse(code = 401))
        val page = downloads.revocations(5, "tok")
        assertEquals("5", server.takeRequest().url.queryParameter("since"))
        assertEquals(DownloadRevocationsPage(listOf(DownloadRevocation(12, "x")), 12, false), page)
        val error = runCatching { downloads.revocations(12, "tok") }.exceptionOrNull()
        assertTrue(error is DownloadsNotSignedInException)
    }
}
