package net.alummahnow.admin

import java.io.IOException
import kotlinx.coroutines.runBlocking
import net.alummahnow.admin.board.AccountTarget
import net.alummahnow.admin.board.AdminFailure
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.admin.AdminAccountAction
import net.alummahnow.core.bridge.admin.AdminAlert
import net.alummahnow.core.bridge.admin.AdminCause
import net.alummahnow.core.bridge.admin.AdminJob
import net.alummahnow.core.bridge.admin.AdminOutcome
import net.alummahnow.core.bridge.admin.AdminPushAlert
import net.alummahnow.core.bridge.admin.AdminRefusal
import net.alummahnow.core.bridge.admin.ReviewError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Errors, jobs, people and alerts change only once the server has said yes. */
class WorkAndPeopleTest {
    private val server = SampleServer(NOON)
    private val state = boardOf(server, language = "ar")
    private val work = state.work
    private val people = state.people

    @Before fun quiet() {
        AunLog.enabled = false
    }

    private fun cause(id: String = "c-1"): AdminCause = work.causes.value!!.causes.first { it.id == id }

    private suspend fun target(id: String): AccountTarget {
        people.loadPerson(id)
        return AccountTarget(people.person(id).value!!)
    }

    @Test fun `a retry shows what is being tried`() = runBlocking {
        work.loadCauses()
        work.retry(cause())
        assertEquals(3 to 0, cause().retrying to cause().canRetry)
        assertNull(state.action.refusal)
    }

    @Test fun `a refused retry changes nothing`() = runBlocking {
        work.loadCauses()
        server.refusals += AdminRefusal("nothing_to_retry")
        work.retry(cause())
        assertEquals(0, cause().retrying)
        assertEquals("nothing_to_retry", state.action.refusal?.name)
    }

    @Test fun `a retry is sent again after a new sign-in`() = runBlocking {
        work.loadCauses()
        state.action.signInAgain = { true }
        server.refusals += ReviewError.StepUpRequired()
        work.retry(cause())
        assertEquals(2, server.asked.count { it == "retry c-1" })
        assertEquals(3, cause().retrying)
    }

    @Test fun `fixed leaves the list once it is closed`() = runBlocking {
        work.loadCauses()
        server.refusals += CoreError.Http(500)
        work.close(cause())
        assertEquals(3, work.causes.value!!.causes.size)
        work.close(cause())
        assertEquals(listOf("c-2", "c-3"), work.causes.value!!.causes.map { it.id })
    }

    /** The answer was lost, so nobody knows whether it arrived: asking again must not try the job twice. */
    @Test fun `asking again after a lost answer is the same request`() = runBlocking {
        work.loadJob("transcode:1")
        val job = work.job("transcode:1").value!!
        server.refusals += CoreError.Network(IOException())
        work.ask(AdminJob.Action.RETRY, job)
        assertEquals("unconfirmed", state.action.refusal?.name)
        work.ask(AdminJob.Action.RETRY, job)
        work.ask(AdminJob.Action.CANCEL, job)
        assertEquals(3, server.keys.size)
        assertEquals(server.keys[0], server.keys[1])
        assertNotEquals(server.keys[1], server.keys[2])
    }

    @Test fun `the server searches, and a failed search never shows the one before`() = runBlocking {
        people.find("", isChannels = false)
        people.find("bilal", isChannels = false)
        assertEquals(listOf("p-4"), people.people.value!!.items.map { it.id })
        assertTrue(people.hasFound("bilal", isChannels = false))
        assertFalse(people.hasFound("bilal", isChannels = true))
        server.failure = CoreError.Network(IOException())
        people.find("bilal", isChannels = false)
        assertNotNull("the same question keeps its answer", people.people.value)
        people.find("sana", isChannels = false)
        assertNull(people.people.value)
        assertEquals(AdminFailure.OFFLINE, people.people.failure)
    }

    @Test fun `a reviewer does not search people`() = runBlocking {
        boardOf(server, "content_reviewer").people.find("", isChannels = false)
        assertTrue(server.asked.isEmpty())
    }

    @Test fun `a ban counts once the server has taken it`() = runBlocking {
        people.find("", isChannels = false)
        val target = target("p-1")
        server.refusals += CoreError.Http(403)
        assertFalse(people.change(AdminAccountAction.BAN, target, null, null))
        assertFalse(people.person("p-1").value!!.isBanned)
        assertEquals("forbidden", state.action.refusal?.name)
        assertTrue(people.change(AdminAccountAction.BAN, target, null, "Spam"))
        assertTrue(people.person("p-1").value!!.isBanned)
        assertTrue("the list says so too", people.people.value!!.items.first { it.id == "p-1" }.isBanned)
        assertEquals("Spam", server.sent.last().text)
    }

    @Test fun `a tier that needs approval is not called changed`() = runBlocking {
        server.outcome = AdminOutcome.SENT_FOR_APPROVAL
        assertTrue(people.change(AdminAccountAction.TIER, target("p-1"), "creator", null))
        assertEquals("member", people.person("p-1").value!!.tierId)
    }

    /** Theirs is not known here, so the app's own goes along. */
    @Test fun `a warning names its reason and its language`() = runBlocking {
        assertTrue(people.change(AdminAccountAction.WARN, target("p-2"), "spam", null))
        assertEquals(listOf(SampleServer.Sent(AdminAccountAction.WARN, "p-2", "spam", null, "ar")), server.sent)
        assertEquals(2, people.person("p-2").value!!.warnings)
    }

    @Test fun `a channel is suspended and brought back`() = runBlocking {
        people.loadChannel("ch-2")
        val channel = people.channel("ch-2").value!!
        assertEquals(listOf(AdminAccountAction.VERIFY, AdminAccountAction.SUSPEND), people.actions(channel))
        assertTrue(people.change(AdminAccountAction.SUSPEND, AccountTarget(channel), null, null))
        assertEquals(
            listOf(AdminAccountAction.VERIFY, AdminAccountAction.RESTORE),
            people.actions(people.channel("ch-2").value!!)
        )
    }

    @Test fun `a moderator may only warn`() = runBlocking {
        val model = boardOf(server, "moderator").people
        model.loadPerson("p-1")
        model.loadChannel("ch-1")
        assertEquals(listOf(AdminAccountAction.WARN), model.actions(model.person("p-1").value!!))
        assertTrue(model.actions(model.channel("ch-1").value!!).isEmpty())
    }

    @Test fun `someone who is gone is not a fault`() = runBlocking {
        people.loadPerson("nobody")
        assertEquals(AdminFailure.MISSING, people.person("nobody").failure)
    }

    @Test fun `a switch moves once the server has taken it`() = runBlocking {
        state.alerts.load()
        server.refusals += CoreError.Http(500)
        state.alerts.set(AdminAlert.COSTS, true)
        assertEquals(false, state.alerts.chosen.value!!.emails[AdminAlert.COSTS])
        assertEquals("costs", state.action.refusal?.id)
        state.alerts.set(AdminAlert.COSTS, true)
        assertEquals(true, state.alerts.chosen.value!!.emails[AdminAlert.COSTS])
        assertTrue("alert costs true ar" in server.asked)
        // The app's alert about the same thing is a switch of its own
        state.alerts.set(AdminPushAlert.COSTS, true)
        assertEquals(true, state.alerts.chosen.value!!.pushes[AdminPushAlert.COSTS])
        assertTrue("push costs true" in server.asked)
        server.refusals += CoreError.Http(500)
        state.alerts.set(AdminPushAlert.APPROVALS, true)
        assertEquals("push-approvals", state.action.refusal?.id)
    }
}
