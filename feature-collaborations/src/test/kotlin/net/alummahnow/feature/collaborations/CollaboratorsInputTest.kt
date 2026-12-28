package net.alummahnow.feature.collaborations

import net.alummahnow.core.bridge.studio.CollaborationState
import net.alummahnow.core.bridge.studio.CollaboratorChoice
import net.alummahnow.core.bridge.studio.Collaborators
import net.alummahnow.fixtures.CollabFixture
import net.alummahnow.fixtures.CollabFixture.invited
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CollaboratorsInputTest {
    private val nur = CollabFixture.nur
    private val seerah = CollabFixture.seerah
    private val kitchen = CollabFixture.kitchen
    private val saved = Collaborators(
        "r1",
        3,
        listOf(
            invited(nur, CollaborationState.ACCEPTED, analytics = true),
            invited(seerah, CollaborationState.WAITING),
            invited(kitchen, CollaborationState.DECLINED),
            invited(CollabFixture.young, CollaborationState.REMOVED)
        )
    )
    private val CollaboratorsInput.shown get() = rows.map { it.channel.id to it.state }

    @Test
    fun `a saved list shows open and answered rows, and is not a change by itself`() {
        val input = CollaboratorsInput.of(saved)
        assertEquals(
            listOf("nur" to RowState.ACCEPTED, "seerah" to RowState.WAITING, "kitchen" to RowState.DECLINED),
            input.shown
        )
        assertFalse(input.isDirty)
        assertEquals(2, input.used)
        assertEquals(listOf(null, "https://videos.example.org/studio/collaborations/i-seerah", null), input.rows.map { it.link })
    }

    @Test
    fun `order, analytics, a new and a removed channel are sent as the whole list`() {
        val input = CollaboratorsInput.of(saved).move("seerah", -1).analytics("seerah", true).remove("nur").add(CollabFixture.recitations)
        assertTrue(input.isDirty)
        assertEquals(listOf(CollaboratorChoice("seerah", true), CollaboratorChoice("recitations")), input.choices)
        assertFalse(CollaboratorsInput.of(saved).move("seerah", -1).move("seerah", 1).isDirty)
    }

    @Test
    fun `a full list takes no more, and answered rows hold no place`() {
        val full = CollaboratorsInput.of(saved).inviteAgain("kitchen")
        assertEquals(RowState.NEW, full.rows[2].state)
        assertTrue(full.isFull)
        assertEquals(full, full.add(CollabFixture.recitations))
        assertEquals(full.remove("nur").used, 2)
        assertEquals("the same channel twice", full.remove("nur"), full.remove("nur").add(kitchen))
        assertEquals("moved past the end", full, full.move("kitchen", 1))
    }

    @Test
    fun `channels that could not be invited stay, marked, and are not sent again`() {
        val input = CollaboratorsInput.of(saved).add(CollabFixture.recitations)
        val after = input.afterSave(saved.copy(revision = "r2"), setOf("recitations"))
        assertEquals("recitations" to RowState.REFUSED, after.shown.last())
        assertTrue(after.hasRefused)
        assertFalse(after.isDirty)
        assertFalse("recitations" in after.choices.map { it.channelId })
    }

    @Test
    fun `a list changed elsewhere keeps what this person added`() {
        val mine = CollaboratorsInput.of(saved).add(CollabFixture.recitations)
        val now = Collaborators("r9", 3, listOf(invited(seerah, CollaborationState.ACCEPTED)))
        val merged = mine.onto(now)
        assertEquals("r9", merged.revision)
        assertEquals(listOf("seerah" to RowState.ACCEPTED, "recitations" to RowState.NEW), merged.shown)
        assertTrue(merged.isDirty)
    }
}
