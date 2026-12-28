package net.alummahnow.feature.collaborations

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.CollaborationAudience
import net.alummahnow.core.bridge.studio.CollaborationPreview
import net.alummahnow.core.bridge.studio.CollaborationRefusal
import net.alummahnow.core.bridge.studio.CollaborationSettings
import net.alummahnow.core.bridge.studio.CollaborationState
import net.alummahnow.core.bridge.studio.CollaborationsView
import net.alummahnow.core.bridge.studio.PreviewCaption
import net.alummahnow.core.bridge.studio.StudioError
import net.alummahnow.fixtures.CollabFixture
import net.alummahnow.fixtures.CollabFixture.collaboration
import net.alummahnow.fixtures.FakeCollaborations
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CollaborationsViewModelTest {
    private val repo = FakeCollaborations(
        collaborations = listOf(
            collaboration("i1"),
            collaboration("i2", from = CollabFixture.seerah),
            collaboration("j1", CollaborationState.ACCEPTED)
        )
    )
    private val model by lazy { CollaborationsViewModel(repo, "nur").apply { refresh() } }
    private val now get() = model.state.value
    private val shown get() = now.items.map { it.id }

    @Before fun main() {
        AunLog.enabled = false
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After fun reset() = Dispatchers.resetMain()

    @Test
    fun `accepting moves the video to the joined ones, leaving takes it off`() {
        assertEquals(listOf("i1", "i2") to 2, shown to now.waiting)
        model.accept(now.items.first())
        assertEquals(listOf("i2") to 1, shown to now.waiting)
        assertEquals(R.string.collab_accepted_notice, now.notice?.text)
        assertEquals("i1", now.notice?.about?.id)
        model.show(CollaborationsView.JOINED)
        assertEquals(listOf("i1", "j1"), shown)
        assertNull(now.notice)
        model.leave(now.items.first())
        assertEquals(listOf("j1") to 1, shown to now.waiting)
        assertEquals(R.string.collab_left_notice, now.notice?.text)
    }

    @Test
    fun `declining can turn the channel away too`() {
        model.decline(now.items.first(), refuseChannel = false)
        model.decline(now.items.first(), refuseChannel = true)
        assertEquals(listOf("decline i1", "decline i2 refuse"), repo.log.filter { it.startsWith("decline") })
        assertTrue(now.items.isEmpty())
        assertEquals(0, now.waiting)
    }

    @Test
    fun `an invitation that closed meanwhile says so and the list is read again`() {
        val first = now.items.first()
        repo.collaborations = repo.collaborations.filterNot { it.id == "i1" } + first.copy(state = CollaborationState.CANCELLED)
        model.accept(first)
        assertEquals(R.string.collab_invitation_closed to true, now.notice?.let { it.text to it.isError })
        assertEquals(listOf("i2"), shown)
        assertNull(now.busy)
    }

    @Test
    fun `an invitation that can't be accepted yet stays, and other failures are plain`() {
        fun textFor(e: Exception): Int? {
            val item = now.items.first()
            repo.refusal = e
            model.accept(item)
            repo.refusal = null
            model.load()
            return now.notice?.text
        }
        fun refused(reason: CollaborationRefusal) = textFor(StudioError.CollaborationRefused(reason))
        assertEquals(R.string.collab_not_ready_to_join, refused(CollaborationRefusal.ITEM_NOT_READY))
        assertEquals(R.string.collab_not_ready_to_join, refused(CollaborationRefusal.ACCEPT_AFTER_LIVE))
        assertEquals(R.string.collab_action_failed, refused(CollaborationRefusal.CHANNEL_MOVING))
        assertEquals(R.string.collab_action_failed, textFor(CoreError.Unavailable("x")))
        assertEquals(listOf("i1", "i2"), shown)
    }

    @Test
    fun `a failed first read offers a retry, a failed later one keeps the list`() {
        repo.refusal = CoreError.Unavailable("x")
        assertEquals(CollaborationsUiState.Status.FAILED, now.status)
        repo.refusal = null
        model.load()
        assertEquals(listOf("i1", "i2"), shown)
        repo.refusal = CoreError.Unavailable("x")
        model.refresh()
        assertEquals(CollaborationsUiState.Status.READY to listOf("i1", "i2"), now.status to shown)
    }

    @Test
    fun `more invitations are read once each`() {
        repo.collaborations = (1..45).map { collaboration("i$it") }
        assertEquals(20, shown.size)
        model.loadMore()
        model.loadMore()
        assertEquals(45, shown.distinct().size)
        assertNull(now.cursor)
        val calls = repo.log.size
        model.loadMore()
        assertEquals(calls, repo.log.size)
    }

    @Test
    fun `a preview brings its captions, and failing is not the end of the invitation`() {
        repo.previewResult = CollaborationPreview("https://x/v.m3u8", captions = listOf(PreviewCaption("ar", "العربية", path = "/x")))
        model.open(now.items.first())
        assertEquals(PreviewState.Loaded(repo.previewResult, mapOf("ar" to "WEBVTT\n")), now.preview)
        model.close()
        assertNull(now.opened)
        repo.refusal = CoreError.Unavailable("x")
        model.open(now.items.first())
        assertEquals(PreviewState.Failed, now.preview)
    }

    @Test
    fun `a link opens what it is about, wherever that is now`() {
        model.openLinked("i2")
        assertEquals("i2" to CollaborationsView.INVITATIONS, now.opened?.id to now.view)
        model.close()
        model.openLinked("j1")
        assertEquals(CollaborationsView.JOINED to listOf("j1"), now.view to shown)
        assertNull(now.opened)
        model.openLinked("gone")
        assertEquals(R.string.collab_invitation_closed, now.notice?.text)
    }

    @Test
    fun `settings save only on Save, and what was allowed leaves the list`() {
        repo.channelSettings = CollaborationSettings(true, CollaborationAudience.ANYONE, listOf(CollabFixture.owner, CollabFixture.kitchen))
        val settings = CollaborationSettingsViewModel(repo, "nur")
        assertFalse(settings.state.value.isDirty)
        settings.save()
        settings.setAudience(CollaborationAudience.SUBSCRIBED)
        settings.setShowInTabs(false)
        settings.allow("evening")
        assertTrue(settings.state.value.isDirty)
        assertEquals(listOf("settings"), repo.log)
        settings.save()
        val after = settings.state.value
        assertEquals(CollaborationSettings(false, CollaborationAudience.SUBSCRIBED, listOf(CollabFixture.kitchen)), after.saved)
        assertFalse(after.isDirty)
        assertEquals(R.string.collab_saved, after.notice)
        repo.refusal = CoreError.Unavailable("x")
        settings.setShowInTabs(true)
        settings.save()
        assertTrue(settings.state.value.isDirty && settings.state.value.isError)
    }
}
