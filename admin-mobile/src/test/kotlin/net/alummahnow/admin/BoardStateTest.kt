package net.alummahnow.admin

import java.time.Instant
import net.alummahnow.admin.board.BoardSection
import net.alummahnow.admin.board.BoardState
import net.alummahnow.core.bridge.admin.AdminDecision.Kind
import net.alummahnow.core.bridge.admin.AdminWaitingKind
import net.alummahnow.core.bridge.admin.StaffProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardStateTest {
    private val board = SampleBoard(arabic = false, now = Instant.parse("2026-12-24T12:00:00Z")).board()

    private fun state(role: String, vararg permissions: String) = BoardState(
        board,
        StaffProfile("u", null, listOf(role), permissions.toList())
    )

    @Test fun `each waiting row counts what its queue lists`() {
        val state = state("super_admin")
        assertEquals(AdminWaitingKind.REPORTS, state.waiting.first().kind)
        for (row in state.waiting) {
            state.open(row.kind)
            when (row.kind) {
                AdminWaitingKind.ERRORS, AdminWaitingKind.JOBS -> assertEquals(BoardSection.ERRORS, state.section)
                else -> assertEquals(row.kind.name, row.count, state.listed.size)
            }
        }
    }

    @Test fun `an answer leaves the list, the count and the overview until it is undone`() {
        val state = state("super_admin")
        val item = state.open.first()
        assertTrue("the overdue one is first", state.isLate(item))
        val before = state.count(item.kind)
        state.answer(item)
        assertEquals(before - 1, state.count(item.kind))
        assertFalse(item in state.open)
        assertTrue(state.waiting.none { it.overdue > it.count })
        state.undo(item)
        assertEquals(item, state.open.first())
    }

    @Test fun `a reviewer gets the review queues and nothing else`() {
        val state = state("content_reviewer", "review:decide")
        assertEquals(listOf(BoardSection.DECISIONS), state.access.sections)
        assertEquals(listOf(Kind.VIDEOS, Kind.APPEALS, Kind.KIDS), state.access.kinds)
        assertTrue(state.open.all { it.kind in state.access.kinds })
        assertFalse(state.access.isAdmin)
    }

    @Test fun `costs, jobs and errors follow their own permissions`() {
        val moderator = state("moderator")
        assertFalse(moderator.access.seesCosts || moderator.access.seesJobs || moderator.access.seesErrors)
        assertFalse(BoardSection.ERRORS in moderator.access.sections)
        assertTrue(moderator.waiting.none { it.kind == AdminWaitingKind.ERRORS || it.kind == AdminWaitingKind.CONTACT })
        assertTrue(state("moderator", "ops:read").access.seesCosts)
    }
}
