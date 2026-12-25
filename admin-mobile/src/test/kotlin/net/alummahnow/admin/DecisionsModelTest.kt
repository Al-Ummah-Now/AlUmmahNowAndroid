package net.alummahnow.admin

import java.io.IOException
import kotlinx.coroutines.runBlocking
import net.alummahnow.admin.board.AdminFailure
import net.alummahnow.admin.board.BoardState
import net.alummahnow.admin.board.DecisionVideo
import net.alummahnow.admin.board.DecisionsModel
import net.alummahnow.admin.board.ServerAction
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.admin.AdminAnswer
import net.alummahnow.core.bridge.admin.AdminCheck
import net.alummahnow.core.bridge.admin.AdminDecision
import net.alummahnow.core.bridge.admin.AdminDecision.Kind
import net.alummahnow.core.bridge.admin.AdminOutcome
import net.alummahnow.core.bridge.admin.AdminRefusal
import net.alummahnow.core.bridge.admin.ReviewError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Nothing leaves the screen before the server has taken the answer. */
class DecisionsModelTest {
    private val server = SampleServer(NOON)
    private var now = NOON
    private val state: BoardState = boardOf(server, clock = { now })
    private val model = state.decisions

    @Before fun quiet() {
        AunLog.enabled = false
    }

    private suspend fun first(): AdminDecision {
        model.load()
        model.kind = Kind.REPORTS
        val id = model.open.first().id
        model.loadDetail(id)
        return model.detail(id).value!!
    }

    private val refusal: ServerAction.Refusal? get() = model.action.refusal

    @Test fun `the overdue come first, then the longest wait`() = runBlocking {
        first()
        assertEquals(listOf("comment-1", "video-2", "channel-3"), model.open.map { it.ref })
        assertEquals(3 to 0, model.count(Kind.REPORTS) to model.count(Kind.VIDEOS))
    }

    @Test fun `a taken answer leaves the list`() = runBlocking {
        val item = first()
        assertTrue(model.answer(item, AdminAnswer.TAKE_DOWN))
        assertEquals(listOf("video-2", "channel-3"), model.open.map { it.ref })
        assertEquals(2, model.count(Kind.REPORTS))
        assertNull(model.action.sending)
    }

    @Test fun `a reply on its way does not bring the message back`() = runBlocking {
        val item = first()
        server.isSlow = true
        assertTrue(model.answer(item, AdminAnswer.REPLY, "Thank you"))
        model.load(Kind.REPORTS)
        assertEquals(2 to 2, model.open.size to model.count(Kind.REPORTS))
        // Still there after that time: the reply was not sent, and it is shown again.
        now = NOON.plusSeconds(DecisionsModel.SENDING_SECONDS)
        model.load(Kind.REPORTS)
        assertEquals(3 to 3, model.open.size to model.count(Kind.REPORTS))
    }

    @Test fun `an email that failed is sent again and the message shown as it is then`() = runBlocking {
        server.isUnsent = true
        model.load()
        model.loadDetail("messages-1")
        val item = model.detail("messages-1").value!!
        val told = mutableListOf<String>()
        model.onAnswered = { told += it }
        assertTrue(model.answer(item, AdminAnswer.SEND_AGAIN))
        assertFalse(model.detail("messages-1").value!!.isUnsent)
        assertFalse(model.listed("messages-1")!!.isUnsent)
        // Nothing was decided, so its page stays.
        assertTrue(told.isEmpty())
        assertTrue(model.open.any { it.id == "messages-1" })
    }

    @Test fun `a reply that was kept is not asked for twice when its email failed`() = runBlocking {
        model.load()
        model.loadDetail("messages-1")
        val item = model.detail("messages-1").value!!
        server.refusals += AdminRefusal("reply_not_sent")
        server.isUnsent = true
        assertTrue(model.answer(item, AdminAnswer.REPLY, "Thank you"))
        assertEquals("reply_not_sent", refusal?.name)
        assertTrue(model.detail("messages-1").value!!.isUnsent)
        assertTrue(model.open.any { it.id == "messages-1" })
    }

    @Test fun `any other answer is as the server has it`() = runBlocking {
        val item = first()
        server.isSlow = true
        assertTrue(model.answer(item, AdminAnswer.LEAVE_UP))
        model.load(Kind.REPORTS)
        assertEquals(3, model.open.size)
    }

    @Test fun `a refused answer changes nothing and says why`() = runBlocking {
        val item = first()
        val errors = mapOf(
            CoreError.Http(500) to "failed",
            CoreError.Http(403) to "forbidden",
            AdminRefusal("different_reviewer") to "different_reviewer",
            // Nobody knows whether it arrived, so it is not called done.
            CoreError.Network(IOException()) to "unconfirmed"
        )
        for ((error, name) in errors) {
            server.refusals += error
            assertFalse(model.answer(item, AdminAnswer.TAKE_DOWN))
            assertEquals(ServerAction.Refusal(item.id, name), refusal)
            assertEquals(3, model.open.size)
        }
    }

    @Test fun `one video at a time, and nothing of it is left once it is closed`() = runBlocking {
        model.load()
        model.loadDetail("kids-1")
        val video = model.video("kids-1")
        server.refusals += CoreError.Network(IOException())
        video.open()
        assertEquals(DecisionVideo.State.FAILED, video.state)
        video.open(74)
        assertEquals(DecisionVideo.State.OPEN to 74_000L, video.state to video.playAt?.ms)
        model.video("kids-2")
        assertEquals(listOf(DecisionVideo.State.CLOSED, emptyList<String>(), null), listOf(video.state, video.urls, video.playAt))
        server.addresses = emptyList()
        model.loadDetail("kids-2")
        model.video("kids-2").run {
            open()
            assertEquals(DecisionVideo.State.NOTHING, state)
        }
    }

    @Test fun `offline sends nothing`() = runBlocking {
        val item = first()
        model.action.isOffline = { true }
        assertFalse(model.answer(item, AdminAnswer.LEAVE_UP))
        assertEquals("offline", refusal?.name)
        assertTrue(server.asked.none { it.startsWith("decide") })
    }

    @Test fun `what somebody else answered is read again`() = runBlocking {
        val item = first()
        server.gone += item.id
        assertFalse(model.answer(item, AdminAnswer.LEAVE_UP))
        assertEquals(listOf("video-2", "channel-3"), model.open.map { it.ref })
        assertEquals(AdminFailure.MISSING, model.detail(item.id).failure)
    }

    @Test fun `a new sign-in is asked for once and the answer sent again`() = runBlocking {
        val item = first()
        var asked = 0
        model.action.signInAgain = {
            asked++
            true
        }
        server.refusals += ReviewError.StepUpRequired()
        assertTrue(model.answer(item, AdminAnswer.TAKE_DOWN))
        assertEquals(1, asked)
        assertEquals(2, server.asked.count { it.startsWith("decide") })
    }

    @Test fun `without the new sign-in nothing happens`() = runBlocking {
        val item = first()
        server.refusals += ReviewError.StepUpRequired()
        assertFalse(model.answer(item, AdminAnswer.TAKE_DOWN))
        assertEquals("signIn", refusal?.name)
        assertEquals(3, model.open.size)
    }

    @Test fun `what needs a second person stays`() = runBlocking {
        val item = first()
        server.outcome = AdminOutcome.SENT_FOR_APPROVAL
        assertTrue(model.answer(item, AdminAnswer.TAKE_DOWN))
        assertEquals(3, model.open.size)
    }

    @Test fun `a broken queue hides no other`() = runBlocking {
        server.broken = setOf(Kind.KIDS)
        model.load()
        assertEquals(listOf(Kind.KIDS), model.failed.map { it.kind })
        assertNull(model.failure)
        assertTrue(model.open.isNotEmpty())
        model.kind = Kind.KIDS
        assertEquals(AdminFailure.SERVER to 0, model.failure to model.open.size)
    }

    @Test fun `a moderator reads requests but does not answer them`() {
        val request = AdminDecision(Kind.ACCESS, "1", "A", answers = listOf(AdminAnswer.APPROVE, AdminAnswer.DECLINE))
        assertEquals("readOnly", boardOf(server, "moderator").decisions.closed(request))
        // As the server has it: an admin's permissions do not name this one, the role is enough.
        assertNull(boardOf(server, "admin").decisions.closed(request))
    }

    @Test fun `a check is changed once the server says so`() = runBlocking {
        model.loadChecks()
        server.refusals += CoreError.Http(500)
        model.set(AdminCheck.Kind.VIDEOS, AdminCheck.State.NARROW)
        assertEquals(AdminCheck.State.OFF, model.state(AdminCheck.Kind.VIDEOS))
        assertEquals("failed", refusal?.name)
        model.set(AdminCheck.Kind.VIDEOS, AdminCheck.State.NARROW)
        assertEquals(AdminCheck.State.NARROW, model.state(AdminCheck.Kind.VIDEOS))
        assertNull(refusal)
    }
}
