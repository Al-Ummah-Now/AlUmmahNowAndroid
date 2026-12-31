package net.alummahnow.core.bridge

import java.time.Instant
import java.util.Locale
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** What Home asks for its row of Shorts and its list of videos (wiki AUN-FEED-RANKING §10). */
class HomeShortsApiTest {
    private val server = MockWebServer()
    private lateinit var repo: TemporaryCatalogRepository

    @Before fun setUp() {
        AunLog.enabled = false
        server.start()
        repo = TemporaryCatalogRepository(server.url("/").toString())
    }

    @After fun tearDown() = server.close()

    private fun answer(body: String) = server.enqueue(MockResponse(body = body))

    @Test fun `the row is the first page of the player's own list, with titles, views and the first expiry`() = runTest {
        answer(
            """{"items":[
            {"id":"s1","format":"short","title":"One","titleLocalized":{"ar":"واحد"},"views":1200,"channelName":"Name","expiresAt":"2026-12-31T20:00:00Z"},
            {"id":"s2","format":"short","title":"Two","views":0,"channelName":"Name","expiresAt":"2026-12-31T19:00:00Z"}],"next":"s2"}"""
        )
        val page = repo.publicShorts(null)
        val asked = server.takeRequest().url
        assertEquals("/api/v1/shorts", asked.encodedPath)
        assertEquals("12", asked.queryParameter("limit"))
        assertNull(asked.queryParameter("after"))
        assertEquals(listOf("s1", "s2"), page.videos.map { it.id })
        assertEquals("واحد", page.videos.first().title.resolve(Locale.forLanguageTag("ar")))
        assertEquals(listOf(1_200L, 0L), page.videos.map { it.views })
        assertTrue(page.videos.all { it.isShortFormat })
        assertEquals("s2", page.cursor)
        assertEquals(Instant.parse("2026-12-31T19:00:00Z"), page.goodUntil)
    }

    @Test fun `a server without the new fields still fills the row`() = runTest {
        answer("""{"items":[{"id":"s1","format":"short","title":"One","channelName":"Name"}],"next":null}""")
        val page = repo.publicShorts(null)
        assertEquals("One", page.videos.single().title.resolve(Locale.forLanguageTag("ar")))
        assertEquals(0L, page.videos.single().views)
        assertNull(page.goodUntil)
    }

    @Test fun `the newest videos leave Shorts out, on every page`() = runTest {
        repeat(2) { answer("""{"data":[]}""") }
        repo.newestVideos(null)
        repo.newestVideos("c1")
        val asked = List(2) { server.takeRequest().url }
        assertEquals(listOf("video", "video"), asked.map { it.queryParameter("format") })
        assertEquals(listOf(null, "c1"), asked.map { it.queryParameter("cursor") })
    }
}
