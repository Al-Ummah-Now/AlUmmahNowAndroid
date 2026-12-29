package net.alummahnow.core.bridge.studio

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import net.alummahnow.core.AunException
import net.alummahnow.core.PathCall
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.core.CoreStudioRepository
import net.alummahnow.core.bridge.studio.core.StudioMappers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The edit page's publish time and playlists: what is asked and how the answers are read. */
class VideoPublishingTest {
    private val calls = mutableListOf<PathCall>()

    private fun repo(answer: String = """{"success":true,"result":{}}""", error: Exception? = null) = CoreStudioRepository(
        client = { error("unused") },
        executePath = { call ->
            calls += call
            error?.let { throw it }
            answer
        }
    )

    private fun said() = calls.last().let { "${it.method} ${it.pathTemplate} ${it.pathParams.values.joinToString(",")} ${it.bodyJson}" }

    @Test fun `a time is set, moved, read and canceled`() = runTest {
        repo().schedule("v1", "c1", "2026-12-25T18:00:00Z", "Africa/Cairo", notifyOnPublish = false)
        val body = """{"scheduledPublishDate":"2026-12-25T18:00:00Z","timezone":"Africa/Cairo","notifyOnPublish":false}"""
        assertEquals("POST /api/videos/{id}/schedule v1 $body", said())
        assertNotNull(calls.last().idempotencyKey)
        repo().schedule("v1", "c1", "2026-12-25T18:00:00Z", "Africa/Cairo", notifyOnPublish = false, isChange = true)
        assertEquals("PATCH /api/videos/{id}/schedule v1 $body", said())
        repo().cancelSchedule("v1", "c1")
        assertEquals("DELETE /api/videos/{id}/schedule v1 null", said())
        assertTrue(calls.all { it.headers["channelId"] == "c1" })
    }

    @Test fun `only a time still to come is one`() = runTest {
        suspend fun read(result: String) = repo("""{"success":true,"result":$result}""").videoSchedule("v1", "c1")
        assertNull(read("""{"isScheduled":false,"canEdit":false}"""))
        assertNull(read("""{"isScheduled":false,"scheduledPublishDate":"2026-12-25T18:00:00Z","status":"cancelled"}"""))
        assertEquals(
            VideoSchedule("2026-12-25T18:00:00Z"),
            read("""{"isScheduled":true,"scheduledPublishDate":"2026-12-25T18:00:00Z","status":"scheduled","timezone":"UTC"}""")
        )
        assertEquals(
            VideoSchedule("2026-12-25T18:00:00Z", isPublishing = true),
            read("""{"isScheduled":true,"scheduledPublishDate":"2026-12-25T18:00:00Z","status":"publishing"}""")
        )
    }

    @Test fun `a video carries its time and its premiere`() {
        fun video(fields: String) = StudioMappers.video(Json.parseToJsonElement("""{"id":"v1",$fields}""").jsonObject)!!
        val set = video(""""scheduledPublishDate":"2026-12-25T18:00:00Z","scheduledPublishStatus":"scheduled"""")
        assertEquals(VideoSchedule("2026-12-25T18:00:00Z"), set.schedule)
        assertFalse(set.isHeldForPremiere)
        assertNull(video(""""scheduledPublishDate":"2026-12-25T18:00:00Z","scheduledPublishStatus":"failed"""").schedule)
        assertTrue(video(""""premiereHold":{"streamId":"s1"}""").isHeldForPremiere)
    }

    @Test fun `a video goes into a playlist and out of it`() = runTest {
        repo().addToPlaylist("p1", "c1", "v1")
        assertEquals("""POST /api/playlists/{id}/videos/bulk p1 {"videoIds":["v1"]}""", said())
        repo().removeFromPlaylist("p1", "c1", "v1")
        assertEquals("DELETE /api/playlists/{id}/videos/{videoId} p1,v1 null", said())
        val failed = runCatching { repo("""{"success":true,"result":{"status":"failed","added":0}}""").addToPlaylist("p1", "c1", "v1") }
        assertTrue(failed.exceptionOrNull() is CoreError.Unavailable)
    }

    @Test fun `a new playlist is private and has the video`() = runTest {
        val playlist = """{"id":"p9","title":"Talks","isPublic":false,"videos":[]}"""
        fun answer(add: String) = """{"success":true,"result":{"playlist":$playlist,"add":$add}}"""
        val created = repo(answer("""{"status":"done","added":1}""")).createPlaylist("c1", "Talks", "v1")
        assertEquals("""POST /api/playlists  {"title":"Talks","isPublic":false,"videos":["v1"]}""", said())
        assertNotNull(calls.last().idempotencyKey)
        assertEquals(StudioPlaylist("p9", "Talks", false, videoIds = listOf("v1")), created)
        assertTrue(repo(answer("""{"status":"failed"}""")).createPlaylist("c1", "Talks", "v1").videoIds.isEmpty())
    }

    @Test fun `a refusal for the Terms is known by its code`() = runTest {
        suspend fun refused(code: String) = runCatching {
            repo(error = AunException.Forbidden(code, "Please review")).publishNow("v1", "c1")
        }.exceptionOrNull()!!.needsTerms
        assertTrue(refused("terms_required"))
        assertFalse(refused("forbidden"))
    }
}
