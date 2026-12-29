package net.alummahnow.core.bridge

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import net.alummahnow.core.bridge.catalog.DiscoveryQuery
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.live.HttpLiveRepository
import net.alummahnow.core.bridge.live.LiveStatus
import net.alummahnow.core.bridge.model.VideoCredit
import net.alummahnow.core.bridge.model.credit
import net.alummahnow.core.bridge.notifications.HttpNotificationsRepository
import net.alummahnow.core.bridge.notifications.NotificationSettings
import net.alummahnow.core.bridge.safety.ViewerBlockStore
import net.alummahnow.core.bridge.viewer.CommentAuthorRole
import net.alummahnow.core.bridge.viewer.CommentSort
import net.alummahnow.core.bridge.viewer.CoreViewerRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The channels credited on a video, on each answer that shows one, as api-videos sends them (credits.spec.ts). */
class VideoCreditTest {
    private val server = MockWebServer()
    private lateinit var repo: TemporaryCatalogRepository

    private val names = """[
        {"id":"c","name":"Name c","nameLocalized":{"en":"Name c","ar":"قناة c"},"handle":"c","isVerified":false},
        {"id":"b","name":"Name b","nameLocalized":{"en":"Name b","ar":"قناة b"},"handle":"b","avatarUrl":"https://img.example/b.jpg","isVerified":true}]"""

    private fun video(id: String, more: String = "") =
        """{"id":"$id","title":"Video $id","channelId":"a","channelName":"Name a","channelNameLocalized":{"en":"Name a","ar":"قناة a"}$more}"""

    private val credited get() = video("v1", ""","collaborators":$names""")

    @Before fun setUp() {
        AunLog.enabled = false
        server.start()
        repo = TemporaryCatalogRepository(server.url("/").toString())
    }

    @After fun tearDown() = server.close()

    private fun answer(body: String) = server.enqueue(MockResponse(body = body))
    private fun VideoCredit?.names() = this?.channels?.map { it.name }

    @Test fun `a video names its owner first, then the others in the owner's order, in the viewer's language`() = runTest {
        answer(
            video(
                "v1",
                ""","collaborators":[
                {"id":"c","name":"Name c","nameLocalized":{"en":"Name c","ar":"قناة c"},"handle":"c","isVerified":false,"subscriberCount":0,"isSubscribed":false},
                {"id":"b","name":"Name b","nameLocalized":{"en":"Name b","ar":"قناة b"},"handle":"b","isVerified":true,"subscriberCount":7,"isSubscribed":true}]"""
            )
        )
        val summary = repo.video("v1").summary
        assertEquals(listOf("Name a", "Name c", "Name b"), summary.credit("en").names())
        assertEquals(listOf("قناة a", "قناة c", "قناة b"), summary.credit("ar").names())
        val others = summary.credit("en")!!.channels.drop(1)
        assertEquals(listOf(0L to false, 7L to true), others.map { it.subscriberCount to it.isSubscribed })
        assertEquals(listOf(false, true), others.map { it.isVerified })
        assertFalse(summary.credit("en")!!.madeForKids)
    }

    @Test fun `a video made for kids says so on its credit`() = runTest {
        answer(video("v1", ""","madeForKids":true,"collaborators":$names"""))
        assertTrue(repo.video("v1").summary.credit("en")!!.madeForKids)
    }

    @Test fun `a Short made for kids says so in the Shorts list too`() = runTest {
        fun short(id: String, more: String = "") =
            """{"id":"$id","format":"short","title":"$id","channelId":"a","channelName":"Name a","collaborators":$names$more}"""
        answer("""{"items":[${short("s1", ""","madeForKids":true""")},${short("s2")}],"next":null}""")
        assertEquals(listOf(true, false), repo.publicShorts(null).videos.map { it.credit("en")!!.madeForKids })
    }

    @Test fun `the Home section of credited videos is read with its recordings and the server's words for it`() = runTest {
        server.dispatcher = object : mockwebserver3.Dispatcher() {
            override fun dispatch(request: mockwebserver3.RecordedRequest) = MockResponse(
                body = when {
                    request.url.encodedPath.endsWith("/tabs") -> tabs()
                    request.url.encodedPath.endsWith("/populated") ->
                        """{"success":true,"result":{"sections":[
                        {"id":"s1","channelId":"b","type":"collaborations","title":"Collaborations","titleLocalized":
                        {"en":"Collaborations","ar":"التعاونات"},"populatedContent":{"videos":[$credited],"streams":[
                        {"id":"l1","title":"Stream","status":"ended","channelId":"a","channelName":"Name a","collaborators":$names,
                        "actualStartTime":"2026-12-20T10:00:00.000Z","actualEndTime":"2026-12-20T11:00:00.000Z"}]}}]}}"""
                    else -> """{"id":"b","name":"Name b"}"""
                }
            )
        }
        val section = repo.publicChannel("b").sections.single()
        assertEquals("collaborations" to "التعاونات", section.type to section.titleLocalized["ar"])
        assertEquals(listOf("v1"), section.populatedContent!!.videos.map { it.id })
        val recording = section.populatedContent!!.streams.single()
        assertEquals(LiveStatus.ENDED to "2026-12-20T11:00:00Z", recording.status to recording.endedAt.toString())
        assertEquals(listOf("Name a", "Name c", "Name b"), recording.credit("en").names())
    }

    @Test fun `without the field, a video has one channel and nothing else changes`() = runTest {
        answer(video("v1"))
        answer(video("v1", ""","collaborators":null"""))
        answer(video("v1", ""","collaborators":[]"""))
        val plain = repo.video("v1").summary
        assertNull(plain.credit("en"))
        assertEquals(plain, repo.video("v1").summary)
        assertEquals(plain, repo.video("v1").summary)
    }

    @Test fun `a name that cannot be read does not take the video with it`() = runTest {
        answer(video("v1", ""","collaborators":[{"name":"no id"},{"id":"b","name":"Name b","isVerified":false}]"""))
        assertEquals(listOf("Name a", "Name b"), repo.video("v1").summary.credit("en").names())
    }

    @Test fun `lists carry the names on the video that has them only`() = runTest {
        answer("""{"cursor":"","limit":24,"data":[$credited,${video("v2")}]}""")
        val rows = repo.publicChannelContent("b", "videos", null).items
        assertEquals(listOf(listOf("قناة a", "قناة c", "قناة b"), null), rows.map { it.credit("ar").names() })

        val hits = """[{"type":"video","id":"v1","video":$credited},{"type":"video","id":"v2","video":${video("v2")}}]"""
        answer("""{"results":$hits,"nextCursor":null}""")
        val found = repo.discoverySearch(DiscoveryQuery("Video")).results.mapNotNull { it.video }
        assertEquals(listOf(listOf("Name a", "Name c", "Name b"), null), found.map { it.credit("en").names() })
    }

    @Test fun `home rows carry the names`() = runTest {
        answer(
            """{"success":true,"data":{"rails":[{"key":"trending","rail":"trending","info":{"label":"trending_today"},
            "data":[$credited,${video("v2")}]}]}}"""
        )
        val videos = repo.rankedHomeRails("en").single().videos
        assertEquals(listOf(listOf("Name a", "Name c", "Name b"), null), videos.map { it.credit("en").names() })
    }

    @Test fun `a recording carries the names`() = runTest {
        fun stream(id: String, more: String = "") =
            """{"id":"$id","channelId":"a","channelName":"Name a","title":"Stream","status":"ended","vodUrl":"https://x.example/v.m3u8"$more}"""
        answer("""{"success":true,"result":{"data":[${stream("s1", ""","collaborators":$names""")},${stream("s2")}],"cursor":null}}""")
        val streams = HttpLiveRepository(server.url("/").toString()) { 0L }.channelStreams("b", LiveStatus.ENDED).streams
        assertEquals(listOf(listOf("Name a", "Name c", "Name b"), null), streams.map { it.credit("en").names() })
    }

    @Test fun `watch history and the saved lists carry the names`() = runTest {
        val viewer = CoreViewerRepository(client = { error("no client in tests") }, executePath = { call ->
            if (call.pathTemplate == "/api/watch-history") {
                """{"entries":[{"id":"viewer:v1","videoId":"v1","videoTitle":"Video v1","channelId":"a","channelName":"Name a",
                "collaborators":$names},{"id":"viewer:v2","videoId":"v2","videoTitle":"Video v2","channelId":"a","channelName":"Name a"}],
                "hasMore":false,"total":2}"""
            } else {
                """{"success":true,"result":{"items":[$credited,${video("v2")}],"nextCursor":null}}"""
            }
        })
        for (page in listOf(viewer.history(null), viewer.liked(null), viewer.watchLater(null))) {
            assertEquals(listOf(listOf("Name a", "Name c", "Name b"), null), page.items.map { it.credit("en").names() })
        }
    }

    private fun tabs(more: String = "") = """{"defaultTab":"home","counts":{"videos":0,"shorts":0,"live":0,"playlists":0,"community":0}$more,
        "tabs":[{"id":"home","name":"Home","visible":true,"position":0},{"id":"videos","name":"Videos","visible":true,"position":1},
        {"id":"shorts","name":"Shorts","visible":true,"position":2},{"id":"playlists","name":"Playlists","visible":true,"position":3}]}"""

    private suspend fun shownTabs(tabs: String): List<String> {
        server.dispatcher = object : mockwebserver3.Dispatcher() {
            override fun dispatch(request: mockwebserver3.RecordedRequest) = MockResponse(
                body = when {
                    request.url.encodedPath.endsWith("/tabs") -> tabs
                    request.url.encodedPath.endsWith("/populated") -> """{"success":true,"result":{"sections":[]}}"""
                    else -> """{"id":"b","name":"Name b"}"""
                }
            )
        }
        return repo.publicChannel("b").tabs.map { it.id }
    }

    @Test fun `a tab with nothing of its own shows while it holds credited videos`() = runTest {
        assertEquals(
            listOf("home", "videos", "shorts"),
            shownTabs(tabs(""","hasCollaborations":{"videos":true,"shorts":true,"live":false}"""))
        )
        assertEquals(
            listOf("home", "videos"),
            shownTabs(tabs(""","hasCollaborations":{"videos":true,"shorts":false,"live":false}"""))
        )
        assertEquals("a server without the field", listOf("home", "videos"), shownTabs(tabs()))
    }

    @Test fun `a comment of one of the video's channels has its role, everyone else has none`() = runTest {
        fun comment(id: String, role: String? = null) =
            """{"id":"$id","text":"$id","author":{"userId":"u-$id"}${role?.let { ""","authorRole":"$it"""" }.orEmpty()}}"""
        val viewer = CoreViewerRepository(client = { error("no client in tests") }, executePath = {
            """{"success":true,"result":{"total":4,"nextCursor":null,"comments":[
            ${comment("one", "creator")},${comment("two", "collaborator")},${comment("three")},${comment("four", "sponsor")}]}}"""
        })
        assertEquals(
            listOf(CommentAuthorRole.CREATOR, CommentAuthorRole.COLLABORATOR, null, null),
            viewer.comments("v1", CommentSort.TOP, null).comments.map { it.authorRole }
        )
    }

    @Test fun `a video is hidden when the viewer blocked any of its channels`() = runTest {
        answer("""{"cursor":"","limit":24,"data":[$credited,${video("v2")}]}""")
        val videos = repo.publicChannelContent("a", "videos", null).items.map { it.id }
        assertEquals(listOf("v1", "v2"), videos)
        answer(credited)
        answer(video("v2"))
        val both = listOf(repo.video("v1").summary, repo.video("v2").summary)
        val blocks = ViewerBlockStore()
        assertEquals(both, blocks.filterVideos(both))
        blocks.blockChannel("b", "Name b")
        assertEquals(listOf("v2"), blocks.filterVideos(both).map { it.id })
        blocks.unblockChannel("b", "Name b")
        blocks.blockChannel("a", "Name a")
        assertEquals(emptyList<String>(), blocks.filterVideos(both).map { it.id })
    }

    @Test fun `the notification choice is there only while the server lists it, and is saved alone`() = runTest {
        val notifications = HttpNotificationsRepository(server.url("/").toString(), accessToken = { "tok_test" })
        answer(
            """{"success":true,"result":{"settings":{"comments":false},"categories":["comments","collaborations"]}}"""
        )
        answer(
            """{"success":true,"result":{"settings":{"comments":false,"collaborations":false},"categories":["collaborations"]}}"""
        )
        answer("""{"success":true,"result":{"settings":{},"categories":["comments","subscriptions"]}}""")
        val settings = notifications.settings()
        assertTrue(settings.offers(NotificationSettings.COLLABORATIONS) && settings.isOn(NotificationSettings.COLLABORATIONS))
        assertFalse(settings.isOn("comments"))
        assertFalse(notifications.setCategory(NotificationSettings.COLLABORATIONS, false).isOn(NotificationSettings.COLLABORATIONS))
        assertFalse("switch off", notifications.settings().offers(NotificationSettings.COLLABORATIONS))
        assertEquals("/api/notifications/settings", server.takeRequest().url.encodedPath)
        val saved = server.takeRequest()
        assertEquals("PUT" to """{"settings":{"collaborations":false}}""", saved.method to saved.body?.utf8())
    }
}
