package net.alummahnow.core.bridge.admin

import java.math.BigDecimal
import java.time.Instant
import kotlinx.coroutines.test.runTest
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.admin.AdminDecision.Unsent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The queues as admin-api sends them (its routers and `packages/shared-types`), over made-up rows. */
class HttpAdminDecisionsTest {
    @get:Rule internal val api = FakeAdminApis()

    private fun FakeAdminApi.decisions() = HttpAdminDecisions(http, HttpReviewService(base, base, { "tok" }))

    private suspend fun FakeAdminApi.decide(item: AdminDecision, answer: AdminAnswer, text: String? = null, choice: String? = null) =
        decisions().decide(item, answer, text, choice)

    private fun FakeAdminApi.lastBody() = asked.last().body

    private fun json(text: String) = FakeAdminApi.json(text)

    private val group = """
        {"key":"comment:c1","item":{"type":"comment","id":"c1","title":"Send money","parentId":"v1","parentType":"video",
        "channel":{"id":"ch","name":"Debates"},"owner":{"id":"u9","name":"Prizes","isBanned":false},"found":true},
        "reportCount":3,"reasons":{"other":1,"spam":2},"firstReportedAt":"2026-12-22 09:00:00","lastReportedAt":"x",
        "latest":[{"reportId":"r1","reason":"spam","description":"Asks for money","reporter":{"id":"u2","name":null}},
        {"reportId":"r2","reason":"spam","description":null,"reporter":{"id":"u3","name":"Ali"}}],"ai":{"topScore":0.9}}
    """

    @Test fun `a report says what it is about`() = runTest {
        val page = """{"items":[$group,{"key":"broken"}],"total":70,"page":1,"pageSize":50}"""
        val list = api("/api/moderation/queue" to page).decisions().list(AdminDecision.Kind.REPORTS, "en")
        // A row that cannot be read hides none of the others.
        assertEquals(1, list.items.size)
        assertTrue(list.hasMore)
        val item = list.items.first()
        assertEquals("reports-comment-c1", item.id)
        assertEquals(listOf("Send money", "comment", "Prizes", "Debates"), listOf(item.title, item.what, item.by, item.place))
        assertEquals(listOf("reports.spam", "reports.other"), item.reasons)
        assertEquals(listOf("Asks for money"), item.evidence.map { it.text })
        assertEquals(3, item.reports)
        assertEquals("video/v1", item.sitePath)
        assertEquals(Instant.ofEpochSecond(1_797_930_000), item.since)
        assertTrue("nobody decides from a row", item.answers.isEmpty())
    }

    @Test fun `only what the server offers can be answered`() = runTest {
        val path = "/api/moderation/queue/items/comment/c1"
        val outcomes = """[{"action":"warning","available":false},{"action":"removed","available":true},
            {"action":"dismissed","available":true},{"action":"banned","available":true}]"""
        val detail = """{"group":$group,"item":{"type":"comment","id":"c1","title":"Send money"},"open":[],"outcomes":$outcomes}"""
        val server = api(path to detail, "$path/action" to """{"closed":["r1"]}""")
        val item = server.decisions().detail(AdminDecision.Kind.REPORTS, "comment-c1", "en")
        assertEquals(listOf(AdminAnswer.TAKE_DOWN, AdminAnswer.LEAVE_UP), item.answers)
        assertEquals(listOf(AdminAnswer.BAN), item.moreAnswers)
        assertEquals(AdminOutcome.DONE, server.decide(item, AdminAnswer.TAKE_DOWN))
        assertEquals("POST $path/action", server.lines.last())
        assertEquals(json("""{"action":"removed"}"""), server.lastBody())
    }

    @Test fun `a post is taken down by its deletion`() = runTest {
        val path = "/api/moderation/queue/items/post/p1"
        val outcomes = """[{"action":"deleted","available":true},{"action":"dismissed","available":true}]"""
        val server = api(path to """{"group":$group,"item":{"type":"post","id":"p1"},"outcomes":$outcomes}""", "$path/action" to "{}")
        val item = server.decisions().detail(AdminDecision.Kind.REPORTS, "post-p1", "en")
        assertEquals(listOf(AdminAnswer.TAKE_DOWN, AdminAnswer.LEAVE_UP), item.answers)
        assertTrue(item.moreAnswers.isEmpty())
        server.decide(item, AdminAnswer.TAKE_DOWN)
        assertEquals(json("""{"action":"deleted"}"""), server.lastBody())
    }

    @Test fun `what is under a takedown is not named`() = runTest {
        val detail = """{"group":$group,"item":{"type":"video","id":"v1","takenDown":true,"title":null},
            "outcomes":[{"action":"dismissed","available":true}]}"""
        val item = api("/api/moderation/queue/items/video/v1" to detail).decisions()
            .detail(AdminDecision.Kind.REPORTS, "video-v1", "en")
        assertTrue(item.isWithheld)
        assertEquals("", item.title)
        assertNull(item.sitePath)
        assertEquals(listOf(AdminAnswer.LEAVE_UP), item.answers)
    }

    @Test fun `a report somebody closed is gone`() = runTest {
        val server = api("/api/moderation/queue/items/video/v1" to """{"group":null,"item":{"type":"video","id":"v1"},"outcomes":[]}""")
        val refusal = refusedWith<AdminRefusal> { server.decisions().detail(AdminDecision.Kind.REPORTS, "video-v1", "en") }
        assertEquals("already_closed", refusal.code)
    }

    private fun signal(state: String) = """
        {"id":"s1","surface":"video_comment","subjectType":"comment","subjectId":"c1","subjectLabel":"Go away",
        "place":{"kind":"video","id":"v1","name":"Debate"},"author":{"id":"u1","name":"Omar"},"category":"harassment",
        "score":0.8,"state":"$state","canHide":true,"createdAt":"2026-12-23T10:00:00.000Z"}
    """

    @Test fun `a text is answered as it stands`() = runTest {
        val cases = listOf(
            Triple(true, false, listOf(AdminAnswer.HIDE, AdminAnswer.LEAVE_UP)),
            Triple(true, true, listOf(AdminAnswer.KEEP_HIDDEN, AdminAnswer.PUT_BACK)),
            Triple(false, false, listOf(AdminAnswer.AGREE, AdminAnswer.LEAVE_UP))
        )
        for ((canHide, hidden, answers) in cases) {
            val content = """{"text":"Go away now","hidden":$hidden,"canHide":$canHide}"""
            val item = api("/api/moderation/ai/signals/s1" to """{"signal":{},"content":$content,"item":${signal("waiting")}}""")
                .decisions().detail(AdminDecision.Kind.TEXT, "s1", "en")
            assertEquals(answers, item.answers)
            assertEquals("Go away now", item.evidence.first().text)
            assertEquals("video/v1", item.sitePath)
        }
    }

    @Test fun `a text shows the words the check marked`() = runTest {
        suspend fun evidence(fields: String, now: String): List<AdminDecision.Evidence> {
            val item = signal("waiting").trim().dropLast(1) + fields + "}"
            val content = "{\"text\":\"$now\",\"hidden\":false,\"canHide\":true}"
            return api("/api/moderation/ai/signals/s1" to "{\"signal\":{},\"content\":$content,\"item\":$item}")
                .decisions().detail(AdminDecision.Kind.TEXT, "s1", "en").evidence
        }
        val marked = ""","quote":"like you","rationale":"Why.","checkedText":"People like you""""
        assertEquals(
            listOf(AdminDecision.Evidence("People like you", quote = "like you", said = "Why.")),
            evidence(marked, "People like you")
        )
        assertEquals(
            listOf(
                AdminDecision.Evidence("People like you", quote = "like you", said = "Why.", isEarlier = true),
                AdminDecision.Evidence("I am sorry", isNow = true)
            ),
            evidence(marked, "I am sorry")
        )
        assertEquals(listOf(AdminDecision.Evidence("Only the text")), evidence("", "Only the text"))
    }

    @Test fun `a text's answer is sent as the web sends it`() = runTest {
        val cases = mapOf(
            AdminAnswer.HIDE to ("visibility" to """{"hidden":true}"""),
            AdminAnswer.LEAVE_UP to ("review" to """{"verdict":"disagree"}"""),
            AdminAnswer.AGREE to ("review" to """{"verdict":"agree"}"""),
            AdminAnswer.KEEP_HIDDEN to ("review" to """{"verdict":"agree"}"""),
            AdminAnswer.PUT_BACK to ("review" to """{"verdict":"disagree","restore":true}""")
        )
        for ((answer, sent) in cases) {
            val server = api("/api/moderation/ai/signals/s1/${sent.first}" to "{}")
            server.decide(AdminDecision(AdminDecision.Kind.TEXT, "s1", ""), answer)
            assertEquals(listOf("POST /api/moderation/ai/signals/s1/${sent.first}"), server.lines)
            assertEquals(json(sent.second), server.lastBody())
        }
    }

    @Test fun `an appeal shows what was hidden and why`() = runTest {
        val appeal = """{"id":"a1","message":"It was a joke","author":{"id":"u1","name":"Omar"},
            "createdAt":"2026-12-23T10:00:00Z","item":${signal("hidden")},"handled":null}"""
        val path = "/api/moderation/appeals"
        val server = api(path to """{"items":[$appeal],"total":1}""", "$path/a1" to appeal, "$path/a1/decision" to "{}")
        assertEquals(listOf("appeals-a1"), server.decisions().list(AdminDecision.Kind.APPEALS, "en").items.map { it.id })
        val item = server.decisions().detail(AdminDecision.Kind.APPEALS, "a1", "en")
        assertEquals(listOf("It was a joke", "Go away"), item.evidence.map { it.text })
        assertEquals(listOf(AdminAnswer.PUT_BACK, AdminAnswer.KEEP_HIDDEN), item.answers)
        server.decide(item, AdminAnswer.PUT_BACK)
        assertEquals(json("""{"outcome":"overturned"}"""), server.lastBody())
        assertEquals("a server from before appeals has none", 0, api().decisions().list(AdminDecision.Kind.APPEALS, "en").total)
    }

    private fun kids(extra: String, held: Boolean = false) = """
        {"videoId":"v1","category":"kids","state":"waiting","held":$held,"contentKey":"k1","askedAt":1797930000000,
        "reasons":[{"code":"violence","level":"high","quote":"The wolf ate","atMs":74000},{"code":"violence"},
        {"code":"violence","atMs":9500}],
        "title":"Boats","titleLocalized":{"en":"Boats","ar":"قوارب"},"channelName":"Garden",
        "categories":[{"value":"kids","label":{"en":"Kids","ar":"أطفال"},"kids":true,"retired":false},
        {"value":"family","label":{"en":"Family","ar":"الأسرة"},"kids":false,"retired":false}],$extra}
    """

    @Test fun `a kids video is decided for what was seen`() = runTest {
        val path = "/api/review/kids/v1"
        val server = api(
            path to kids(""""restricted":false,"video":{"ageRestricted":false}"""),
            "$path/decision" to "{}",
            "$path/move" to "{}",
            "$path/recheck" to "{}"
        )
        val item = server.decisions().detail(AdminDecision.Kind.KIDS, "v1", "ar")
        assertEquals("قوارب", item.title)
        assertEquals(listOf("kids.violence"), item.reasons)
        // A moment without words is a place to watch too; a reason with neither is only in the list of reasons.
        assertEquals(listOf("The wolf ate" to 74L, "" to 9L), item.evidence.map { it.text to it.seconds })
        assertEquals(setOf("kids.violence"), item.evidence.map { it.reason }.toSet())
        assertEquals(listOf(AdminChoice("family", "الأسرة")), item.choices)
        assertEquals(Instant.ofEpochSecond(1_797_930_000), item.since)
        server.decide(item, AdminAnswer.SUITABLE)
        assertEquals(json("""{"suitable":true,"contentKey":"k1"}"""), server.lastBody())
        server.decide(item, AdminAnswer.CHOOSE_OTHER, choice = "family")
        assertEquals(json("""{"category":"family"}"""), server.lastBody())
        server.decide(item, AdminAnswer.CHECK_AGAIN)
        assertEquals("POST $path/recheck", server.lines.last())
    }

    private val pictured = """"restricted":false,"video":{"ageRestricted":false,"thumbnailUrl":"https://a.example/p.jpg"}"""

    @Test fun `a kids video is watched before it is decided`() = runTest {
        val server = api(
            "/api/review/kids/v1" to kids(pictured),
            "/api/content/videos/v1" to """{"id":"v1","playUrl":"https://a.example/v1.m3u8"}"""
        )
        val decisions = server.decisions()
        val item = decisions.detail(AdminDecision.Kind.KIDS, "v1", "en")
        assertEquals("https://a.example/p.jpg", item.picture)
        assertEquals("the address is asked for when it is wanted", 1, server.lines.size)
        assertEquals(listOf("https://a.example/v1.m3u8"), decisions.video(item))
        assertEquals("GET /api/content/videos/v1", server.lines.last())
        val broken = api("/api/content/videos/v1" to """{"playUrl":"http://a.example/v1","videoUrl":null}""")
        assertTrue("only https plays", broken.decisions().video(item).isEmpty())
    }

    @Test fun `what went to child safety has no picture and no video`() = runTest {
        val server = api("/api/review/kids/v1" to kids(pictured, held = true))
        val item = server.decisions().detail(AdminDecision.Kind.KIDS, "v1", "en")
        assertTrue(item.isHeld && !item.isWithheld && item.answers.isNotEmpty())
        assertEquals(listOf(null, null), listOf(item.picture, item.videoId))
        assertTrue(server.decisions().video(item.copy(videoId = "v1")).isEmpty())
        assertEquals("nothing is asked for it", 1, server.lines.size)
    }

    @Test fun `a kids video with something in the way`() = runTest {
        suspend fun detail(extra: String) =
            api("/api/review/kids/v1" to kids(extra)).decisions().detail(AdminDecision.Kind.KIDS, "v1", "en")
        assertEquals(listOf(AdminAnswer.NOT_SUITABLE), detail(""""restricted":false,"video":{"ageRestricted":true}""").answers)
        val withheld = detail(""""restricted":true,"video":null""")
        assertTrue(withheld.isWithheld && withheld.answers.isEmpty())
        assertEquals("", withheld.title)
        assertEquals("senior", withheld.closed)
    }

    @Test fun `a request may need a second person`() = runTest {
        val request = """{"request":{"id":"t1","name":"Mariam","about":"Bread","status":"pending","createdAt":"2026-12-23T10:00:00Z",
            "userName":"mariam","tierName":"Creator","tierNameAr":"صانع محتوى","currentTierName":"Viewer"}}"""
        val path = "/api/content/tier-requests/t1"
        val pending = """{"status":"pending_approval","request":{"id":"w"}}"""
        val server = api(path to request, "$path/approve" to pending, "$path/decline" to request)
        val item = server.decisions().detail(AdminDecision.Kind.ACCESS, "t1", "ar")
        assertEquals(listOf("Mariam", "@mariam", "صانع محتوى", "Viewer"), listOf(item.title, item.by, item.proposal, item.place))
        assertEquals(AdminOutcome.SENT_FOR_APPROVAL, server.decide(item, AdminAnswer.APPROVE))
        assertEquals(AdminOutcome.DONE, server.decide(item, AdminAnswer.DECLINE, "Later"))
        assertEquals(json("""{"reason":"Later"}"""), server.lastBody())
        server.decide(item, AdminAnswer.DECLINE, "")
        assertEquals(json("""{"reason":null}"""), server.lastBody())
    }

    @Test fun `an approval names people and formats its values`() = runTest {
        val request = """
            {"id":"w1","title":{"en":"Change a price","ar":"تغيير سعر"},"status":"pending","proposedBy":"u1",
            "proposedAt":"2026-12-23T10:00:00Z","expiresAt":"2026-12-25T10:00:00Z","reason":"Agreed","version":4,"fields":[
            {"key":"price","label":{"en":"Price","ar":"السعر"},"kind":"money","before":900,"after":1250,"currency":"USD"},
            {"key":"fee","label":{"en":"Fee","ar":"الرسوم"},"kind":"bps","before":290,"after":300},
            {"key":"same","label":{"en":"Same","ar":"نفسه"},"kind":"text","before":"a","after":"a"},
            {"key":"on","label":{"en":"On"},"kind":"bool","before":false,"after":true},
            {"key":"owner","label":{"en":"Owner","ar":"المالك"},"kind":"person","before":null,"after":["u1","u7"]},
            {"key":"key","label":{"en":"Key","ar":"المفتاح"},"kind":"secret","before":"set","after":"replaced"}],
            "can":{"approve":true,"reject":true,"withdraw":false,"blocks":[]}}
        """
        val path = "/api/workflows/requests/w1"
        val names = """{"users":{"u1":{"id":"u1","name":"Huda"}},"items":{}}"""
        val server = api(path to request, "$path/reject" to "{}", "$path/approve" to "{}", "/api/names" to names)
        val item = server.decisions().detail(AdminDecision.Kind.APPROVALS, "w1", "en")
        assertEquals("Huda", item.by)
        assertEquals(listOf("Price", "Fee", "On", "Owner", "Key"), item.changes.map { it.name })
        val price = item.changes[0].after as AdminDecision.Value.Money
        assertEquals(0, price.amount.compareTo(BigDecimal("12.5")))
        assertEquals(AdminDecision.Value.Percent(0.029), item.changes[1].before)
        assertEquals(AdminDecision.Value.Flag(true), item.changes[2].after)
        assertEquals(AdminDecision.Value.None, item.changes[3].before)
        assertEquals(AdminDecision.Value.Text("Huda, …"), item.changes[3].after)
        assertEquals(AdminDecision.Value.Secret, item.changes[4].after)
        server.decide(item, AdminAnswer.DECLINE, "Too high")
        assertEquals(json("""{"version":4,"reason":"Too high"}"""), server.lastBody())
        server.decide(item, AdminAnswer.APPROVE)
        assertEquals(json("""{"version":4}"""), server.lastBody())
    }

    @Test fun `my own request says why it has no answer`() = runTest {
        val request = """{"id":"w1","title":{"en":"A"},"can":{"approve":false,"reject":false,"blocks":["own_request"]}}"""
        val item = api("/api/workflows/requests/w1" to request).decisions().detail(AdminDecision.Kind.APPROVALS, "w1", "en")
        assertTrue(item.answers.isEmpty())
        assertEquals("own_request", item.closed)
    }

    @Test fun `a reply whose email failed does not count`() = runTest {
        val thread = """{"message":{"id":"m1","status":"open","topic":"account","name":"Khalid",
            "message":"Hello\nI cannot sign in","created_at":"2026-12-23T10:00:00Z"},"notes":[{"kind":"note","body":"Seen"}]}"""
        val path = "/api/contact/messages/m1"
        val failing = api(path to thread, "$path/reply" to """{"note":{"email_status":"failed"}}""")
        val item = failing.decisions().detail(AdminDecision.Kind.MESSAGES, "m1", "en")
        assertEquals("Hello", item.title)
        assertEquals(2, item.evidence.size)
        assertEquals("reply_not_sent", refusedWith<AdminRefusal> { failing.decide(item, AdminAnswer.REPLY, "Hi") }.code)
        val sending = api(path to "{}", "$path/reply" to """{"note":{"email_status":"queued"}}""")
        assertEquals(AdminOutcome.DONE, sending.decide(item, AdminAnswer.REPLY, "Hi"))
        assertEquals(json("""{"body":"Hi"}"""), sending.lastBody())
        sending.decide(item, AdminAnswer.SPAM)
        assertEquals("PATCH $path", sending.lines.last())
        assertEquals(json("""{"status":"spam"}"""), sending.lastBody())
    }

    @Test fun `every email of a message that failed is sent again`() = runTest {
        fun thread(status: String) = """{"message":{"id":"m1","status":"$status","message":"Hello",
            "notify_status":"failed","ack_status":"sent"},"notes":[{"id":"n1","kind":"reply","body":"Hi","email_status":"failed"},
            {"id":"n2","kind":"reply","body":"Hi","email_status":"sent"},
            {"id":"n3","kind":"note","body":"Seen","email_status":null}]}"""
        val path = "/api/contact/messages/m1"
        val queue = """{"items":[{"id":"m1","excerpt":"Hello","sendFailed":true},{"id":"m2","sendFailed":false}],"total":2}"""
        val server = api(path to thread("replied"), "/api/contact/queue" to queue, "$path/retry" to "{}")
        assertEquals(listOf(true, false), server.decisions().list(AdminDecision.Kind.MESSAGES, "en").items.map { it.isUnsent })
        val item = server.decisions().detail(AdminDecision.Kind.MESSAGES, "m1", "en")
        assertEquals(listOf(Unsent(Unsent.Email.REPLY, "n1"), Unsent(Unsent.Email.NOTIFY)), item.unsent)
        // Answered already; what is left is to send it again or to let it be.
        assertEquals(listOf(AdminAnswer.CLOSE), item.answers)
        server.decide(item, AdminAnswer.SEND_AGAIN)
        assertEquals(listOf("POST $path/retry", "POST $path/retry"), server.lines.takeLast(2))
        assertEquals(json("""{"kind":"notify"}"""), server.lastBody())
        // Closed, it is settled.
        val closed = api(path to thread("closed")).decisions().detail(AdminDecision.Kind.MESSAGES, "m1", "en")
        assertEquals(Triple(false, emptyList<AdminAnswer>(), "decided"), Triple(closed.isUnsent, closed.answers, closed.closed))
    }

    @Test fun `a category counts only when its video was changed`() = runTest {
        val suggestion = """{"videoId":"v1","category":"food","confidence":0.6,"updatedAt":1797930000000,
            "video":{"title":"Bread","thumbnailUrl":"https://img.example/a.jpg","channelName":"Kitchen"}}"""
        val server = api(
            "/api/category-suggestions" to """{"items":[$suggestion],"total":1,"canEdit":true}""",
            "/api/video-categories" to """{"categories":[{"value":"food","label":{"en":"Food","ar":"الطعام"}},
                {"value":"old","label":{"en":"Old"},"retired":true}]}""",
            "/api/category-suggestions/accept" to """{"results":[{"videoId":"v1","ok":false,"error":"video_missing"}]}""",
            "/api/category-suggestions/set" to """{"results":[{"videoId":"v1","ok":true}]}"""
        )
        val item = server.decisions().list(AdminDecision.Kind.CATEGORIES, "ar").items.single()
        assertEquals("الطعام", item.proposal)
        assertEquals(listOf("food"), item.choices.map { it.id })
        assertEquals(listOf(AdminAnswer.ACCEPT, AdminAnswer.CHOOSE_OTHER), item.answers)
        assertEquals("conflict", refusedWith<AdminRefusal> { server.decide(item, AdminAnswer.ACCEPT) }.code)
        assertEquals(AdminOutcome.DONE, server.decide(item, AdminAnswer.CHOOSE_OTHER, choice = "food"))
        assertEquals(json("""{"videoIds":["v1"],"category":"food"}"""), server.lastBody())
    }

    @Test fun `the server's own reason is kept`() = runTest {
        val item = AdminDecision(AdminDecision.Kind.KIDS, "v1", "", seen = "k")
        val path = "/api/review/kids/v1/decision"
        val refusals = mapOf(
            "kids_changed_since" to (409 to FakeAdminApi.refusal("kids_changed_since")),
            "conflict" to (409 to """{"success":false,"error":"conflict"}"""),
            "passkey_required" to (403 to """{"success":false,"code":"passkey_required"}""")
        )
        for ((code, answer) in refusals) {
            val server = api(refusals = mapOf(path to answer))
            assertEquals(code, refusedWith<AdminRefusal> { server.decide(item, AdminAnswer.SUITABLE) }.code)
        }
        // A step-up answer is a 401 as well: it must not sign the person out.
        val old = api(refusals = mapOf(path to (401 to FakeAdminApi.refusal("step_up_required"))))
        refusedWith<ReviewError.StepUpRequired> { old.decide(item, AdminAnswer.SUITABLE) }
    }

    @Test fun `no ID reaches another route`() = runTest {
        for (id in listOf("", "..", "a/b", "a?b", "a#b", "a\\b")) {
            val server = api()
            refusedWith<CoreError.NotFound> { server.decisions().detail(AdminDecision.Kind.TEXT, id, "en") }
            assertTrue(server.lines.isEmpty())
        }
    }

    @Test fun `a link names a kind and a plain ID`() {
        assertEquals(AdminDecision.Kind.REPORTS to "live_chat-m-1", AdminDecision.parse("reports-live_chat-m-1"))
        for (bad in listOf("reports", "reports-", "nothing-1", "kids-../me", "kids-a b")) assertNull(AdminDecision.parse(bad))
    }
}
