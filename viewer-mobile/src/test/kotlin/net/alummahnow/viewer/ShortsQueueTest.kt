package net.alummahnow.viewer

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.IOException
import java.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.DiscoveryEntity
import net.alummahnow.core.bridge.catalog.PublicChannelPage
import net.alummahnow.core.bridge.catalog.PublicPlaylist
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.model.VideoDetail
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
import org.robolectric.shadows.ShadowSystemClock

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

    /** A channel of 150 Shorts, 24 a page as on the server; then everyone's. [failure] is its answer while it is there. */
    private class LongChannel(private val last: Int = 150) : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
        var failure: CoreError? = null
        var reads = 0

        override suspend fun publicChannelContent(channelId: String, tab: String, cursor: String?): PublicChannelPage {
            failure?.let { throw it }
            reads++
            val from = cursor?.toInt() ?: 1
            val ids = from..minOf(from + 23, last)
            return PublicChannelPage(
                ids.map { DiscoveryEntity("c$it", title = "c$it", channelId = channelId) },
                (from + 24).takeIf { it <= last }?.toString()
            )
        }

        override suspend fun publicPlaylist(id: String): PublicPlaylist {
            failure?.let { throw it }
            return PublicPlaylist(DiscoveryEntity(id, title = "List"), listOf("l1", "l2").map(::short))
        }

        override suspend fun publicShorts(after: String?) = VideoFeedPage(listOf(short("p1")))

        private fun short(id: String) = sampleSafetyVideo(id, "other", "Other").copy(isShortFormat = true)
    }

    private fun ShortsQueue.after(id: String) = shorts.map { it.id }.let { it.getOrNull(it.indexOf(id) + 1) }

    @Test
    fun `the 130th Short of a channel has the 131st after it, at the first go`() {
        val queue = ShortsQueue(LongChannel(), ShortsStart("c130", channelId = "ch"))
        queue.loadMore(blocked)
        assertFalse(queue.isPaused || queue.hasFailed)
        assertEquals("c131", queue.after("c130"))
    }

    @Test
    fun `forty pages are enough for one go, and the next one goes on from there`() {
        val catalog = LongChannel(last = 24 * 50)
        val queue = ShortsQueue(catalog, ShortsStart("c${24 * 45 + 1}", channelId = "ch"))
        queue.loadMore(blocked)
        assertEquals(40, catalog.reads)
        assertTrue("Try again shows", queue.hasFailed && queue.hasMore && !queue.isPaused)
        queue.loadMore(blocked)
        assertEquals(46, catalog.reads)
        assertFalse(queue.hasFailed)
        assertEquals("c${24 * 45 + 2}", queue.after("c${24 * 45 + 1}"))
    }

    @Test
    fun `a playlist or a channel that is gone or closed gives way to everyone's`() {
        val gone = listOf(CoreError.NotFound("list"), CoreError.Http(403), CoreError.Http(410))
        for (error in gone) {
            for (start in listOf(ShortsStart("x", listId = "list"), ShortsStart("x", channelId = "ch"))) {
                val queue = ShortsQueue(LongChannel().apply { failure = error }, start)
                queue.loadMore(blocked)
                assertFalse("$error", queue.hasFailed)
                assertEquals("$error", listOf("x", "p1"), queue.shorts.map { it.id })
            }
        }
    }

    @Test
    fun `a playlist or a channel that did not answer is asked again, and is not left for everyone's`() {
        for (error in listOf(CoreError.Network(IOException("away")), CoreError.Http(503))) {
            for ((start, next) in listOf(ShortsStart("l1", listId = "list") to "l2", ShortsStart("c1", channelId = "ch") to "c2")) {
                val catalog = LongChannel().apply { failure = error }
                val queue = ShortsQueue(catalog, start)
                queue.loadMore(blocked)
                assertTrue("$error", queue.hasFailed)
                assertEquals("$error", 1, queue.shorts.size)
                catalog.failure = null
                queue.loadMore(blocked)
                assertEquals(next, queue.after(requireNotNull(start.id)))
            }
        }
    }

    @Test
    fun `near is the Short itself, else the next one that may be shown, else the one before`() {
        val catalog = object : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
            override suspend fun publicShorts(after: String?) =
                VideoFeedPage(listOf("A1", "B1", "A2", "C1").map { sampleSafetyVideo(it, it.take(1), it.take(1)) })
        }
        val queue = ShortsQueue(catalog, ShortsStart()).apply { loadMore() }
        fun near(id: String, vararg channels: String) = queue.near(id) { channel, _ -> channel in channels }
        assertEquals("A2", near("A2", "B"))
        assertEquals("C1", near("A2", "A"))
        assertEquals("B1", near("A2", "A", "C"))
        assertEquals(null, near("A2", "A", "B", "C"))
    }

    @Test
    fun `an address of five hours ago is asked for again`() = runBlocking {
        val reads = mutableListOf<String>()
        val catalog = object : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
            override suspend fun video(id: String): VideoDetail {
                reads += id
                return sampleSafetyDetail()
            }
        }
        val queue = ShortsQueue(catalog, ShortsStart("x"))
        queue.read("x")
        ShadowSystemClock.advanceBy(Duration.ofHours(4))
        queue.read("x")
        assertEquals(1, reads.size)
        ShadowSystemClock.advanceBy(Duration.ofHours(2))
        assertEquals(null, queue.known("x"))
        queue.read("x")
        assertEquals(2, reads.size)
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
