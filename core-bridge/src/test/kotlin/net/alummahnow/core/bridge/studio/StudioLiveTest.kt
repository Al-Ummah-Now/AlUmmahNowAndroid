package net.alummahnow.core.bridge.studio

import kotlinx.coroutines.test.runTest
import net.alummahnow.core.AunException
import net.alummahnow.core.PathCall
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.core.CoreStudioRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The live routes the Go live page uses, and what their refusals become. */
class StudioLiveTest {
    private val calls = mutableListOf<PathCall>()

    private fun repo(answer: (PathCall) -> String) = CoreStudioRepository(
        client = { error("unused") },
        executePath = { call ->
            calls += call
            answer(call)
        }
    )

    private suspend fun failureOf(error: Throwable): Throwable? =
        runCatching { repo { throw error }.startLiveStream("s1", "c1") }.exceptionOrNull()

    @Test fun `create sends what the creator chose, for the channel`() = runTest {
        val stream = repo { """{"success":true,"result":{"stream":{"id":"s1","title":"Evening adhkar","status":"scheduled"}}}""" }
            .createLiveStream("c1", LiveStreamDraft(" Evening adhkar ", isPrivate = true, allowChat = false))
        assertEquals("s1", stream.id)
        assertEquals(LiveStreamStatus.SCHEDULED, stream.status)
        val call = calls.single()
        assertEquals("POST", call.method)
        assertEquals("/api/live-streams", call.pathTemplate)
        assertEquals("c1", call.headers["channelId"])
        assertEquals("""{"title":"Evening adhkar","isPrivate":true,"allowChat":false}""", call.bodyJson)
        assertTrue(call.idempotencyKey != null)
    }

    @Test fun `a description is sent when there is one, and read back`() = runTest {
        val answer = """{"success":true,"result":{"stream":{"id":"s1","title":"T","description":"After Maghrib"}}}"""
        val stream = repo { answer }.createLiveStream("c1", LiveStreamDraft("T", description = " After Maghrib\n"))
        assertTrue(calls.single().bodyJson.orEmpty().startsWith("""{"title":"T","description":"After Maghrib","""))
        val draft = LiveStreamDraft(stream)
        assertEquals("After Maghrib", draft.description)
        repo { """{"success":true}""" }.updateLiveStream("s1", "c1", draft.copy(description = ""))
        assertTrue("emptied", calls.last().bodyJson.orEmpty().contains(""""description":"","""))
    }

    @Test fun `the list reads times, views and the recording`() = runTest {
        val streams = repo {
            """{"success":true,"result":{"data":[
              {"id":"a","title":"Friday khutbah","status":"scheduled","scheduledStartTime":"2026-12-25T18:00:00Z","vodUrl":null},
              {"id":"b","title":"Evening adhkar","status":"ended","actualEndTime":"2026-12-18T20:00:00Z","views":1240,
               "peakViewers":164,"vodUrl":"https://v.example.test/x.m3u8"}],"cursor":""}}"""
        }.liveStreams("c1")
        assertEquals(mapOf("channelId" to "c1", "kind" to "live", "limit" to "30"), calls.single().query)
        assertEquals(listOf("a", "b"), streams.map { it.id })
        assertEquals("2026-12-25T18:00:00Z", streams[0].scheduledStartAt)
        assertFalse(streams[0].hasRecording)
        assertEquals(1240L, streams[1].views)
        assertEquals(164L, streams[1].peakViewers)
        assertTrue(streams[1].hasRecording)
    }

    @Test fun `an encoder's settings are asked for without the app's protocol`() = runTest {
        val ingest = repo {
            """{"success":true,"result":{"ingest":{"protocol":"rtmp","url":"rtmps://live.example.test/app","streamKey":"k-1"}}}"""
        }.encoderIngest("s1", "c1")
        assertTrue(calls.single().query.isEmpty())
        assertEquals("rtmps://live.example.test/app", ingest?.url)
        assertEquals("k-1", ingest?.streamKey?.reveal())
        assertFalse(ingest.toString().contains("k-1"))
    }

    @Test fun `state tells viewers, chat and recording`() = runTest {
        val state = repo {
            """{"success":true,"result":{"status":"live","receiving":true,"viewers":128,"pollAfterMs":10000,"vodUrl":null,
              "chat":{"enabled":true,"canPost":true}}}"""
        }.liveState("s1", "c1")
        assertEquals(StudioLiveState(LiveStreamStatus.LIVE, true, 128, false, true, true, 10_000), state)
        assertNull(repo { """{"success":true,"result":{"status":"scheduled","viewers":null}}""" }.liveState("s1", "c1").viewers)
    }

    @Test fun `chat asks after the last message and says when to start over`() = runTest {
        val page = repo {
            """{"success":true,"result":{"resync":true,"messages":[
                {"id":"m1","authorName":"Omar","authorNameLocalized":{"ar":"عمر"},"text":"Salam"}]}}"""
        }.liveChat("s1", "c1", afterId = "m0")
        assertEquals("m0", calls.single().query["afterId"])
        assertTrue(page.restart)
        assertEquals("عمر", page.lines.single().localizedAuthor("ar"))
        assertEquals("Omar", page.lines.single().localizedAuthor("en"))
    }

    @Test fun `each refusal keeps its reason`() = runTest {
        fun reason(e: Throwable?) = (e as? StudioError.LiveRefused)?.reason
        assertEquals(LiveRefusal.TERMS, reason(failureOf(AunException.Forbidden("terms_required", "Please review"))))
        assertEquals(LiveRefusal.ALREADY_LIVE, reason(failureOf(AunException.Forbidden("", "live_concurrent_limit"))))
        assertEquals(LiveRefusal.NOT_NOW, reason(failureOf(AunException.Http(402u, "live_hours_used", ""))))
        assertEquals(LiveRefusal.BUSY, reason(failureOf(AunException.Http(503u, "live_capacity", ""))))
        assertEquals(LiveRefusal.CHANNEL_MOVING, reason(failureOf(AunException.Conflict("transfer_in_progress", ""))))
        assertTrue(failureOf(AunException.NotFound("feature_off", "")) is StudioError.FeatureOff)
        assertTrue(failureOf(AunException.Forbidden("forbidden", "no")) is StudioError.Forbidden)
        assertEquals(500, (failureOf(AunException.Http(500u, "", "")) as CoreError.Http).code)
    }
}
