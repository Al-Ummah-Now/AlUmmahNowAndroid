package net.alummahnow.feature.studio.edit

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.StudioError
import net.alummahnow.core.bridge.studio.StudioPlaylist
import net.alummahnow.core.bridge.studio.VideoSchedule
import net.alummahnow.design.R as DesignR
import net.alummahnow.feature.studio.FakeRepository
import net.alummahnow.feature.studio.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Publish time and playlists on the edit page: each acts at once, by the website's rules. */
@OptIn(ExperimentalCoroutinesApi::class)
class VideoEditPublishTest {
    private val repo = FakeRepository()
    private val now = Instant.parse("2026-12-20T08:00:00Z")
    private val zone = ZoneId.of("Africa/Cairo")

    /** v1 is public, v2 is private. */
    private fun edit(video: String = "v2", rights: EditRights = EditRights(schedule = true, playlists = true)) =
        VideoEditViewModel(repo, "c1", video, rights = rights, now = { now }, zone = { zone })

    private val VideoEditViewModel.time get() = state.value.publishTime!!
    private val VideoEditViewModel.lists get() = state.value.playlists!!
    private fun at(plusSeconds: Long) = ZonedDateTime.ofInstant(now.plusSeconds(plusSeconds), zone)

    @Before fun main() {
        AunLog.enabled = false
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After fun reset() = Dispatchers.resetMain()

    @Test
    fun `without the rights neither is there`() {
        val page = edit(rights = EditRights())
        assertNull(page.state.value.publishTime)
        assertNull(page.state.value.playlists)
        assertNull(page.publishTime)
        assertNull(page.playlists)
    }

    @Test
    fun `a private video is scheduled, then moved, then canceled`() {
        val page = edit()
        val publish = page.publishTime!!
        assertEquals("2026-12-21T09:00+02:00[Africa/Cairo]", publish.suggested().toString())
        publish.submit()
        assertEquals(R.string.studio_schedule_pick, page.time.note?.text)
        publish.pick(at(3600))
        assertTrue(page.state.value.hasUnsent)
        assertFalse(page.state.value.dirty)
        publish.submit()
        assertEquals(EditNote(R.string.studio_schedule_success), page.time.note)
        assertEquals(VideoSchedule("2026-12-20T09:00:00Z"), page.time.schedule)
        assertFalse(page.state.value.hasUnsent)
        publish.pick(at(7200))
        publish.notifySubscribers(false)
        publish.submit()
        publish.cancel()
        assertEquals(EditNote(R.string.studio_schedule_cancelled), page.time.note)
        assertNull(page.time.schedule)
        assertEquals(
            listOf(
                "schedule 2026-12-20T09:00:00Z Africa/Cairo notify=true",
                "move 2026-12-20T10:00:00Z Africa/Cairo notify=false",
                "cancel"
            ),
            repo.editCalls
        )
    }

    @Test
    fun `a time that is past, too soon or too far is not sent`() {
        val page = edit()
        for ((seconds, text) in listOf(
            -60L to R.string.studio_schedule_future,
            60L to DesignR.string.aun_publish_time_soon,
            400L * 86_400 to DesignR.string.aun_publish_time_far
        )) {
            page.publishTime!!.pick(at(seconds))
            page.publishTime!!.submit()
            assertEquals(EditNote(text, isError = true), page.time.note)
        }
        assertTrue(repo.editCalls.isEmpty())
    }

    @Test
    fun `the time the server has is shown`() {
        repo.schedule = VideoSchedule("2026-12-25T18:00:00Z")
        assertEquals("2026-12-25T20:00+02:00[Africa/Cairo]", edit().time.at(zone).toString())
    }

    @Test
    fun `a public video has none until it is private, which scheduling saves`() {
        repo.schedule = VideoSchedule("2026-12-25T18:00:00Z")
        val page = edit("v1")
        assertNull(page.time.schedule)
        page.update { it.copy(isPublic = false, title = "Half typed") }
        page.publishTime!!.pick(at(3600))
        page.publishTime!!.submit()
        assertEquals(R.string.studio_schedule_success, page.time.note?.text)
        val video = repo.videos.first { it.id == "v1" }
        assertFalse(video.isPublic)
        assertEquals("Introduction to Tafsir", video.title)
        assertEquals("Half typed", page.state.value.form.title)
        assertTrue(page.state.value.dirty)
    }

    @Test
    fun `a video that waits for its premiere has no time of its own`() {
        repo.videos.replaceAll { it.copy(isHeldForPremiere = true) }
        assertNull(edit().state.value.publishTime)
    }

    @Test
    fun `publish now makes the page public`() {
        val page = edit()
        page.publishTime!!.publishNow()
        assertEquals(EditNote(R.string.studio_schedule_published), page.time.note)
        assertTrue(page.state.value.form.isPublic)
        assertFalse(page.state.value.dirty)
    }

    @Test
    fun `a refusal says so and shows what the server has now`() {
        repo.schedule = VideoSchedule("2026-12-25T18:00:00Z")
        val page = edit()
        repo.editError = CoreError.Http(409)
        repo.videos.replaceAll { if (it.id == "v2") it.copy(isPublic = true) else it }
        page.publishTime!!.cancel()
        assertEquals(EditNote(R.string.studio_schedule_cancel_failed, isError = true), page.time.note)
        assertNull(page.time.schedule)
        assertTrue(page.state.value.form.isPublic)
        assertFalse(page.time.busy)
    }

    @Test
    fun `what the Terms stopped goes on once they are accepted`() {
        val page = edit()
        repo.editError = StudioError.Forbidden("terms_required")
        page.publishTime!!.pick(at(3600))
        page.publishTime!!.submit()
        assertTrue(page.time.note!!.needsTerms)
        assertNull(page.time.schedule)
        repo.editError = null
        page.publishTime!!.termsAccepted()
        assertEquals(R.string.studio_schedule_success, page.time.note?.text)
    }

    @Test
    fun `playlists are ticked and unticked one at a time`() {
        val page = edit()
        val p1 = page.lists.playlists!!.first()
        page.playlists!!.toggle("p1")
        assertEquals(EditNote(R.string.studio_playlists_added, playlist = p1), page.lists.note)
        assertEquals(listOf("v2"), page.lists.playlists!!.first().videoIds)
        page.playlists!!.toggle("p1")
        assertEquals(R.string.studio_playlists_removed, page.lists.note?.text)
        assertTrue(page.lists.playlists!!.first().videoIds.isEmpty())
        repo.editError = CoreError.Http(500)
        page.playlists!!.toggle("p2")
        assertEquals(EditNote(R.string.studio_playlists_save_failed, isError = true), page.lists.note)
        assertTrue(page.lists.playlists!!.none { "v2" in it.videoIds })
        assertEquals(listOf("add p1 v2", "remove p1 v2", "add p2 v2"), repo.editCalls)
    }

    @Test
    fun `a playlist it was taken out of already counts as done`() {
        repo.playlists = listOf(StudioPlaylist("p1", "Series", true, videoIds = listOf("v2")))
        val page = edit()
        repo.playlists = listOf(StudioPlaylist("p1", "Series", true))
        repo.editError = CoreError.NotFound("video")
        page.playlists!!.toggle("p1")
        assertEquals(R.string.studio_playlists_removed, page.lists.note?.text)
        repo.playlists = emptyList()
        page.playlists!!.load()
        assertEquals(emptyList<StudioPlaylist>(), page.lists.playlists)
    }

    @Test
    fun `a new playlist needs a name, and has the video`() {
        val page = edit()
        page.playlists!!.name("  ")
        page.playlists!!.create()
        assertEquals(EditNote(R.string.studio_playlists_name_required, isError = true), page.lists.note)
        page.playlists!!.name(" Friday   talks ")
        assertTrue(page.state.value.hasUnsent)
        page.playlists!!.create()
        assertEquals(listOf("create Friday talks"), repo.editCalls)
        assertEquals(listOf("new", "p1", "p2"), page.lists.playlists!!.map { it.id })
        assertEquals("", page.lists.newName)
        assertEquals("Friday talks", page.lists.note?.playlist?.title)
    }
}
