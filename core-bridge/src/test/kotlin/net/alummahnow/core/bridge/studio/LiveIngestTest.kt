package net.alummahnow.core.bridge.studio

import kotlinx.coroutines.test.runTest
import net.alummahnow.core.PathCall
import net.alummahnow.core.bridge.studio.core.CoreStudioRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveIngestTest {
    private val secretKey = "1.S3cretKey_abc-DEF"
    private val sessionId = "00000000-0000-4000-8000-00000000000a"

    private fun ingestJson(protocol: String): String =
        """{"success":true,"result":{"ingest":{"protocol":"$protocol",""" +
            """"url":"https://live.example.test/ingest/$sessionId","streamKey":"$secretKey",""" +
            """"ffmpegExample":"ffmpeg https://live.example.test/ingest/$sessionId/$secretKey/"},"state":{}}}"""

    @Test
    fun `stream key hides itself in every string form and removes raw and encoded copies`() {
        val key = LiveStreamKey(secretKey)
        val ingest = LiveIngest(LiveIngest.HTTPS_HLS, "https://live.example.test/ingest/$sessionId", key)
        assertEquals(LiveStreamKey.PLACEHOLDER, key.toString())
        assertEquals(secretKey, key.reveal())
        assertFalse(ingest.toString().contains(secretKey))

        val odd = LiveStreamKey("a b/c")
        assertEquals("x [stream key] y [stream key] z [stream key]", odd.removed("x a b/c y a%20b%2Fc z a+b%2Fc"))
    }

    @Test
    fun `liveIngest asks for https-hls protocol with channelId and builds folder url`() = runTest {
        val calls = mutableListOf<PathCall>()
        val repo = CoreStudioRepository(
            client = { error("unused") },
            executePath = { call ->
                calls += call
                ingestJson("https-hls")
            }
        )
        val ingest = repo.liveIngest("s1", "c1")
        assertNotNull(ingest)
        assertEquals(1, calls.size)
        assertEquals("GET", calls[0].method)
        assertEquals("/api/live-streams/{id}/ingest", calls[0].pathTemplate)
        assertEquals(mapOf("id" to "s1"), calls[0].pathParams)
        assertEquals(mapOf("protocol" to "https-hls"), calls[0].query)
        assertEquals("c1", calls[0].headers["channelId"])
        assertTrue(calls[0].authRequired)
        assertEquals("https://live.example.test/ingest/$sessionId/$secretKey/", ingest?.folderUrl)
        assertEquals("https://live.example.test/ingest/$sessionId/$secretKey/720/index.m3u8", ingest?.fileUrl("720/index.m3u8"))
        assertEquals(sessionId, ingest?.sessionId)
        assertFalse(ingest.toString().contains(secretKey))
    }

    @Test
    fun `another protocol has no folder url`() = runTest {
        val repo = CoreStudioRepository(
            client = { error("unused") },
            executePath = { ingestJson("rtmp") }
        )
        val ingest = repo.liveIngest("s1")
        assertEquals("rtmp", ingest?.transport)
        assertNull(ingest?.folderUrl)
        assertNull(ingest?.fileUrl("master.m3u8"))
    }

    @Test
    fun `finished stream returns null ingest`() = runTest {
        val repo = CoreStudioRepository(
            client = { error("unused") },
            executePath = { """{"success":true,"result":{"ingest":null,"state":{}}}""" }
        )
        assertNull(repo.liveIngest("s1"))
    }

    @Test
    fun `only https or loopback http with safe key is accepted`() {
        val valid = LiveIngest("https-hls", "https://live.example.test/ingest/$sessionId", LiveStreamKey(secretKey))
        assertNotNull(valid.folderUrl)
        assertNull(valid.copy(transport = "rtmp").folderUrl)
        assertNull(valid.copy(streamKey = LiveStreamKey("")).folderUrl)
        assertNull(valid.copy(streamKey = LiveStreamKey("a/../b")).folderUrl)
        assertNull(valid.copy(streamKey = LiveStreamKey("..")).folderUrl)
        assertNull(valid.copy(url = "http://live.example.test/ingest/$sessionId").folderUrl)
        assertNull(valid.copy(url = "https://user:pass@live.example.test/ingest/$sessionId").folderUrl)
        assertNull(valid.copy(url = "https://live.example.test/ingest/$sessionId?foo=1").folderUrl)
        assertNotNull(valid.copy(url = "http://localhost:8787/ingest/$sessionId").folderUrl)
        assertNotNull(valid.copy(url = "http://127.0.0.1:8787/ingest/$sessionId").folderUrl)
    }

    @Test
    fun `endLiveStream posts to end endpoint`() = runTest {
        val calls = mutableListOf<PathCall>()
        val repo = CoreStudioRepository(
            client = { error("unused") },
            executePath = { call ->
                calls += call
                """{"success":true}"""
            }
        )
        repo.endLiveStream("s1", "c1")
        assertEquals(1, calls.size)
        assertEquals("POST", calls[0].method)
        assertEquals("/api/live-streams/{id}/end", calls[0].pathTemplate)
        assertEquals(mapOf("id" to "s1"), calls[0].pathParams)
        assertEquals("c1", calls[0].headers["channelId"])
        assertTrue(calls[0].authRequired)
    }
}
