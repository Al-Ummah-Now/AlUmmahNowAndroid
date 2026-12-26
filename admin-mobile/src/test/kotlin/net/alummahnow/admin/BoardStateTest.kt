package net.alummahnow.admin

import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import net.alummahnow.admin.board.AdminFailure
import net.alummahnow.admin.board.BoardPage
import net.alummahnow.admin.board.BoardSection
import net.alummahnow.admin.board.BoardState
import net.alummahnow.admin.board.OverviewCard
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.admin.AdminAnswer
import net.alummahnow.core.bridge.admin.AdminDecision.Kind
import net.alummahnow.core.bridge.admin.AdminFigure
import net.alummahnow.core.bridge.admin.AdminWaitingKind
import net.alummahnow.core.bridge.admin.ReviewTab
import net.alummahnow.core.bridge.admin.StaffProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

internal val NOON: Instant = Instant.parse("2026-12-24T12:00:00Z")

/** The board of someone with [role], with nothing read yet; what it starts by itself is done before the call returns. */
internal fun boardOf(
    server: SampleServer,
    role: String = "super_admin",
    vararg permissions: String,
    language: String = "en",
    clock: () -> Instant = { NOON },
    onFailure: (AdminFailure) -> Unit = {}
) = BoardState(
    server.services,
    StaffProfile("u", null, listOf(role), permissions.toList()),
    language,
    CoroutineScope(Dispatchers.Unconfined),
    onFailure,
    clock
)

class BoardStateTest {
    private val server = SampleServer(NOON)

    @Before fun quiet() {
        AunLog.enabled = false
    }

    private fun loaded(role: String, vararg permissions: String, from: SampleServer = server) = boardOf(from, role, *permissions).also {
        runBlocking {
            it.loadOverview()
            it.decisions.load()
            it.work.loadCauses()
            it.work.loadJobs()
        }
    }

    @Test fun `each waiting row counts what its queue lists`() {
        val state = loaded("super_admin")
        assertEquals(AdminWaitingKind.REPORTS, state.waiting.first().kind)
        for (row in state.waiting) {
            state.open(row.kind)
            when (row.kind) {
                AdminWaitingKind.ERRORS -> assertEquals(BoardSection.ERRORS to row.count, state.section to state.causeCount)
                AdminWaitingKind.JOBS -> assertEquals(true to row.count, state.showsJobs to state.failedJobCount)
                else -> assertEquals(row.kind.name, row.count, state.decisions.open.size)
            }
        }
    }

    @Test fun `an answer closes its page and reads the counts again`() = runBlocking {
        val state = loaded("super_admin")
        val item = state.decisions.open.first()
        val before = state.badge(BoardSection.DECISIONS)
        state.go(BoardSection.DECISIONS, BoardPage.Decision(item.id))
        server.asked.clear()
        assertTrue(state.decisions.answer(item, AdminAnswer.LEAVE_UP))
        assertTrue(state.pages.isEmpty())
        assertEquals(before - 1, state.badge(BoardSection.DECISIONS))
        assertTrue("overview en" in server.asked)
    }

    @Test fun `back closes the page, then leads to the first section, then leaves the app`() {
        val state = loaded("super_admin")
        assertFalse(state.canGoBack)
        state.go(BoardSection.ERRORS, BoardPage.Cause("any"))
        state.back()
        assertEquals(BoardSection.ERRORS to 0, state.section to state.pages.size)
        assertTrue(state.canGoBack)
        state.back()
        assertEquals(BoardSection.OVERVIEW, state.section)
        assertFalse(state.canGoBack)
    }

    @Test fun `errors count failed jobs too, and the badge falls back on the overview`() = runBlocking {
        val state = boardOf(server)
        state.loadOverview()
        assertEquals("from the overview", 5, state.badge(BoardSection.ERRORS))
        assertEquals(15, state.badge(BoardSection.DECISIONS))
        state.work.loadCauses()
        state.work.loadJobs()
        assertEquals(5, state.badge(BoardSection.ERRORS))
        assertEquals(0, state.badge(BoardSection.PEOPLE))
    }

    @Test fun `a reviewer gets the review queues and nothing else`() {
        val state = loaded("content_reviewer", "review:decide")
        assertEquals(listOf(BoardSection.DECISIONS), state.access.sections)
        assertEquals(listOf(Kind.VIDEOS, Kind.KIDS), state.access.kinds)
        assertFalse(state.access.isAdmin)
        assertTrue("nothing is asked that the server refuses", server.asked.all { it == "list VIDEOS" || it == "list KIDS" })
        assertNull(state.work.causes.value)
    }

    @Test fun `a broken site and costs over the budget come before what waits`() {
        fun cards(sample: SampleBoard.State, role: String = "super_admin") = loaded(role, from = SampleServer(NOON, sample)).overviewCards
        assertEquals(OverviewCard.entries, cards(SampleBoard.State.USUAL))
        assertEquals(listOf(OverviewCard.SITE, OverviewCard.COSTS, OverviewCard.NEEDS), cards(SampleBoard.State.TROUBLE).take(3))
        assertFalse(OverviewCard.COSTS in cards(SampleBoard.State.TROUBLE, "moderator"))
    }

    @Test fun `an error that is dealt with leaves the list and closes its page`() = runBlocking {
        val state = loaded("super_admin")
        val cause = state.work.causes.value!!.causes.first { it.isPartlyRetryable }
        state.go(BoardSection.ERRORS, BoardPage.Cause(cause.id))
        state.work.close(cause)
        assertTrue(state.pages.isEmpty())
        assertFalse(state.work.causes.value!!.causes.any { it.id == cause.id })
    }

    @Test fun `costs, jobs and errors follow their own permissions`() {
        val moderator = loaded("moderator")
        assertFalse(AdminFigure.COSTS in moderator.access.figures || moderator.access.seesJobs || moderator.access.seesErrors)
        assertFalse(BoardSection.ERRORS in moderator.access.sections)
        assertTrue(moderator.waiting.none { it.kind == AdminWaitingKind.ERRORS || it.kind == AdminWaitingKind.CONTACT })
        assertFalse("the server refuses it to moderators", Kind.APPROVALS in moderator.access.kinds)
        assertTrue(AdminFigure.COSTS in boardOf(server, "moderator", "ops:read").access.figures)
    }

    @Test fun `another kind of figures never shows the old ones`() = runBlocking {
        val state = boardOf(server)
        state.loadFigures()
        assertTrue(state.figures.value != null)
        state.choose(if (state.figure == AdminFigure.USERS) AdminFigure.VISITS else AdminFigure.USERS)
        assertNull(state.figures.value)
    }

    @Test fun `costs are of the month whatever the period`() = runBlocking {
        val state = boardOf(server)
        state.period = 7
        state.choose(AdminFigure.VISITS)
        state.loadFigures()
        state.choose(AdminFigure.COSTS)
        state.loadFigures()
        assertTrue("figures VISITS 7" in server.asked)
        assertTrue("figures COSTS 30" in server.asked)
    }

    @Test fun `the first page has no cards without figures and says why`() = runBlocking {
        server.failure = CoreError.Network(java.io.IOException())
        val state = boardOf(server)
        state.loadOverview()
        assertTrue(state.overviewCards.isEmpty() && state.waiting.isEmpty())
        assertEquals(AdminFailure.OFFLINE, state.overview.failure)
    }

    @Test fun `another language reads what the server names again`() = runBlocking {
        val state = loaded("super_admin")
        val before = state.decisions.open.map { it.title }
        server.asked.clear()
        state.reload("en")
        assertTrue("the same language asks nothing", server.asked.isEmpty())
        state.reload("ar")
        assertTrue("overview ar" in server.asked)
        assertFalse(state.decisions.open.map { it.title } == before)
    }

    @Test fun `only a video in review on the screen is named in the record of a screenshot`() {
        val state = loaded("super_admin")
        assertNull(state.openReviewId(wide = true))
        state.go(BoardSection.DECISIONS, BoardPage.Decision("reports-comment-1"))
        assertNull(state.openReviewId(wide = false))
        state.go(BoardSection.DECISIONS, BoardPage.Decision("videos-fx-1"))
        assertEquals("fx-1", state.openReviewId(wide = false))
        state.go(BoardSection.DECISIONS, BoardPage.Reviews(ReviewTab.RECORDED))
        assertNull(state.openReviewId(wide = true))
    }
}
