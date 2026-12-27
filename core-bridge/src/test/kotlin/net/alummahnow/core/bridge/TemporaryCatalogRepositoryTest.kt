package net.alummahnow.core.bridge

import java.util.Locale
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.live.LiveStatus
import net.alummahnow.core.bridge.model.RailKind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TemporaryCatalogRepositoryTest {
    private val server = MockWebServer()
    private lateinit var repo: TemporaryCatalogRepository

    private fun fixture(name: String) = javaClass.classLoader!!.getResource("fixtures/$name")!!.readText()

    @Before fun setUp() {
        AunLog.enabled = false
        server.start()
        repo = TemporaryCatalogRepository(server.url("/").toString())
    }

    @After fun tearDown() = server.close()

    @Test fun `video detail maps localized title, chapters and ready subtitles`() = runTest {
        server.enqueue(MockResponse(body = fixture("video_detail.json")))
        val video = repo.video("ddd1c77b-4833-4d75-b1ce-105a4d083480")

        assertEquals("/api/videos/ddd1c77b-4833-4d75-b1ce-105a4d083480", server.takeRequest().url.encodedPath)
        assertEquals("مرئي اختبار ١ — مقدمة في التفسير", video.summary.title.resolve(Locale.forLanguageTag("ar")))
        assertEquals("QA video 1 — Introduction to Tafsir", video.summary.title.resolve(Locale.ENGLISH))
        assertEquals(4, video.chapters.size)
        assertEquals("المقدمة", video.chapters.first().title.resolve(Locale.forLanguageTag("ar")))
        assertEquals(listOf("en", "ar"), video.subtitles.map { it.language })
        assertTrue(video.subtitles.first().isDefault)
        assertTrue(video.isReady)
        assertEquals(75L, video.summary.durationSeconds)
    }

    @Test fun `video detail distinguishes shorts and private videos from unlisted and legacy videos`() = runTest {
        server.enqueue(MockResponse(body = """{"id":"x","isShort":true,"isPublic":false}"""))
        server.enqueue(MockResponse(body = """{"id":"x","isPublic":false,"isUnlisted":true}"""))
        server.enqueue(MockResponse(body = """{"id":"x"}"""))
        val privateShort = repo.video("x")
        assertTrue(privateShort.isShort)
        assertTrue(privateShort.isPrivate)
        assertFalse(repo.video("x").isPrivate)
        val legacy = repo.video("x")
        assertFalse(legacy.isShort)
        assertFalse(legacy.isPrivate)
    }

    @Test fun `a channel's page is read as the viewer with its live streams and posts`() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = when {
                request.headers["Authorization"] != "Bearer token" -> MockResponse(code = 404)
                request.url.encodedPath.endsWith("/sections/populated") -> MockResponse(
                    body = """{"success":true,"result":{"sections":[
                    {"id":"s1","type":"live_streams","liveFilter":"live_and_upcoming","populatedContent":{"streams":[
                      {"id":"on","title":"On","status":"live","currentViewers":4},
                      {"id":"soon","title":"Soon","status":"scheduled","scheduledStartTime":"2027-01-01T10:00:00.000Z"},
                      {"id":"new","title":"New","status":"paused"}]}},
                    {"id":"s2","type":"community_posts","populatedContent":{"posts":[
                      {"id":"p","content":"Words","image":{"url":"https://x.test/p.jpg"},"createdAt":"2026-12-20T10:00:00.000Z"}]}}]}}"""
                )
                request.url.encodedPath.endsWith("/tabs") -> MockResponse(
                    body = """{"defaultTab":"home","counts":{"live":0,"shorts":0},"tabs":[
                    {"id":"home","name":"Home","visible":true,"position":0},{"id":"shorts","name":"Shorts","visible":true,"position":1},
                    {"id":"live","name":"Live","visible":true,"position":2}]}"""
                )
                else -> MockResponse(body = """{"id":"c1","name":"Channel"}""")
            }
        }
        val signedIn = TemporaryCatalogRepository(server.url("/").toString(), accessToken = { "token" })
        val channel = signedIn.publicChannel("c1", byHandle = false)
        // Whether anything is live is not the tab count's to say
        assertEquals(listOf("home", "live"), channel.tabs.map { it.id })
        val streams = channel.sections[0].populatedContent!!.streams
        assertEquals(listOf("on" to LiveStatus.LIVE, "soon" to LiveStatus.SCHEDULED), streams.map { it.id to it.status })
        assertEquals("https://x.test/p.jpg", channel.sections[1].populatedContent!!.posts.single().picture)
    }

    /** The server's own shape: a video's `comments` is a list, a post's is a number. */
    @Test fun `a channel's videos open whatever their comments look like`() = runTest {
        server.enqueue(
            MockResponse(
                body = """{"cursor":"","limit":24,"data":[
                {"id":"v1","title":"Quiet","comments":[],"commentsCount":0},
                {"id":"v2","title":"Discussed","comments":[{"id":"c1","text":"Thanks","replies":[]}],"commentsCount":1}]}"""
            )
        )
        assertEquals(listOf("v1", "v2"), repo.publicChannelContent("ch", "videos", null).items.map { it.id })
    }

    @Test fun `missing video becomes NotFound`() = runTest {
        server.enqueue(MockResponse(code = 404))
        val error = runCatching { repo.video("nope") }.exceptionOrNull()
        assertTrue(error is CoreError.NotFound)
    }

    @Test fun `server error becomes Http`() = runTest {
        server.enqueue(MockResponse(code = 503))
        val error = runCatching { repo.video("x") }.exceptionOrNull()
        assertTrue(error is CoreError.Http && error.code == 503)
    }

    @Test fun `malformed body becomes Decode`() = runTest {
        server.enqueue(MockResponse(body = "<html>"))
        val error = runCatching { repo.video("x") }.exceptionOrNull()
        assertTrue(error is CoreError.Decode)
    }

    @Test fun `home keeps working rails when one fails, drops empty ones`() = runTest {
        server.dispatcher = object : mockwebserver3.Dispatcher() {
            override fun dispatch(request: mockwebserver3.RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                return when {
                    path.endsWith("/trending") -> MockResponse(body = fixture("section_trending.json"))
                    path.endsWith("/recommended") -> MockResponse(code = 500)
                    path.endsWith("/popular") -> MockResponse(body = """{"data":[]}""")
                    else -> MockResponse(body = fixture("section_trending.json"))
                }
            }
        }
        val rails = repo.homeRails()
        assertEquals(listOf(RailKind.TRENDING, RailKind.RECENT), rails.map { it.kind })
        assertTrue(rails.first().videos.isNotEmpty())
    }

    @Test fun `home throws when every rail fails`() = runTest {
        server.dispatcher = object : mockwebserver3.Dispatcher() {
            override fun dispatch(request: mockwebserver3.RecordedRequest) = MockResponse(code = 500)
        }
        assertTrue(runCatching { repo.homeRails() }.exceptionOrNull() is CoreError.Http)
    }
}
