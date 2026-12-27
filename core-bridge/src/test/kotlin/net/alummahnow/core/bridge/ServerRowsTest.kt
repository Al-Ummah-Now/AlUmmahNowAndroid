package net.alummahnow.core.bridge

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import net.alummahnow.core.bridge.catalog.DiscoveryQuery
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.notifications.HttpNotificationsRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Answers as the server sends them, with the one row that used to take the whole screen with it. */
class ServerRowsTest {
    private val server = MockWebServer()
    private lateinit var repo: TemporaryCatalogRepository

    @Before fun setUp() {
        AunLog.enabled = false
        server.start()
        repo = TemporaryCatalogRepository(server.url("/").toString())
    }

    @After fun tearDown() = server.close()

    private fun answer(body: String) = server.enqueue(MockResponse(body = body))

    @Test fun `home keeps its rails and videos when one cannot be read`() = runTest {
        answer(
            """{"success":true,"data":{"rails":[
            {"key":"trending","rail":"trending","info":{"label":"trending_today"},"data":[{"id":"v1","title":"One"},{"title":"no id"}]},
            {"key":"new","rail":"recent","data":[{"id":"v2","title":"Two"}]},
            {"key":"popular","rail":"popular","info":{"label":"popular"},"data":[{"id":"v3","title":"Three"}]}]}}"""
        )
        assertEquals(listOf(listOf("v1"), listOf("v3")), repo.rankedHomeRails("en").map { rail -> rail.videos.map { it.id } })
    }

    @Test fun `search keeps the results it can read`() = runTest {
        answer(
            """{"results":[{"type":"channel","id":"c1","score":1,"channel":{"id":"c1","name":"Noor","avatarUrl":""}},
            {"type":"video","id":"v1","score":1,"video":{"title":"no id"}}],"nextCursor":null}"""
        )
        assertEquals(listOf("c1"), repo.discoverySearch(DiscoveryQuery("noor")).results.map { it.id })
    }

    @Test fun `one unreadable notification leaves the others`() = runTest {
        answer(
            """{"success":true,"result":{"items":[
            {"id":"n1","category":"subscribers","notificationType":"new","notificationKey":"newSubscriber","params":{"count":2},
            "actionUrl":null,"isRead":false,"createdAt":"2026-12-27T06:30:00.250Z"},{"id":"n2"}],
            "unreadCount":1,"unseenCount":1,"menuOpen":"seen","nextCursor":null}}"""
        )
        val page = HttpNotificationsRepository(server.url("/").toString(), { "token" }).list()
        assertEquals(listOf("n1"), page.items.map { it.id })
        assertTrue(page.items.single().isUnread && page.items.single().createdAtMs > 0)
    }

    /** An empty screen would hide it that the app and the server no longer agree. */
    @Test fun `a list in which nothing can be read is an error`() = runTest {
        answer("""{"data":[{"videoId":"v1"},{"videoId":"v2"}]}""")
        assertTrue(runCatching { repo.newestVideos(null) }.exceptionOrNull() is CoreError.Decode)
    }
}
