package net.alummahnow.core.bridge.admin

import java.net.URLDecoder
import java.util.Collections
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.alummahnow.core.bridge.CoreError
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `admin-qa-answers.json`: what admin-api on QA really answered to each request of this app, as an admin and as a moderator. Every name,
 * address, id, text and cost in it was replaced; the shapes, states and codes are the server's. The Apple app reads the same file.
 */
class AdminQaAnswerTest {
    /** The app's own services, answered from the file by path and query. A request it does not hold fails the test. */
    private class Qa(role: String, withItems: Boolean = false) {
        private val all = Json.parseToJsonElement(
            checkNotNull(javaClass.getResource("/fixtures/admin-qa-answers.json")).readText()
        ).jsonObject
        private val answers = all.getValue(role).jsonObject + if (withItems) all.getValue("items").jsonObject else emptyMap()
        val unknown: MutableList<String> = Collections.synchronizedList(mutableListOf())
        val server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = URLDecoder.decode(request.path, "UTF-8")
                    val key = if (request.method == "GET") path else "${request.method} $path"
                    val answer = answers[key]?.jsonObject ?: return MockResponse().setResponseCode(TEAPOT).also { unknown += key }
                    return MockResponse().setResponseCode(answer.getValue("status").jsonPrimitive.int)
                        .setBody(answer.getValue("body").toString())
                }
            }
            start()
        }
        private val base = server.url("/").toString()
        private val http = AdminHttp(base, { "tok" })
        val review = HttpReviewService(base, base, { "tok" }, servesAllStaff = true)
        val figures = HttpAdminFigures(http)
        val decisions = HttpAdminDecisions(http, review)
        val work = HttpAdminWork(http)
        val people = HttpAdminPeople(http)
        val checks = HttpAdminChecks(http)
        val alerts = HttpAdminAlerts(http)

        /** How many rows the server sent, to compare with how many the app could read. */
        fun rows(path: String, list: String = "items"): Int =
            answers.getValue(path).jsonObject.getValue("body").jsonObject.getValue("result").jsonObject.getValue(list).jsonArray.size
    }

    private val open = mutableListOf<Qa>()

    private fun qa(role: String, withItems: Boolean = false) = Qa(role, withItems).also { open += it }

    @After fun close() = open.forEach {
        it.server.shutdown()
        assertEquals("QA was never asked for these", emptyList<String>(), it.unknown)
    }

    private suspend fun isRefused(work: suspend () -> Any): Boolean {
        val error = runCatching { work() }.exceptionOrNull()
        return error is ReviewError.NotStaff || (error as? CoreError.Http)?.code == FORBIDDEN
    }

    @Test fun `an admin reads every figure`() = runTest {
        val figures = qa("admin").figures
        val all = figures.overview("en")
        assertEquals(11, all.waiting.value?.size)
        assertEquals(30, all.users.value?.joined?.counts?.size)
        assertEquals(30, all.visits.value?.visits?.counts?.size)
        assertEquals(listOf("direct", "platform", "search"), all.visits.value?.sources?.map { it.id })
        assertNotNull(all.views.value)
        assertNotNull(all.live.value)
        assertNotNull(all.jobs.value)
        assertTrue(all.site.value!!.parts.isNotEmpty())
        assertTrue(all.costs.value!!.monthToDate > 0)
        for (figure in AdminFigure.entries) {
            val one = figures.figures(figure, 30, "ar")
            val part = when (figure) {
                AdminFigure.USERS -> one.users
                AdminFigure.VISITS -> one.visits
                AdminFigure.VIEWS -> one.views
                AdminFigure.PLAYBACK -> one.playback
                AdminFigure.CONTENT -> one.content
                AdminFigure.NEWSLETTER -> one.newsletter
                AdminFigure.COSTS -> one.costs
            }
            assertNotNull(figure.name, part.value)
        }
    }

    @Test fun `a moderator reads their part and is told of the rest`() = runTest {
        val qa = qa("moderator")
        val all = qa.figures.overview("en")
        for (part in listOf(all.users, all.visits, all.views, all.live)) assertNotNull(part.value)
        for (part in listOf(all.costs, all.site, all.jobs)) assertEquals(AdminPart.Forbidden, part)
        assertTrue(isRefused { qa.work.causes() })
        assertTrue(isRefused { qa.decisions.list(AdminDecision.Kind.MESSAGES, "en") })
        assertTrue(isRefused { qa.decisions.list(AdminDecision.Kind.APPROVALS, "en") })
        assertEquals(3, qa.checks.checks().size)
        assertTrue(qa.alerts.alerts(reviewsOnly = false).emails.keys.all { it.isHourly })
    }

    @Test fun `no user or channel is lost`() = runTest {
        for (role in listOf("admin", "moderator")) {
            val qa = qa(role)
            val users = qa.people.people("qa", "en").items
            assertEquals(qa.rows("/api/content/users?q=qa&sort=newest&pageSize=50"), users.size)
            assertTrue(users.all { it.joined != null && it.name.isNotEmpty() })
            val channels = qa.people.channels("qa", "ar").items
            assertEquals(qa.rows("/api/content/channels?q=qa&sort=newest&pageSize=50"), channels.size)
            assertTrue(channels.all { it.created != null && it.name.isNotEmpty() })
            users.take(2).forEach { assertNotNull(qa.people.person(it.id, "en").whole) }
            channels.take(2).forEach { assertNotNull(qa.people.channel(it.id, "en").owner) }
            assertEquals(3, qa.people.tiers("ar").size)
        }
    }

    @Test fun `no error is lost and switched off jobs are not an error`() = runTest {
        val qa = qa("admin")
        val causes = qa.work.causes().causes
        assertEquals(qa.rows("/api/errors/causes?limit=100", "causes"), causes.size)
        assertTrue(causes.all { it.items.isNotEmpty() && it.lastSeen >= it.firstSeen })
        val off = runCatching { qa.work.jobs() }.exceptionOrNull()
        assertEquals(AdminHttp.FEATURE_OFF, (off as CoreError.Unavailable).reason)
    }

    @Test fun `every queue is read and each item opens`() = runTest {
        val qa = qa("admin", withItems = true)
        val withOne =
            setOf(AdminDecision.Kind.REPORTS, AdminDecision.Kind.ACCESS, AdminDecision.Kind.MESSAGES, AdminDecision.Kind.KIDS)
        for (kind in AdminDecision.Kind.entries) {
            val list = qa.decisions.list(kind, "ar")
            assertEquals(kind.name, if (kind in withOne) 1 else 0, list.items.size)
            for (item in list.items) {
                val whole = qa.decisions.detail(kind, item.ref, "en")
                assertNotNull(kind.name, whole.since)
                assertTrue(kind.name, whole.answers.isNotEmpty())
            }
        }
    }

    /** Somebody else was first: the server's code reaches the page, which then reads the item again. */
    @Test fun `a second answer is refused by name`() = runTest {
        val decisions = qa("admin", withItems = true).decisions
        val refusals = listOf(
            Triple(AdminDecision.Kind.REPORTS, AdminAnswer.TAKE_DOWN, "already_closed"),
            Triple(AdminDecision.Kind.ACCESS, AdminAnswer.DECLINE, "tier_request_not_pending")
        )
        for ((kind, answer, code) in refusals) {
            val item = decisions.detail(kind, decisions.list(kind, "en").items.first().ref, "en")
            val refusal = runCatching { decisions.decide(item, answer, "Test", null) }.exceptionOrNull() as AdminRefusal
            assertEquals(code, refusal.code)
            assertTrue(refusal.itemHasChanged)
        }
    }

    @Test fun `checks, alerts and the profile are read`() = runTest {
        val qa = qa("admin")
        assertEquals(AdminCheck.Kind.entries, qa.checks.checks().map { it.kind })
        assertEquals(AdminAlert.entries.toSet(), qa.alerts.alerts(reviewsOnly = false).emails.keys)
        assertTrue(qa.review.profile().permissions.isNotEmpty())
        for (tab in ReviewTab.entries) assertTrue(qa.review.queue(tab, null, null).items.isEmpty())
    }

    private companion object {
        const val TEAPOT = 418
        const val FORBIDDEN = 403
    }
}
