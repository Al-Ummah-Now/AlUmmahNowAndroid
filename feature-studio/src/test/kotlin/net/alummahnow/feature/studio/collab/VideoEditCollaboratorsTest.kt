package net.alummahnow.feature.studio.collab

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.CollaborationState
import net.alummahnow.core.bridge.studio.Collaborators
import net.alummahnow.core.bridge.studio.StudioError
import net.alummahnow.core.bridge.studio.StudioRepository
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.core.bridge.studio.VideoEdit
import net.alummahnow.feature.collaborations.CollaboratorsInput
import net.alummahnow.feature.collaborations.R as CollaborationsR
import net.alummahnow.feature.collaborations.RowState
import net.alummahnow.feature.studio.FakeRepository
import net.alummahnow.feature.studio.edit.VideoEditViewModel
import net.alummahnow.fixtures.CollabFixture
import net.alummahnow.fixtures.CollabFixture.invited
import net.alummahnow.fixtures.FakeCollaborations
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The Collaborators field is saved by the page's one Save. */
@OptIn(ExperimentalCoroutinesApi::class)
class VideoEditCollaboratorsTest {
    private val base = FakeRepository()
    private var videoSaves = 0
    private val videos = object : StudioRepository by base {
        override suspend fun update(id: String, channelId: String, edit: VideoEdit): StudioVideo {
            videoSaves++
            return base.update(id, channelId, edit)
        }
    }
    private val saved = Collaborators("r1", 10, listOf(invited(CollabFixture.nur, CollaborationState.ACCEPTED)))
    private val server = FakeCollaborations(saved)
    private val model by lazy { VideoEditViewModel(videos, "c1", "v1", canEdit = true, server) }
    private val now get() = model.state.value
    private val rows get() = now.collaborators?.rows?.map { it.channel.id to it.state }

    @Before fun main() {
        AunLog.enabled = false
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After fun reset() = Dispatchers.resetMain()

    @Test
    fun `with the feature off nothing is read and nothing changes`() {
        model.showCollaborators(false)
        assertNull(now.collaborators)
        model.update { it.copy(title = "New title") }
        model.save()
        assertTrue(now.saved)
        assertTrue(server.log.isEmpty())
    }

    @Test
    fun `a server that has it off by now takes the field away again`() {
        server.refusal = StudioError.FeatureOff()
        model.showCollaborators(true)
        assertNull(now.collaborators)
        assertFalse(now.dirty)
    }

    @Test
    fun `a list that can't be read can be tried again, and Save leaves it alone`() {
        server.refusal = CoreError.Unavailable("x")
        model.showCollaborators(true)
        assertEquals(CollaboratorsInput.Status.FAILED, now.collaborators?.status)
        model.update { it.copy(title = "New title") }
        model.save()
        assertTrue(server.log.none { it.startsWith("save") })
        server.refusal = null
        model.loadCollaborators()
        assertEquals(listOf("nur" to RowState.ACCEPTED), rows)
    }

    @Test
    fun `only the collaborators changed - only they are sent`() {
        model.showCollaborators(true)
        assertFalse(now.dirty)
        model.updateCollaborators { it.add(CollabFixture.seerah) }
        assertTrue(now.dirty)
        model.save()
        assertEquals(0 to "save v1 nur, seerah", videoSaves to server.log.last())
        assertTrue(now.saved && !now.dirty && !now.saving)
        assertEquals(listOf("nur" to RowState.ACCEPTED, "seerah" to RowState.WAITING), rows)
    }

    @Test
    fun `both changed - both are sent, the video first`() {
        model.showCollaborators(true)
        model.update { it.copy(title = "New title") }
        model.updateCollaborators { it.remove("nur") }
        model.save()
        assertEquals(1 to "save v1", videoSaves to server.log.last().trim())
        assertTrue(now.saved)
    }

    @Test
    fun `a channel that can't be invited is marked, and the page says so`() {
        server.cannotInvite = setOf("kitchen")
        model.showCollaborators(true)
        model.updateCollaborators { it.add(CollabFixture.kitchen) }
        model.save()
        assertEquals(CollaborationsR.string.collab_not_invited, now.error)
        assertFalse(now.saved)
        assertEquals(listOf("nur" to RowState.ACCEPTED, "kitchen" to RowState.REFUSED), rows)
    }

    @Test
    fun `a list someone else changed is read again and keeps what was added`() {
        model.showCollaborators(true)
        model.updateCollaborators { it.add(CollabFixture.seerah) }
        server.saved = Collaborators("r5", 10, listOf(invited(CollabFixture.recitations, CollaborationState.WAITING)))
        model.save()
        assertEquals(CollaborationsR.string.collab_action_failed, now.error)
        assertEquals(listOf("recitations" to RowState.WAITING, "seerah" to RowState.NEW), rows)
        model.save()
        assertTrue(now.saved)
        assertEquals("save v1 recitations, seerah", server.log.last())
    }

    @Test
    fun `a failed save of the collaborators keeps them to try again`() {
        model.showCollaborators(true)
        model.updateCollaborators { it.add(CollabFixture.seerah) }
        server.refusal = CoreError.Unavailable("x")
        model.save()
        assertEquals(CollaborationsR.string.collab_action_failed, now.error)
        assertTrue(now.dirty && !now.saving)
    }
}
