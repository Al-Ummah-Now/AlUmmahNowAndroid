package net.alummahnow.viewer

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.DiscoveryEntity
import net.alummahnow.core.bridge.catalog.PublicChannelPage
import net.alummahnow.core.bridge.catalog.PublicPlaylist
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.feature.viewer.shorts.ShortsQueue
import net.alummahnow.feature.viewer.shorts.ShortsStart
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Which Short comes next: the channel's after the one opened, the channel's before it, then everyone's. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class ShortsQueueTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    /** Six Shorts of one channel in pages of two, then everyone's in two pages. */
    private class Shorts : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
        val asked = mutableListOf<String>()
        var isAway = false

        override suspend fun publicChannelContent(channelId: String, tab: String, cursor: String?): PublicChannelPage {
            asked += "$channelId/$tab/$cursor"
            val from = cursor?.toInt() ?: 1
            val page = (from until from + 2).map { DiscoveryEntity("c$it", title = "c$it", channelId = channelId) }
            return PublicChannelPage(page, (from + 2).takeIf { it <= 6 }?.toString())
        }

        override suspend fun publicPlaylist(id: String) = PublicPlaylist(
            DiscoveryEntity(id, title = "List"),
            listOf("l1", "normal", "l2", "l3").map { sampleSafetyVideo(it, "other", "Other").copy(isShortFormat = it != "normal") }
        )

        override suspend fun publicShorts(after: String?): VideoFeedPage {
            asked += "all/$after"
            if (isAway) throw CoreError.NotFound("away")
            val ids = if (after == "p1") listOf("p2") else listOf("c2", "p1")
            return VideoFeedPage(ids.map { sampleSafetyVideo(it, "other", "Other") }, "p1".takeUnless { after == "p1" })
        }
    }

    private fun ShortsQueue.readToTheEnd(): List<String> {
        repeat(10) { loadMore() }
        return shorts.map { it.id }
    }

    @Test
    fun `from a channel its Shorts come first, then the ones before, then everyone's`() {
        val catalog = Shorts()
        val queue = ShortsQueue(catalog, ShortsStart("c4", channelId = "ch"))
        assertEquals(listOf("c4", "c5", "c6", "c1", "c2", "c3", "p1", "p2"), queue.readToTheEnd())
        assertFalse(queue.hasMore)
        assertEquals("everyone's from the newest", listOf("all/null", "all/p1"), catalog.asked.filter { it.startsWith("all/") })
    }

    @Test
    fun `without a channel it goes on after the one opened`() {
        val catalog = Shorts()
        assertEquals(listOf("x", "c2", "p1", "p2"), ShortsQueue(catalog, ShortsStart("x")).readToTheEnd())
        assertEquals(listOf("all/x", "all/p1"), catalog.asked)
    }

    @Test
    fun `from a playlist its Shorts come first, without its normal videos`() {
        val catalog = Shorts()
        val queue = ShortsQueue(catalog, ShortsStart("l2", listId = "list"))
        assertEquals(listOf("l2", "l3", "l1", "c2", "p1", "p2"), queue.readToTheEnd())
        assertEquals("everyone's from the newest", listOf("all/null", "all/p1"), catalog.asked)
    }

    @Test
    fun `from the bar everyone's come from the newest`() {
        val catalog = Shorts()
        assertEquals(listOf("c2", "p1", "p2"), ShortsQueue(catalog, ShortsStart()).readToTheEnd())
        assertEquals(listOf("all/null", "all/p1"), catalog.asked)
    }

    @Test
    fun `a Short that is not in the channel's list still has the list after it`() {
        val queue = ShortsQueue(Shorts(), ShortsStart("new", channelId = "ch"))
        assertEquals(listOf("new", "c1", "c2", "c3", "c4", "c5", "c6", "p1", "p2"), queue.readToTheEnd())
    }

    /** Pages of one Short each, `n1`, `n2`, …; all but [open] are of a blocked channel. */
    private class Pages(private val open: Set<Int>, private val last: Int) :
        CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
        var reads = 0

        override suspend fun publicShorts(after: String?): VideoFeedPage {
            reads++
            val at = (after?.drop(1)?.toInt() ?: 0) + 1
            val short = sampleSafetyVideo("n$at", if (at in open) "ch" else "blocked", "Name")
            return VideoFeedPage(listOf(short), "n$at".takeIf { at < last })
        }
    }

    private val blocked: (String?, String?) -> Boolean = { id, _ -> id == "blocked" }

    @Test
    fun `five pages of blocked channels stop the search, and the next move goes on from there`() {
        val catalog = Pages(open = setOf(1, 8), last = 20)
        val queue = ShortsQueue(catalog, ShortsStart())
        queue.loadMore(blocked)
        assertFalse(queue.isPaused)
        queue.loadMore(blocked)
        assertEquals("the first page, then five", 6, catalog.reads)
        assertTrue(queue.isPaused && queue.hasMore && !queue.hasFailed)
        queue.loadMore(blocked)
        assertEquals(8, catalog.reads)
        assertFalse(queue.isPaused)
        assertEquals(listOf("n1", "n8"), queue.shorts.filterNot { it.isBlocked(blocked) }.map { it.id })
    }

    @Test
    fun `the end inside those pages is the end`() {
        val queue = ShortsQueue(Pages(open = setOf(1), last = 4), ShortsStart())
        queue.loadMore(blocked)
        queue.loadMore(blocked)
        assertFalse(queue.isPaused || queue.hasMore)
    }

    @Test
    fun `an empty page is not the end`() {
        val catalog = object : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
            override suspend fun publicShorts(after: String?) = when (after) {
                null -> VideoFeedPage(emptyList(), "a")
                else -> VideoFeedPage(listOf(sampleSafetyVideo("p1", "ch", "Name")), null)
            }
        }
        assertEquals(listOf("p1"), ShortsQueue(catalog, ShortsStart()).readToTheEnd())
    }

    @Test
    fun `after a failure it goes on from the same place`() {
        val catalog = Shorts().apply { isAway = true }
        val queue = ShortsQueue(catalog, ShortsStart("x"))
        queue.loadMore()
        assertTrue(queue.hasFailed && queue.hasMore)
        catalog.isAway = false
        assertEquals(listOf("x", "c2", "p1", "p2"), queue.readToTheEnd())
        assertFalse(queue.hasFailed)
    }

    @Test
    fun `blocking the channel of a Short opened by its address takes it out`() {
        val queue = ShortsQueue(Shorts(), ShortsStart("x"))
        val blocked: (String?, String?) -> Boolean = { id, _ -> id == "ch-1" }
        assertFalse(queue.shorts.single().isBlocked(blocked))
        queue.learn(sampleSafetyDetail().let { it.copy(summary = it.summary.copy(id = "x")) })
        assertTrue(queue.shorts.single().isBlocked(blocked))
    }
}
