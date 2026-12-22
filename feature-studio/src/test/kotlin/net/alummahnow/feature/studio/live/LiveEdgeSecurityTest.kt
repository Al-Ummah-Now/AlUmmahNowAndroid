package net.alummahnow.feature.studio.live

import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.test.runTest
import net.alummahnow.core.bridge.studio.LiveStreamKey
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Security checks: stream key never reaches logs, errors, redirects, or truncated reports. */
class LiveEdgeSecurityTest {
    private val key = LiveStreamKey(FakeEdge.KEY)

    @Test
    fun `failure report keeps request and response with key removed even across truncation boundary`() {
        val url = FakeEdge.ingest().fileUrl("720/index.m3u8")!!
        val answer = "x".repeat(492) + FakeEdge.KEY + " " + url
        val failure = LiveRequestFailure.create(url, 500, answer, key)
        assertEquals(
            "PUT https://live.example.test/ingest/${FakeEdge.SESSION}/${LiveStreamKey.PLACEHOLDER}/720/index.m3u8",
            failure.request
        )
        assertEquals(500, failure.status)
        assertFalse(failure.toString().contains("S3cret"))
        assertFalse(failure.toString().contains("1.S"))
        assertTrue(failure.response.length <= 500)
    }

    @Test
    fun `edge client sends put with content type and does not follow redirects`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(201))
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "https://elsewhere.example.test/"))
            val client = LiveEdgeClient()

            val okUrl = server.url("/ingest/${FakeEdge.SESSION}/${FakeEdge.KEY}/master.m3u8").toString()
            val ok = client.put("#EXTM3U\n".toByteArray(), okUrl, "application/vnd.apple.mpegurl")
            assertEquals(201, ok.status)
            val recorded = server.takeRequest()
            assertEquals("PUT", recorded.method)
            assertEquals("application/vnd.apple.mpegurl", recorded.getHeader("Content-Type"))

            val redirectUrl = server.url("/ingest/${FakeEdge.SESSION}/${FakeEdge.KEY}/720/seg_1.m4s").toString()
            val redirect = client.put(byteArrayOf(1, 2, 3), redirectUrl, "video/mp4")
            assertEquals(302, redirect.status)
            assertEquals(2, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `connection failure strips url and stream key from thrown LiveNoAnswer`() = runTest {
        val server = MockWebServer()
        server.start()
        val deadUrl = server.url("/ingest/${FakeEdge.SESSION}/${FakeEdge.KEY}/720/seg_1.m4s").toString()
        server.shutdown()

        val client = LiveEdgeClient()
        val error = runCatching { client.put(byteArrayOf(1), deadUrl, "video/mp4") }.exceptionOrNull()
        assertNotNull(error)
        assertTrue(error is LiveNoAnswer)
        assertFalse(error.toString().contains(FakeEdge.KEY))
        assertFalse((error?.message ?: "").contains(FakeEdge.KEY))
        assertEquals(null, error?.cause)
    }

    @Test
    fun `every report from a failing sender hides the stream key`() = runTest {
        val edge = FakeEdge()
        edge.script(
            FakeEdge.Reply.None,
            FakeEdge.Reply.Status(500, "error at /ingest/${FakeEdge.KEY}/master.m3u8"),
            FakeEdge.Reply.Status(403),
            FakeEdge.Reply.Status(403)
        )
        val reports = CopyOnWriteArrayList<LiveRequestFailure>()
        val sender = LiveSender.create(
            ingest = FakeEdge.ingest(),
            format = LiveFormat(isUpright = false),
            deps = LiveSender.Dependencies(
                edge = edge,
                refresh = { FakeEdge.ingest() },
                numbers = MemoryLiveNumbers(),
                pauseSeconds = {},
                report = { reports += it }
            )
        )!!
        sender.addInitialization(byteArrayOf(1), run = 0)
        sender.addSegment(byteArrayOf(1), run = 0, durationSeconds = 2.0, epochMs = 1_797_811_200_000L, bitrate = 1)
        val outcome = sender.run()
        assertEquals(LiveSender.Outcome.Failed(LiveFailure.KeyRefused), outcome)
        assertEquals(4, reports.size)
        assertFalse("$reports $outcome".contains(FakeEdge.KEY))
    }
}
