package net.alummahnow.core.bridge.admin

import java.time.Instant
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonObject
import net.alummahnow.core.bridge.CoreError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Figures, errors, jobs, people, checks and alerts as admin-api sends them, over made-up rows. */
class HttpAdminServicesTest {
    @get:Rule internal val api = FakeAdminApis()

    private val now: Instant = Instant.ofEpochSecond(1_798_041_600)

    private fun json(text: String) = FakeAdminApi.json(text)

    private fun recorded(name: String) = checkNotNull(javaClass.getResource("/fixtures/$name.json")).readText()

    private fun figures(result: String, language: String = "en"): AdminFigures =
        HttpAdminFigures(AdminHttp("https://admin.example", { null }), { now }).figures(json(result).jsonObject, language)

    private fun summary(name: String = "admin-summary", language: String = "en") =
        figures(json(recorded(name)).jsonObject.getValue("result").toString(), language)

    // Figures: `admin-summary*.json` are answers of admin-api's own code over made-up rows.

    @Test fun `visits are grouped by the kind of place they came from`() {
        val parts = listOf("search:bing" to 3, "social:x" to 4, "search:google" to 5, "search:ai" to 2, "email" to 1, "site" to 1)
        val recorded = json(recorded("admin-summary")).jsonObject.getValue("result").toString()
        val sources = parts.joinToString(prefix = "\"sources\":[", postfix = "]") { """{"key":"${it.first}","count":${it.second}}""" }
        val answer = recorded.replaceFirst(Regex(""""sources":\[[^]]*]"""), sources)
        assertEquals(
            listOf(AdminShare("search", 8.0), AdminShare("social", 4.0), AdminShare("ai", 2.0), AdminShare("site", 2.0)),
            figures(answer).visits.value!!.sources
        )
    }

    @Test fun `every section of the server is read`() {
        val all = summary()
        // The newest of the sections, not the moment of reading.
        assertEquals(now.minusSeconds(3600), all.asOf)
        val waiting = all.waiting.value!!
        assertEquals(8, waiting.size)
        assertEquals(Instant.ofEpochSecond(1_797_760_800), waiting.first { it.kind == AdminWaitingKind.REPORTS }.oldest)
        assertEquals(1, waiting.first { it.kind == AdminWaitingKind.REVIEWS }.overdue)
        val users = all.users.value!!
        assertEquals(7, users.joined.counts.size)
        assertEquals(-0.5, users.joined.change(7)!!, 0.0)
        val visits = all.visits.value!!
        assertEquals(listOf(AdminShare("phone", 10.0)), visits.devices)
        assertNull("nothing to compare with", visits.visits.change(7))
        val costs = all.costs.value!!
        assertEquals(3.65, costs.monthToDate, 0.0)
        assertNull(costs.budget)
        assertFalse(costs.isOver)
        assertEquals(33, costs.meters.size)
        val playback = all.playback.value!!
        assertEquals(0.2, playback.plays.change(7)!!, 0.001)
        assertEquals(0.8, playback.startSeconds!!, 0.0)
        assertEquals(200L, all.content.value?.storageBytes)
        assertEquals(1L, all.newsletter.value?.arabic)
        assertEquals(3, all.jobs.value?.failed)
        assertEquals(listOf("Slow videos"), all.site.value!!.incidents.map { it.title })
        assertEquals(listOf("بطء في المرئيات"), summary(language = "ar").site.value!!.incidents.map { it.title })
        val live = all.live.value!!
        assertEquals(2, live.total)
        assertEquals(listOf("Friday sermon", null), live.onAir.map { it.title })
    }

    @Test fun `a moderator is told what is not theirs`() {
        val all = summary("admin-summary-moderator")
        for (part in listOf(all.costs, all.playback, all.site, all.jobs, all.newsletter)) assertEquals(AdminPart.Forbidden, part)
        assertEquals(
            listOf(AdminWaitingKind.REPORTS, AdminWaitingKind.REVIEWS, AdminWaitingKind.SIGNALS),
            all.waiting.value!!.map { it.kind }
        )
        assertNotNull(all.users.value)
        assertNull(all.content.value!!.storageBytes)
    }

    /** One section this version cannot read never takes the others with it, and is never shown as zero. */
    @Test fun `a broken section is unavailable alone`() {
        val all = figures(
            """{"users":{"state":"ok","total":"many"},"live":{"state":"unavailable","code":"failed"},"jobs":{"state":"new"},
            "attention":{"state":"ok","rows":[{"kind":"kids","count":1000,"more":true,"oldest":"2026-12-20 10:00:00"},
            {"kind":"appeals","count":1,"oldest":"yesterday"},{"kind":"later","count":9,"oldest":null}]},
            "health":{"state":"ok","components":[{"id":"x","en":"X","ar":"س","state":"on fire","latencyMs":null}],
            "incidents":[],"uptime":null,"daily":[]}}"""
        )
        for (part in listOf(all.users, all.live, all.jobs, all.costs)) assertEquals(AdminPart.Unavailable, part)
        val waiting = all.waiting.value!!
        assertEquals(listOf(AdminWaitingKind.KIDS, AdminWaitingKind.APPEALS), waiting.map { it.kind })
        assertTrue(waiting[0].hasMore)
        assertNull(waiting[1].oldest)
        assertFalse("an unknown state is not called working", all.site.value!!.parts.single().health == AdminHealth.OPERATIONAL)
    }

    @Test fun `a period asks for the days before it`() = runTest {
        val path = "/api/widgets/summary"
        val answer = json(recorded("admin-summary")).jsonObject.getValue("result").toString()
        // The days before are a help: without them the page still has its figures.
        val server = api(path to answer, refusals = mapOf("$path?visits=90" to (500 to "")))
        val service = HttpAdminFigures(server.http)
        assertEquals(7, service.figures(AdminFigure.VISITS, 7, "en").visits.value!!.visits.counts.size)
        service.figures(AdminFigure.VIEWS, 90, "en")
        service.figures(AdminFigure.COSTS, 7, "en")
        service.figures(AdminFigure.CONTENT, 30, "en")
        service.overview("en")
        val asked = listOf(
            "visits=7",
            "visits=90",
            "videos=90",
            "cloud=1&costs=1",
            "content=30",
            "attention=1&costs=1&health=1&jobs=1&live=1&users=30&videos=30&visits=30"
        )
        assertEquals(asked.map { "GET $path?$it" }, server.lines)
    }

    @Test fun `the widgets of a device share their requests`() = runTest {
        val path = "/api/widgets/summary"
        val answer = json(recorded("admin-summary")).jsonObject.getValue("result").toString()
        val server = api(path to answer, refusals = mapOf("$path?visits=90" to (500 to "")))
        val service = HttpAdminFigures(server.http)
        val month = setOf(AdminFigurePart.VISITS, AdminFigurePart.ATTENTION, AdminFigurePart.USERS)
        val all = service.widgets(mapOf(30 to month, 7 to setOf(AdminFigurePart.CONTENT), 90 to emptySet()), "en")
        assertEquals(setOf(30, 7), all.keys)
        assertNotNull("without the days before", all.getValue(30).visits.value)
        assertEquals(
            listOf("attention=1&users=30&visits=30", "content=7", "visits=90").map { "GET $path?$it" },
            server.lines.sorted()
        )
        val before = server.lines.size
        service.widgets(mapOf(7 to setOf(AdminFigurePart.VIEWS), 90 to setOf(AdminFigurePart.VIEWS)), "en")
        val later = server.lines.drop(before).map { it.substringAfter('?') }
        assertEquals("the longest period is asked for once", listOf("videos=7", "videos=90"), later.sorted())
    }

    // Errors and jobs.

    private val cause = """
        {"group_id":"g1","cause_key":"k1","app":"processor","title":"Caption job failed","reason":" ","source":"queue",
        "items":3,"retrying":1,"retryable":2,"occurrences":9,"first_seen":"2026-12-22T09:00:00.000Z",
        "last_seen":"2026-12-24T09:00:00.000Z","preview":[
        {"id":"a1","title":"Caption job failed","item_type":"video","item_id":"v1"},
        {"id":"a2","title":"Caption job failed","item_type":"video","item_id":"v2"},
        {"id":"a3","title":"A nightly run","item_type":null,"item_id":null}]}
    """

    private fun cause(key: String?) = AdminCause("g1", key, "t", null, "web", "queue", emptyList(), 2, 2, 1, now, now)

    @Test fun `a cause names what it stopped`() = runTest {
        val causes = "/api/errors/causes" to """{"causes":[$cause,{"title":"broken"}],"total":12}"""
        val names = "/api/names" to """{"users":{},"items":{"video:v1":{"title":"A walk"},"video:v2":{"title":null}}}"""
        val server = api(causes, names)
        val list = HttpAdminWork(server.http).causes()
        assertEquals(12, list.total)
        val found = list.causes.single()
        assertEquals("g1-k1", found.id)
        assertNull("blank words are no reason", found.reason)
        // A title the server withholds is not replaced by a guess: the ID stays.
        assertEquals(listOf("A walk", "v2", "A nightly run"), found.items.map { it.name })
        assertEquals(listOf(null, "video", null), found.items.map { it.kind })
        assertEquals(json("""{"items":[{"kind":"video","id":"v1"},{"kind":"video","id":"v2"}]}"""), server.asked.last().body)
        assertEquals("v1", HttpAdminWork(api(causes).http).causes().causes.single().items.first().name)
    }

    @Test fun `a retry and a fix are about the whole cause`() = runTest {
        val server = api("/api/errors/causes/retry" to """{"queued":2,"causes":[]}""", "/api/errors/causes" to "{}")
        assertEquals(2, HttpAdminWork(server.http).retry(cause("k1")))
        assertEquals(json("""{"groupId":"g1","cause":"k1"}"""), server.asked.last().body)
        HttpAdminWork(server.http).close(cause(null))
        assertEquals("PATCH /api/errors/causes", server.lines.last())
        assertEquals(json("""{"groupId":"g1","cause":null,"status":"resolved"}"""), server.asked.last().body)
        val none = api(refusals = mapOf("/api/errors/causes/retry" to (409 to FakeAdminApi.refusal("conflict"))))
        assertEquals("nothing_to_retry", refusedWith<AdminRefusal> { HttpAdminWork(none.http).retry(cause("k1")) }.code)
    }

    private fun job(id: String, state: String, more: String = "") =
        """{"id":"$id","pipeline":"media","kind":"transcode","item":{"type":"video","id":"v","title":"A walk"},
        "channel":{"id":"c","name":"Paths"},"state":"$state","phase":null,"reason":null,"attempt":2,
        "maxAttempts":3,"progress":40,"updatedAt":1797930000000$more}"""

    private val actions = ""","generation":4,"revision":7,"actions":{"retry":{"allowed":true,"why":null},
        "cancel":{"allowed":false,"why":"state"}},"command":null,"current":{"lines":[
        {"at":1797930000000,"code":"started"},{"at":1797930001000,"code":"failed","reason":"timeout"}]}"""

    @Test fun `what failed comes first and half a list is an error`() = runTest {
        fun page(state: String, body: String) = "/api/ops/jobs?state=$state&limit=25" to body
        val none = """{"jobs":[],"nextCursor":null,"total":0}"""
        val failed = page("failed", """{"jobs":[${job("transcode:1", "failed")},{}],"nextCursor":"n","total":40}""")
        val server = api(
            failed,
            page("dlq", """{"jobs":[${job("transcode:2", "dlq")}],"nextCursor":null,"total":2}"""),
            page("running", """{"jobs":[${job("transcode:3", "running")}],"nextCursor":null,"total":1}"""),
            page("queued", none),
            page("waiting", none)
        )
        val list = HttpAdminWork(server.http).jobs()
        assertEquals(listOf("transcode:1", "transcode:2", "transcode:3"), list.jobs.map { it.id })
        assertEquals(42, list.failed)
        assertTrue(list.hasMore)
        assertEquals("only what runs has got somewhere", listOf(null, null, 0.4), list.jobs.map { it.progress })
        refusedWith<CoreError.NotFound> { HttpAdminWork(api(failed).http).jobs() }
    }

    @Test fun `a job is asked about the state that was read`() = runTest {
        val path = "/api/ops/jobs/transcode:1"
        val retry = """{"id":"x","action":"retry","state":"queued","reason":null}"""
        val server = api(path to job("transcode:1", "failed", actions), "$path/retry" to retry)
        val work = HttpAdminWork(server.http)
        val job = work.job("transcode:1")
        assertEquals(setOf(AdminJob.Action.RETRY), job.actions)
        assertEquals("timeout", job.lines.last().reason)
        assertTrue(work.ask(AdminJob.Action.RETRY, job, "one").isUnderWay)
        assertEquals(json("""{"generation":4,"revision":7}"""), server.asked.last().body)
        assertEquals("one", server.asked.last().key)
        val off = api(refusals = mapOf("$path/retry" to (404 to FakeAdminApi.refusal("feature_off"))))
        val refusal = refusedWith<AdminRefusal> { HttpAdminWork(off.http).ask(AdminJob.Action.RETRY, job, "one") }
        assertEquals("job_actions_off", refusal.code)
        val blocked = ""","actions":{"retry":{"allowed":false,"why":"pipeline_off"},"cancel":{"allowed":false,"why":"state"}}"""
        assertEquals("pipeline_off", HttpAdminWork(api("/api/ops/jobs/x:1" to job("x:1", "dlq", blocked)).http).job("x:1").blocked)
        for (id in listOf("../me", "a/b", "", "..", "a?b", "a b")) {
            val untouched = api()
            refusedWith<CoreError.NotFound> { HttpAdminWork(untouched.http).job(id) }
            assertTrue(untouched.lines.isEmpty())
        }
    }

    // Users and channels.

    private val tiers =
        "/api/content/creator-tiers" to
            """{"items":[{"id":"free","name":"Free","nameAr":"مجاني"},{"id":"pro","name":"Pro"},{"broken":1}]}"""

    @Test fun `the server is asked for the newest that match`() = runTest {
        val user = """{"id":"usr_1","displayName":"","userName":"mariam","email":"m@example.org",
            "createdAt":"2026-01-02T03:04:05.000Z","isBanned":false,"warningCount":2,"creator":{"assignment":{"tierId":"free"}}}"""
        val server = api("/api/content/users" to """{"items":[$user,{"no":"id"}],"total":120}""", tiers)
        val found = HttpAdminPeople(server.http).people("  mariam ", "ar")
        assertTrue("GET /api/content/users?q=mariam&sort=newest&pageSize=50" in server.lines)
        assertEquals(120, found.total)
        val person = found.items.single()
        assertEquals(listOf("mariam", "مجاني", "free"), listOf(person.name, person.tier, person.tierId))
        assertNull(person.whole)
    }

    @Test fun `one person and one channel have everything`() = runTest {
        val person = """{"id":"usr_1","displayName":"Mariam","userName":null,"email":null,"createdAt":null,"isBanned":true,
            "warningCount":0,"creatorTier":{"tierId":"gone"},"ban":{"reason":"Spam"},"counts":{"videos":3,"comments":4},
            "channels":[{"id":"ch1","name":"Old city","nameLocalized":{"ar":"المدينة"},"subscribers":9}],"emailLanguage":"ar"}"""
        val channel = """{"id":"ch1","name":"Old city","handle":"oldcity","ownerId":"usr_1","isVerified":true,"isSuspended":true,
            "isPrivate":true,"subscribers":9,"views":70,"openReports":1,"stats":{"videos":5},
            "owner":{"id":"usr_1","displayName":"Mariam","email":"m@example.org"},"suspension":{"reason":"Copies"}}"""
        val people = HttpAdminPeople(api("/api/content/users/usr_1" to person, "/api/content/channels/ch1" to channel, tiers).http)
        val whole = people.person("usr_1", "ar")
        assertEquals("gone", whole.tier)
        assertEquals("Spam", whole.whole!!.banReason)
        assertEquals(listOf("المدينة"), whole.whole!!.channels.map { it.name })
        val found = people.channel("ch1", "en")
        assertEquals(AdminChannel.Owner("usr_1", "Mariam", "m@example.org"), found.owner)
        assertEquals("Copies", found.suspensionReason)
        assertEquals(5, found.videos)
    }

    @Test fun `every change is its own request`() = runTest {
        class Change(
            val action: AdminAccountAction,
            val request: String,
            val body: String,
            val choice: String? = null,
            val text: String? = null
        )
        val changes = listOf(
            Change(
                AdminAccountAction.WARN,
                "POST /api/content/users/x1/warnings",
                """{"reasonCode":"spam","locale":"ar","note":"Third time"}""",
                "spam",
                "Third time"
            ),
            Change(AdminAccountAction.TIER, "PUT /api/content/users/x1/creator-tier", """{"tierId":"pro"}""", "pro"),
            Change(AdminAccountAction.BAN, "POST /api/content/users/x1/ban", """{"reason":"Spam"}""", text = "Spam"),
            Change(AdminAccountAction.UNBAN, "POST /api/content/users/x1/unban", "{}"),
            Change(AdminAccountAction.SUSPEND, "POST /api/content/channels/x1/suspend", "{}"),
            Change(AdminAccountAction.RESTORE, "POST /api/content/channels/x1/unsuspend", "{}"),
            Change(
                AdminAccountAction.VERIFY,
                "PUT /api/channels/x1/verification",
                """{"verified":true,"kind":"scholar","reason":"Known"}""",
                "scholar",
                "Known"
            ),
            Change(
                AdminAccountAction.UNVERIFY,
                "PUT /api/channels/x1/verification",
                """{"verified":false,"reason":"Asked for it"}""",
                text = "Asked for it"
            )
        )
        assertEquals(AdminAccountAction.entries.toSet(), changes.map { it.action }.toSet())
        for (change in changes) {
            val server = api(change.request.substringAfter(' ') to "{}")
            assertEquals(AdminOutcome.DONE, HttpAdminPeople(server.http).change(change.action, "x1", change.choice, change.text, "ar"))
            assertEquals(change.request, server.lines.last())
            assertEquals(json(change.body), server.asked.last().body)
        }
        val waiting = api("/api/content/users/x1/creator-tier" to """{"status":"pending_approval","requestId":"r1"}""")
        val outcome = HttpAdminPeople(waiting.http).change(AdminAccountAction.TIER, "x1", "pro", null, "en")
        assertEquals(AdminOutcome.SENT_FOR_APPROVAL, outcome)
        val untouched = api()
        refusedWith<CoreError.NotFound> { HttpAdminPeople(untouched.http).change(AdminAccountAction.SUSPEND, "a/b", null, null, "en") }
        refusedWith<CoreError.NotFound> { HttpAdminPeople(untouched.http).person("../costs", "en") }
        assertTrue(untouched.lines.isEmpty())
    }

    // Checks and alerts.

    @Test fun `the checks have their states`() = runTest {
        val refused = 403 to "{}"
        val others = mapOf("/api/review/kids/settings" to refused, "/api/moderation/ai/config" to refused)
        suspend fun videos(mode: String, allowed: Boolean = true) =
            HttpAdminChecks(
                api("/api/review/settings" to """{"settings":{"mode":"$mode"},"allowedHere":$allowed}""", refusals = others).http
            )
                .checks().single()
        assertEquals(AdminCheck.State.OFF, videos("off").state)
        assertEquals(AdminCheck.State.RECORDING, videos("shadow").state)
        assertEquals(AdminCheck.State.NARROW, videos("enforce_nsfw").state)
        assertEquals(AdminCheck.State.ON, videos("enforce").state)
        assertEquals(AdminCheck.State.OFF, videos("enforce", allowed = false).state)

        suspend fun text(enabled: Boolean, mode: String): AdminCheck {
            val answer = "/api/moderation/ai/config" to """{"enabled":$enabled,"policies":{"S1":{"mode":"$mode"}},"canEdit":true}"""
            return HttpAdminChecks(api(answer, refusals = mapOf("/api/review/settings" to refused, others.entries.first().toPair())).http)
                .checks().single()
        }
        assertEquals(AdminCheck.State.ON, text(true, "enforce").state)
        assertEquals(listOf(AdminCheck.State.OFF, AdminCheck.State.RECORDING), text(true, "shadow").states)
        assertEquals(AdminCheck.State.OFF, text(false, "enforce").state)
        // A broken server is not "no checks".
        val broken = api(refusals = mapOf("/api/review/settings" to (500 to "")) + others)
        assertEquals(500, refusedWith<CoreError.Http> { HttpAdminChecks(broken.http).checks() }.code)
    }

    @Test fun `a check is set and read again`() = runTest {
        val server = api("/api/review/settings" to """{"settings":{"mode":"enforce_nsfw"},"allowedHere":true}""")
        val check = HttpAdminChecks(server.http).set(AdminCheck.Kind.VIDEOS, AdminCheck.State.NARROW)
        assertEquals(AdminCheck.State.NARROW, check.state)
        assertEquals(json("""{"mode":"enforce_nsfw"}"""), server.asked.first().body)
        val kids = api("/api/review/kids/settings" to """{"config":{"enabled":false}}""")
        HttpAdminChecks(kids.http).set(AdminCheck.Kind.KIDS, AdminCheck.State.OFF)
        assertEquals(json("""{"enabled":false}"""), kids.asked.first().body)
    }

    @Test fun `only the alerts the server offers are there`() = runTest {
        val server = api(
            "/api/notifications" to
                """{"email":{"reports":true,"approvals":false,"later":true},
                    "push":{"site_down":true,"approvals":false,"later":true},"items":[{"id":1}]}""",
            "/api/review/alerts/app" to """{"push":{"review_waiting":true,"review_decided":false}}"""
        )
        val alerts = HttpAdminAlerts(server.http)
        val offered = alerts.alerts(reviewsOnly = false)
        assertEquals(mapOf(AdminAlert.REPORTS to true, AdminAlert.APPROVALS to false), offered.emails)
        assertEquals(mapOf(AdminPushAlert.SITE_DOWN to true, AdminPushAlert.APPROVALS to false), offered.pushes)
        assertEquals("who may not see the costs is not asked about them", listOf("GET /api/notifications"), server.lines)
        // Whoever only reviews may not open the other route
        val reviews = AdminAlerts(emptyMap(), mapOf(AdminPushAlert.REVIEW_WAITING to true, AdminPushAlert.REVIEW_DECIDED to false))
        assertEquals(reviews, alerts.alerts(reviewsOnly = true))
        assertEquals("GET /api/review/alerts/app", server.lines.last())
    }

    @Test fun `a server without the app's alerts offers none`() = runTest {
        val server = api("/api/notifications" to """{"email":{"reports":true}}""")
        assertTrue(HttpAdminAlerts(server.http).alerts(reviewsOnly = false).pushes.isEmpty())
    }

    @Test fun `the app's alerts are switched where this person may`() = runTest {
        val server = api("/api/notifications/push" to """{"ok":true}""", "/api/review/alerts/app" to """{"ok":true}""")
        val alerts = HttpAdminAlerts(server.http)
        alerts.set(AdminPushAlert.SITE_DOWN, true, reviewsOnly = false)
        assertEquals("PUT /api/notifications/push", server.lines.last())
        assertEquals(json("""{"kind":"site_down","enabled":true}"""), server.asked.last().body)
        alerts.set(AdminPushAlert.REVIEW_WAITING, false, reviewsOnly = true)
        assertEquals("PUT /api/review/alerts/app", server.lines.last())
        assertEquals(json("""{"kind":"review_waiting","enabled":false}"""), server.asked.last().body)
    }

    /** The server replaces the list, so the kinds this app does not show have to go along. */
    @Test fun `a switch keeps the others`() = runTest {
        val costs = "/api/costs/subscriptions/me"
        val server = api(costs to """{"kinds":["budget","digest"],"locale":"en"}""", "/api/notifications/email" to """{"ok":true}""")
        val alerts = HttpAdminAlerts(server.http)
        alerts.set(AdminAlert.REPORTS, true, "ar")
        assertEquals("PUT /api/notifications/email", server.lines.last())
        assertEquals(json("""{"category":"reports","enabled":true,"locale":"ar"}"""), server.asked.last().body)
        alerts.set(AdminAlert.COST_CAPACITY, true, "en")
        assertEquals(json("""{"kinds":["budget","digest","capacity"],"locale":"en"}"""), server.asked.last().body)
        alerts.set(AdminAlert.COST_DIGEST, false, "en")
        assertEquals(json("""{"kinds":["budget"],"locale":"en"}"""), server.asked.last().body)
    }
}
