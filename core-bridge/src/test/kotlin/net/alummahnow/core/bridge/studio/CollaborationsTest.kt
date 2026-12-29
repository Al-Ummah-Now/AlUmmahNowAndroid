package net.alummahnow.core.bridge.studio

import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import net.alummahnow.core.AunException
import net.alummahnow.core.PathCall
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.core.CoreCollaborationsRepository
import net.alummahnow.core.bridge.studio.core.CoreStudioRepository
import net.alummahnow.core.bridge.studio.core.inviteAfterUpload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The collaboration routes of api-videos, with answers in the server's own shape (collaborations-*.spec.ts). */
class CollaborationsTest {
    private val calls = mutableListOf<PathCall>()

    @Before fun quiet() {
        AunLog.enabled = false
    }

    private fun repo(answer: (PathCall) -> String) = CoreCollaborationsRepository(
        CoreStudioRepository(client = { error("unused") }, executePath = {
            calls += it
            answer(it)
        })
    )

    private val sent get() = calls.map { "${it.method} ${it.pathTemplate}" }

    private fun channel(id: String) =
        """{"id":"$id","name":"Name $id","nameLocalized":{"en":"Name $id","ar":"قناة $id"},"handle":"$id"}"""

    private fun row(id: String, state: String, more: String = "") =
        """{"id":"i-$id","channel":${channel(id)},"state":"$state","analytics":false,"invitedAt":"2026-12-28T10:00:00.000Z"$more}"""

    private fun saved(vararg rows: String, revision: String = "r1", refused: String = "[]") =
        """{"success":true,"data":{"revision":"$revision","limit":10,"collaborators":[${rows.joinToString(",")}],"refused":$refused}}"""

    @Test
    fun `the list of a video keeps the owner's order, the link of a waiting one and the closed ones`() = runTest {
        val waiting = ""","expiresAt":"2027-01-11T10:00:00.000Z","link":"https://videos.example.org/studio/collaborations/i-b""""
        val found = repo { saved(row("b", "waiting", waiting), row("c", "accepted"), row("d", "expired"), row("e", "paused")) }
            .collaborators("v1", "a")
        assertEquals(listOf("GET /api/videos/{id}/collaborators"), sent)
        assertEquals("v1", calls.single().pathParams["id"])
        assertEquals("a", calls.single().headers["channelId"])
        assertEquals(listOf("b", "c", "d", "e"), found.channels.map { it.channel.id })
        assertEquals(
            listOf(CollaborationState.WAITING, CollaborationState.ACCEPTED, CollaborationState.EXPIRED, CollaborationState.UNKNOWN),
            found.channels.map { it.state }
        )
        assertEquals("https://videos.example.org/studio/collaborations/i-b", found.channels[0].link)
        assertNull(found.channels[1].link)
        assertEquals("قناة b", found.channels[0].channel.label("ar"))
        assertEquals(10, found.limit)
    }

    @Test
    fun `a video nobody was invited to has an empty revision, not a broken answer`() = runTest {
        val found = repo { """{"success":true,"data":{"revision":"","limit":10,"collaborators":[]}}""" }.collaborators("v1", "a")
        assertEquals(Collaborators("", 10, emptyList()), found)
    }

    @Test
    fun `a save sends the whole list in order and says who could not be invited`() = runTest {
        val answer = repo { saved(row("c", "waiting"), revision = "r2", refused = """[{"channelId":"b","code":"cannot_invite"}]""") }
            .save("v1", "a", "r1", listOf(CollaboratorChoice("c", analytics = true), CollaboratorChoice("b")))
        assertEquals(listOf("PUT /api/videos/{id}/collaborators"), sent)
        assertEquals(
            """{"revision":"r1","collaborators":[{"channelId":"c","analytics":true},{"channelId":"b","analytics":false}]}""",
            calls.single().bodyJson
        )
        assertEquals("r2" to setOf("b"), answer.collaborators.revision to answer.refused)
    }

    private val item = """{"kind":"video","id":"v1","title":"Video v1","titleLocalized":{"en":"Video v1","ar":"مرئي ١"},
        "thumbnailUrl":"https://img.example/t.jpg","duration":600,"isShort":false,"visibility":"private","scheduledFor":"2027-01-02T10:00:00.000Z"}"""

    private fun one(state: String, more: String = "") =
        """{"id":"i1","state":"$state","channel":${channel("b")},"ownerChannel":${channel("a")},"canAnswer":true,
        "invitedAt":"2026-12-28T10:00:00.000Z"$more}"""

    @Test
    fun `a channel's invitations come in pages with what still waits`() = runTest {
        val page = repo {
            val row = one("waiting", ""","expiresAt":"2027-01-11T10:00:00.000Z","item":$item""")
            """{"success":true,"data":{"items":[$row],"cursor":"next","waiting":3}}"""
        }.list("b", CollaborationsView.INVITATIONS)
        assertEquals(listOf("GET /api/channels/{id}/collaborations"), sent)
        assertEquals("invitations", calls.single().query["view"])
        assertEquals("next" to 3, page.cursor to page.waiting)
        val invitation = page.items.single()
        assertTrue(invitation.canAnswer)
        assertEquals("مرئي ١", invitation.item?.localizedTitle("ar"))
        assertEquals(600.0, invitation.item?.durationSeconds ?: 0.0, 0.0)
        assertEquals("2027-01-02T10:00:00.000Z", invitation.item?.scheduledFor)
        assertFalse(invitation.item!!.isRecording)
    }

    @Test
    fun `the last page has a null cursor, and a video held by review is not in its invitation`() = runTest {
        val page = repo { """{"success":true,"data":{"items":[${one("waiting")}],"cursor":null,"waiting":1}}""" }
            .list("b", CollaborationsView.JOINED, "next")
        assertEquals("next", calls.single().query["cursor"])
        assertNull(page.cursor)
        assertNull(page.items.single().item)
    }

    @Test
    fun `each answer goes to its own route and brings the new state`() = runTest {
        val repo = repo { """{"success":true,"data":${one("accepted")}}""" }
        assertEquals(CollaborationState.ACCEPTED, repo.accept("i1").state)
        repo.decline("i1", refuseChannel = true)
        repo.leave("i1")
        repo.collaboration("i1")
        assertEquals(
            listOf(
                "POST /api/collaborations/{id}/accept",
                "POST /api/collaborations/{id}/decline",
                "POST /api/collaborations/{id}/withdraw",
                "GET /api/collaborations/{id}"
            ),
            sent
        )
        assertEquals("""{"refuseChannel":true}""", calls[1].bodyJson)
    }

    @Test
    fun `a preview has its stream and captions, and none while the video is processed`() = runTest {
        val ready = """{"success":true,"data":{"id":"v1","playUrl":"https://media.example/v1/master.m3u8","duration":61,"delivery":"r2",
            "sources":[{"provider":"r2","src":"https://media.example/v1/master.m3u8"}],"captions":[
            {"language":"en","label":"English","labelLocalized":{"en":"English","ar":"الإنجليزية"},"isDefault":true,
            "url":"/api/collaborations/i1/preview/captions/en"}]}}"""
        val preview = repo { ready }.preview("i1")
        assertEquals("https://media.example/v1/master.m3u8", preview.playUrl)
        assertEquals(61.0, preview.durationSeconds ?: 0.0, 0.0)
        assertEquals(listOf("en" to true), preview.captions.map { it.language to it.isDefault })
        assertNull(repo { """{"success":true,"data":{"id":"v1","sources":[],"captions":[]}}""" }.preview("i1").playUrl)
    }

    @Test
    fun `a caption track is the server's plain WebVTT`() = runTest {
        val track = "WEBVTT\n\n00:00.000 --> 00:02.000\nBismillah\n"
        assertEquals(track, repo { track }.captions("i1", "en"))
        assertEquals(mapOf("id" to "i1", "language" to "en"), calls.single().pathParams)
    }

    private val numbers = """{"success":true,"data":{"videoId":"v1","title":"Video v1","titleLocalized":{"en":"Video v1","ar":"مرئي ١"},
        "duration":600,"dateCreated":"2026-11-01T10:00:00.000Z","views":5000,"likes":90,"comments":12,"watchTime":5400,
        "avgViewDuration":182.5,"rangeViews":320,"rangeLikes":9,"rangeComments":2,"recentMetrics":[
        {"date":"2026-12-28","views":20,"likes":1,"comments":0,"watchTime":400},{"date":"2026-12-27","views":300,"likes":8,"comments":2,"watchTime":5000}],
        "traffic":{"totalViews":320,"sources":{"search":200,"unknown":120},"surfaces":{"web":300,"other":20},
        "devices":{"phone":310,"other":10},"countries":{"EG":200,"SA":120},"languages":{"ar":320}},
        "retention":{"starts":60,"points":[{"bucket":0,"share":1},{"bucket":10,"share":0.45}]},"totalsUpdatedAt":"2026-12-28T10:00:00.000Z"}}"""

    @Test
    fun `shared analytics are the numbers of the period asked for, and the views since the beginning`() = runTest {
        val found = repo { numbers }.analytics("i1", AnalyticsRange.LAST_7)
        assertEquals(listOf("GET /api/collaborations/{id}/analytics"), sent)
        assertEquals("i1", calls.single().pathParams["id"])
        val query = calls.single().query
        assertEquals(setOf("dateFrom", "dateTo", "tz"), query.keys)
        assertEquals(LocalDate.parse(query["dateTo"]), LocalDate.parse(query["dateFrom"]).plusDays(6))
        assertEquals("مرئي ١", found.localizedTitle("ar"))
        assertEquals(listOf(320L, 9L, 2L, 5400L, 5000L), found.run { listOf(views, likes, comments, watchSeconds, lifetimeViews) })
        assertEquals(182.5, found.averageViewSeconds, 0.0)
        assertEquals("oldest day first", listOf(300L, 20L), found.daily.map { it.views })
        assertEquals(listOf("search", "unknown"), found.audience.sourceRows().map { it.key })
        assertEquals(listOf("web" to 300L, "other" to 20L), found.audience.folded(found.surfaces).map { it.key to it.views })
        assertEquals(mapOf("ar" to 320L), found.languages)
        assertEquals(listOf(RetentionPoint(0, 1.0), RetentionPoint(10, 0.45)), found.retention)
        assertEquals("2026-12-28T10:00:00.000Z", found.countedAt)
    }

    @Test
    fun `too few starts give no retention, and an unshared video is refused`() = runTest {
        val few = numbers.replace(Regex(""""points":\[.*?]"""), """"points":null""").replace("\"2026-12-28T10:00:00.000Z\"", "null")
        val found = repo { few }.analytics("i1", AnalyticsRange.LAST_28)
        assertNull(found.retention)
        assertNull(found.countedAt)
        val refused = runCatching { repo { throw AunException.Forbidden("forbidden", "x") }.analytics("i1", AnalyticsRange.LAST_28) }
        assertEquals(CollaborationRefusal.FORBIDDEN, (refused.exceptionOrNull() as StudioError.CollaborationRefused).reason)
        val broken = runCatching { repo { """{"success":true,"data":{}}""" }.analytics("i1", AnalyticsRange.LAST_28) }
        assertTrue(broken.exceptionOrNull() is CoreError.Decode)
    }

    @Test
    fun `the numbers are offered for a joined video that shares them, to who may see them`() = runTest {
        suspend fun offered(state: String, more: String) = repo { """{"success":true,"data":${one(state, more)}}""" }
            .collaboration("i1").showsAnalytics
        val video = ""","item":$item"""
        assertTrue(offered("accepted", """$video,"analytics":true"""))
        assertFalse(offered("accepted", """$video,"analytics":false"""))
        assertFalse("a server without the field", offered("accepted", video))
        assertFalse(offered("waiting", """$video,"analytics":true"""))
        val recording = item.replace("\"kind\":\"video\"", "\"kind\":\"stream\"")
        assertFalse(offered("accepted", ""","item":$recording,"analytics":true"""))
        assertFalse(Collaboration("i", CollaborationState.ACCEPTED, someone, someone, analytics = true).showsAnalytics)
    }

    private val someone = CollaborationChannel("b", "Name b")

    @Test
    fun `settings are read whole and only what changed is saved`() = runTest {
        val answer = """{"success":true,"data":{"showInTabs":true,"whoCanInvite":"subscribed",
            "refusedChannels":[${channel("a")}],"refusedCursor":null}}"""
        val repo = repo { answer }
        val settings = repo.settings("b")
        assertEquals(CollaborationAudience.SUBSCRIBED to listOf("a"), settings.whoCanInvite to settings.refusedChannels.map { it.id })
        repo.saveSettings("b", CollaborationSettingsEdit(whoCanInvite = CollaborationAudience.NOBODY))
        repo.saveSettings("b", CollaborationSettingsEdit(showInTabs = false, allowChannels = listOf("a")))
        assertEquals("""{"whoCanInvite":"nobody"}""", calls[1].bodyJson)
        assertEquals("""{"showInTabs":false,"allowChannels":["a"]}""", calls[2].bodyJson)
    }

    @Test
    fun `the channel search takes a handle and keeps its order`() = runTest {
        val found = repo {
            """{"success":true,"data":[{"type":"channel","id":"b","text":"Name b","handle":"b","thumbnailUrl":"https://img.example/b.jpg"},
            {"type":"channel","text":"no id"},{"type":"channel","id":"c","text":"Name c"}]}"""
        }.search(" @nam ")
        assertEquals("nam", calls.single().query["q"])
        assertEquals("channel", calls.single().query["types"])
        assertEquals(listOf("b" to "Name b", "c" to "Name c"), found.map { it.id to it.name })
    }

    @Test
    fun `every refusal keeps its reason, and the feature being off is none`() = runTest {
        suspend fun reason(e: AunException) =
            (runCatching { repo { throw e }.accept("i1") }.exceptionOrNull() as? StudioError.CollaborationRefused)?.reason
        assertEquals(CollaborationRefusal.CHANGED_ELSEWHERE, reason(AunException.Conflict("changed_elsewhere", "x")))
        assertEquals(CollaborationRefusal.COLLABORATOR_LIMIT, reason(AunException.Conflict("collaborator_limit", "x")))
        assertEquals(CollaborationRefusal.INVITATION_CLOSED, reason(AunException.Conflict("invitation_closed", "x")))
        assertEquals(CollaborationRefusal.ACCEPT_AFTER_LIVE, reason(AunException.Conflict("accept_after_live", "x")))
        assertEquals(CollaborationRefusal.ITEM_NOT_READY, reason(AunException.Conflict("item_not_ready", "x")))
        assertEquals(CollaborationRefusal.CHANNEL_MOVING, reason(AunException.Conflict("channel_moving", "x")))
        assertEquals(CollaborationRefusal.FORBIDDEN, reason(AunException.Forbidden("forbidden", "x")))
        assertEquals(CollaborationRefusal.NOT_FOUND, reason(AunException.NotFound("not_found", "x")))
        assertEquals(CollaborationRefusal.UNAVAILABLE, reason(AunException.Http(503u, "service_unavailable", "x")))
        val off = runCatching { repo { throw AunException.NotFound("feature_off", "x") }.collaborators("v1", "a") }.exceptionOrNull()
        assertTrue("$off", off is StudioError.FeatureOff)
    }

    @Test
    fun `after an upload the chosen channels are added to the ones already there`() = runTest {
        val repo = repo { if (it.method == "GET") saved(row("b", "accepted"), row("d", "declined")) else saved() }
        repo.inviteAfterUpload("v1", "a", listOf(CollaboratorChoice("b"), CollaboratorChoice("c", analytics = true)))
        assertEquals(
            """{"revision":"r1","collaborators":[{"channelId":"b","analytics":false},{"channelId":"c","analytics":true}]}""",
            calls.last().bodyJson
        )
        calls.clear()
        repo.inviteAfterUpload("v1", "a", listOf(CollaboratorChoice("b")))
        assertEquals("a second run changes nothing", listOf("GET /api/videos/{id}/collaborators"), sent)
    }

    @Test
    fun `an upload ends with a refusal that stays, and tries again after one that passes`() = runTest {
        val chosen = listOf(CollaboratorChoice("b"))
        suspend fun ends(e: AunException) = runCatching { repo { throw e }.inviteAfterUpload("v1", "a", chosen) }.exceptionOrNull()
        assertNull(ends(AunException.NotFound("feature_off", "x")))
        assertNull(ends(AunException.Forbidden("forbidden", "x")))
        assertNull(ends(AunException.Conflict("collaborator_limit", "x")))
        assertTrue(ends(AunException.Conflict("changed_elsewhere", "x")) is StudioError.CollaborationRefused)
        assertTrue(ends(AunException.Http(503u, "service_unavailable", "x")) is StudioError.CollaborationRefused)
    }

    @Test
    fun `an answer without its list or settings is an error, never an empty one`() = runTest {
        val empty = """{"success":true,"data":{}}"""
        assertTrue(runCatching { repo { empty }.collaborators("v1", "a") }.exceptionOrNull() is CoreError.Decode)
        assertTrue(runCatching { repo { empty }.settings("b") }.exceptionOrNull() is CoreError.Decode)
        assertTrue(runCatching { repo { empty }.accept("i1") }.exceptionOrNull() is CoreError.Decode)
    }
}
