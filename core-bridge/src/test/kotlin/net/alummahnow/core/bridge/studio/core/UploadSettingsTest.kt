package net.alummahnow.core.bridge.studio.core

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.time.Instant
import kotlinx.coroutines.test.runTest
import net.alummahnow.core.AunException
import net.alummahnow.core.UploadState
import net.alummahnow.core.bridge.studio.CollaboratorChoice
import net.alummahnow.core.bridge.studio.UploadDraft
import net.alummahnow.core.bridge.studio.UploadNotice
import net.alummahnow.core.bridge.studio.UploadPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What is sent for a finished upload, when the server refuses some of it, is busy, or answered before and nobody heard it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class UploadSettingsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val source = File(context.cacheDir, "talk.mp4")
    private val engine = FakeEngine().apply {
        next = UploadState.DONE to null
        video = "v-1"
    }
    private val clockStart = Instant.parse("2026-12-29T12:00:00Z").toEpochMilli()
    private var clock = clockStart

    /** The settings sent, in order: `schedule 2026-...`, `invite`, `language`, `playlists`. */
    private val sent = mutableListOf<String>()

    /** What the server throws for the next calls of a kind; it takes the others. */
    private val refusals = mutableMapOf<String, MutableList<AunException>>()

    @Before fun setUp() {
        source.writeText("video")
        context.setOnline(true)
    }

    private fun repository() = CoreStudioRepository(client = { error("no client") }, executePath = { call ->
        val path = call.pathTemplate
        val kind = when {
            path.endsWith("/schedule") -> "schedule"
            path.contains("collaborators") -> if (call.method == "GET") "look" else "invite"
            path.contains("upload-adds") -> "playlists"
            else -> "language"
        }
        val at = Regex("scheduledPublishDate\":\"([^\"]+)").find(call.bodyJson.orEmpty())?.groupValues?.get(1)
        if (kind != "look") sent += listOfNotNull(kind, at).joinToString(" ")
        refusals[kind]?.removeFirstOrNull()?.let { throw it }
        when (kind) {
            "look", "invite" -> """{"success":true,"data":{"revision":"r1","limit":10,"collaborators":[],"refused":[]}}"""
            else -> """{"success":true,"result":{"id":"v-1","title":"Talk"}}"""
        }
    })

    private fun queue() = CoreUploadQueue(
        context = context,
        activeUserId = { "a" },
        clientFor = { error("no client") },
        repositoryFor = { repository() },
        onWorkNeeded = { },
        newEngine = { _, _ -> engine.also { it.open() } },
        freeBytes = { Long.MAX_VALUE / 2 },
        collaborationsFor = { CoreCollaborationsRepository(repository()) },
        now = { clock }
    )

    private suspend fun CoreUploadQueue.upload(at: String?, more: UploadDraft.() -> UploadDraft = { this }) {
        val draft = UploadDraft(source.path, "talk.mp4", 5, "video/mp4", "Talk", channelId = "c1", scheduleAtIso = at, timezone = "UTC")
        enqueue(listOf(draft.more()))
        run()
    }

    /** One stretch of work; the clock goes on with every round. */
    private suspend fun CoreUploadQueue.run() = process { clock += CoreUploadQueue.SETTLE_WAIT_MAX_MS }

    private fun refused(status: Int, code: String): AunException = when (status) {
        400 -> AunException.InvalidInput(code, "refused")
        409 -> AunException.Conflict(code, "refused")
        else -> AunException.Http(status.toUShort(), code, "refused")
    }

    private fun refuse(kind: String, vararg with: AunException) {
        refusals[kind] = with.toMutableList()
    }

    private fun everything(d: UploadDraft) =
        d.copy(language = "ar", playlistIds = listOf("p1"), collaborators = listOf(CollaboratorChoice("c2")))

    @Test
    fun `a publish time that passed ends the upload, invites once and asks for another time`() = runTest {
        // Passed, and nearer than the five minutes the server wants
        for (at in listOf("2026-12-29T11:00:00Z", "2026-12-29T12:04:00Z")) {
            clock = clockStart
            sent.clear()
            refuse("schedule", refused(400, "SCH001"))
            val queue = queue()
            queue.upload(at) { everything(this) }
            assertEquals(listOf("language", "playlists", "invite", "schedule $at"), sent)
            val row = queue.items.value.last()
            assertEquals(UploadPhase.DONE to UploadNotice.PUBLISH_TIME_PASSED, row.phase to row.notice)
            assertFalse("nothing is left to do", queue.hasWork())
            queue.run()
            assertEquals("nothing is sent twice", 4, sent.size)
            queue.remove(row.id)
        }
    }

    @Test
    fun `the time chosen instead is sent alone, also after a restart`() = runTest {
        refuse("schedule", refused(400, "SCH001"))
        queue().upload("2026-12-29T11:00:00Z") { everything(this) }
        sent.clear()
        val queue = queue()
        val row = queue.refresh().single()
        assertEquals("saved", UploadNotice.PUBLISH_TIME_PASSED, row.notice)
        queue.choosePublishTime(row.id, "2026-12-31T09:00:00Z", "Africa/Cairo")
        assertNull(queue.items.value.single().notice)
        assertTrue(queue.hasWork())
        queue.run()
        assertEquals(listOf("schedule 2026-12-31T09:00:00Z"), sent)
        assertNull(queue.items.value.single().notice)
        assertFalse(queue.hasWork())
    }

    @Test
    fun `a date too far ahead is refused with the same code but did not pass`() = runTest {
        refuse("schedule", refused(400, "SCH001"))
        val queue = queue()
        queue.upload("2028-01-29T12:00:00Z")
        assertEquals(UploadNotice.SETTINGS_NOT_SAVED, queue.items.value.single().notice)
        assertFalse(queue.hasWork())
    }

    @Test
    fun `a schedule whose answer was lost is there already`() = runTest {
        for (code in listOf("SCH004", "SCH005", "premiere_scheduled")) {
            sent.clear()
            refuse("schedule", AunException.Network("reset"), refused(409, code))
            val queue = queue()
            queue.upload("2026-12-31T09:00:00Z")
            assertEquals(code, 2, sent.size)
            assertNull(code, queue.items.value.last().notice)
            assertFalse(code, queue.hasWork())
            queue.remove(queue.items.value.last().id)
        }
    }

    @Test
    fun `a busy video is waited for and the other settings are not repeated`() = runTest {
        refuse("playlists", *Array(6) { refused(409, "job_in_progress") })
        val queue = queue()
        queue.upload("2026-12-31T09:00:00Z") { everything(this) }
        assertEquals(7, sent.count { it == "playlists" })
        assertEquals(listOf("language", "playlists", "invite", "schedule 2026-12-31T09:00:00Z"), sent.distinct())
        assertEquals(10, sent.size)
        assertNull(queue.items.value.single().notice)
    }

    @Test
    fun `a server that stays busy is not asked for ever`() = runTest {
        refuse("schedule", *Array(100) { refused(503, "service_unavailable") })
        val queue = queue()
        queue.upload("2026-12-31T09:00:00Z")
        assertEquals(MAX_SETTLE_TRIES, sent.size)
        assertEquals(UploadNotice.SETTINGS_NOT_SAVED, queue.items.value.single().notice)
        assertFalse(queue.hasWork())
    }

    @Test
    fun `one refused setting ends with a reason and the others are saved`() = runTest {
        refuse("language", refused(409, "title_changed"))
        val queue = queue()
        queue.upload("2026-12-31T09:00:00Z") { everything(this) }
        assertEquals(listOf("language", "playlists", "invite", "schedule 2026-12-31T09:00:00Z"), sent)
        assertEquals(UploadNotice.SETTINGS_NOT_SAVED, queue.items.value.single().notice)
        assertFalse(queue.hasWork())
    }
}
