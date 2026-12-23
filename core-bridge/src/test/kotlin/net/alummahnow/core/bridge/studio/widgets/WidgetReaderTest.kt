package net.alummahnow.core.bridge.studio.widgets

import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.AnalyticsWindow
import net.alummahnow.core.bridge.studio.StudioError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WidgetReaderTest {
    @get:Rule val folder = TemporaryFolder()

    private val zone = ZoneId.of("America/New_York")
    private var clock = Instant.parse("2026-12-23T17:00:00Z").toEpochMilli()
    private val today = LocalDate.of(2026, 12, 23)
    private val store by lazy { WidgetStore(folder.root.resolve("widgets")) { "salt" } }
    private var pauses = 0
    private val reader by lazy { WidgetReader(store, { clock }, { zone }, { pauses++ }) }
    private val source = FakeSource()

    private fun signIn(user: String = "u1", open: String? = "a") = store.reset(WidgetSession.SIGNED_IN, store.markOf(user), open)

    private suspend fun read(round: WidgetRound = WidgetRound.BACKGROUND, vararg asks: WidgetAsk) = reader.read(source, asks.toSet(), round)

    private val snapshot get() = store.snapshot.value

    private fun numbers(channel: String?, period: WidgetPeriod = WidgetPeriod.DAYS_28) = WidgetAsk(channel, WidgetNeed.NUMBERS, period)

    @Test
    fun `two channels side by side never mix`() = runTest {
        signIn()
        assertEquals(WidgetOutcome.DONE, read(asks = arrayOf(numbers("a"), numbers("b"))))
        assertEquals(1L, snapshot.byChannel.getValue("a").numbers.value!!.days.last().views)
        assertEquals(2L, snapshot.byChannel.getValue("b").numbers.value!!.days.last().views)
        assertEquals("the requests are spread", 1, pauses)
    }

    @Test
    fun `widgets that show the same share one request`() = runTest {
        signIn()
        // The open channel is a, so all of these are a's numbers; the longest period holds the others.
        read(WidgetRound.BACKGROUND, numbers(null, WidgetPeriod.DAYS_7), numbers("a", WidgetPeriod.DAYS_90), numbers("a"))
        assertEquals(listOf("channels", "days a 2026-06-27..2026-12-23 whole"), source.asked)
        val days = snapshot.byChannel.getValue("a").numbers.value!!
        assertEquals(180, days.days.size)
        assertEquals(LocalDate.of(2026, 12, 17), days.last(7).first().day)
        assertEquals(LocalDate.of(2026, 12, 10), days.before(7)!!.first().day)
    }

    @Test
    fun `a channel no widget shows is not asked for and not kept`() = runTest {
        signIn()
        read(asks = arrayOf(numbers("a"), numbers("b")))
        source.asked.clear()
        clock += 20 * MINUTE
        read(asks = arrayOf(numbers("b")))
        assertEquals(setOf("b"), snapshot.byChannel.keys)
        assertFalse(source.asked.any { " a " in it })
    }

    @Test
    fun `one channel failing leaves the other alone and waits longer each time`() = runTest {
        signIn()
        read(asks = arrayOf(numbers("a"), numbers("b")))
        source.failing["b"] = CoreError.Http(500)
        clock += 15 * MINUTE
        assertEquals(WidgetOutcome.FAILED, read(asks = arrayOf(numbers("a"), numbers("b"))))
        val b = snapshot.byChannel.getValue("b")
        assertNull(snapshot.byChannel.getValue("a").numbers.problem)
        assertEquals(WidgetProblem.FAILED, b.numbers.problem)
        assertEquals("the old numbers stay with their time", clock - 15 * MINUTE, b.numbers.at)
        assertNotNull(b.numbers.value)
        assertEquals(clock + MINUTE, b.notBefore)
        source.asked.clear()
        read(WidgetRound.WHILE_OPEN, numbers("b"))
        assertTrue("not before its time", source.asked.none { it.startsWith("days") })
        read(WidgetRound.MANUAL, numbers("b"))
        assertTrue("asked for by hand it is read", source.asked.any { it.startsWith("days b") })
        assertEquals(clock + 2 * MINUTE, snapshot.byChannel.getValue("b").notBefore)
        source.failing.clear()
        clock += 3 * MINUTE
        read(WidgetRound.BACKGROUND, numbers("b"))
        assertEquals(0, snapshot.byChannel.getValue("b").failures)
        assertNull(snapshot.byChannel.getValue("b").numbers.problem)
    }

    @Test
    fun `the wait is never longer than an hour`() {
        assertEquals(listOf(1L, 2L, 4L, 32L, 60L, 60L), listOf(1, 2, 3, 6, 7, 400).map { WidgetReader.backoffMs(it) / MINUTE })
    }

    @Test
    fun `a removed channel loses its numbers and the others keep theirs`() = runTest {
        signIn()
        read(asks = arrayOf(numbers("a"), numbers("b")))
        source.list = source.list.filter { it.id != "b" }
        source.failing["b"] = CoreError.NotFound("channel")
        clock += 15 * MINUTE
        read(asks = arrayOf(numbers("a"), numbers("b")))
        assertNull(snapshot.channelFor("b"))
        assertEquals(setOf("a"), snapshot.byChannel.keys)
    }

    @Test
    fun `a role that no longer includes analytics empties the numbers at once`() = runTest {
        signIn()
        read(asks = arrayOf(numbers("b")))
        source.failing["b"] = StudioError.Forbidden("forbidden")
        clock += 15 * MINUTE
        read(asks = arrayOf(numbers("b")))
        val part = snapshot.byChannel.getValue("b").numbers
        assertNull(part.value)
        assertEquals(WidgetProblem.NO_ACCESS, part.problem)
        source.list = source.list.map { if (it.id == "b") it.copy(seesAnalytics = false) else it }
        clock += 61 * MINUTE
        source.asked.clear()
        read(asks = arrayOf(numbers("b")))
        assertEquals("a channel the person may not see is not asked for", listOf("channels"), source.asked)
    }

    @Test
    fun `no connection keeps the old numbers and asks nothing more`() = runTest {
        signIn()
        read(asks = arrayOf(numbers("a"), numbers("b")))
        source.failing["a"] = CoreError.Network(IOException())
        clock += 15 * MINUTE
        source.asked.clear()
        assertEquals(WidgetOutcome.OFFLINE, read(asks = arrayOf(numbers("a"), numbers("b"))))
        assertEquals(1, source.asked.size)
        listOf("a", "b").forEach {
            assertEquals(WidgetProblem.OFFLINE, snapshot.byChannel.getValue(it).numbers.problem)
            assertNotNull(snapshot.byChannel.getValue(it).numbers.value)
            assertEquals("a lost connection is not the channel's failure", 0, snapshot.byChannel.getValue(it).failures)
        }
    }

    @Test
    fun `between the hourly whole reads only the last two days are asked for`() = runTest {
        signIn()
        read(asks = arrayOf(numbers("a")))
        val allTime = snapshot.byChannel.getValue("a").numbers.value!!.totalViews
        source.asked.clear()
        source.views = 50
        clock += MINUTE
        read(WidgetRound.WHILE_OPEN, numbers("a"))
        assertEquals(listOf("days a 2026-12-22..2026-12-23"), source.asked)
        val days = snapshot.byChannel.getValue("a").numbers.value!!
        assertEquals(56, days.days.size)
        assertEquals(listOf(1L, 50L, 50L), days.days.takeLast(3).map { it.views })
        assertEquals("the count since the beginning is not lost", allTime, days.totalViews)
        source.asked.clear()
        clock += 60 * MINUTE
        read(WidgetRound.WHILE_OPEN, numbers("a"))
        assertEquals("days a 2026-10-29..2026-12-23 whole", source.asked.last())
    }

    @Test
    fun `lists are read less often than the numbers while Studio is open`() = runTest {
        signIn()
        val asks =
            arrayOf(numbers("a"), WidgetAsk("a", WidgetNeed.TOP), WidgetAsk("a", WidgetNeed.AUDIENCE), WidgetAsk("a", WidgetNeed.LIVE))
        read(asks = asks)
        source.asked.clear()
        repeat(14) {
            clock += MINUTE
            read(WidgetRound.WHILE_OPEN, *asks)
        }
        assertEquals(14, source.asked.count { it.startsWith("days") })
        assertEquals(14, source.asked.count { it.startsWith("live") })
        assertEquals(0, source.asked.count { it.startsWith("top") || it.startsWith("audience") })
        clock += MINUTE
        read(WidgetRound.WHILE_OPEN, *asks)
        assertEquals(1, source.asked.count { it.startsWith("top") })
    }

    @Test
    fun `an answer that comes after a sign-out is dropped`() = runTest {
        signIn()
        source.onDays = { store.reset(WidgetSession.SIGNED_OUT) }
        assertEquals(WidgetOutcome.SIGNED_OUT, read(asks = arrayOf(numbers("a"), numbers("b"))))
        assertEquals(WidgetSnapshot(session = WidgetSession.SIGNED_OUT), snapshot)
    }

    @Test
    fun `another account never sees the numbers of the first`() = runTest {
        signIn("u1")
        read(asks = arrayOf(numbers("a")))
        signIn("u2", open = null)
        assertTrue(snapshot.byChannel.isEmpty())
        assertNull(snapshot.channels)
        assertFalse(store.markOf("u1") == store.markOf("u2"))
        val file = folder.root.resolve("widgets/snapshot.json").readText()
        assertFalse(file.contains("u2") || file.contains("Channel"))
    }

    @Test
    fun `a refused sign-in clears everything`() = runTest {
        signIn()
        read(asks = arrayOf(numbers("a")))
        source.failing["a"] = CoreError.NotSignedIn()
        clock += 15 * MINUTE
        assertEquals(WidgetOutcome.SIGNED_OUT, read(asks = arrayOf(numbers("a"))))
        assertEquals(WidgetSession.EXPIRED, snapshot.session)
        assertTrue(snapshot.byChannel.isEmpty())
    }

    @Test
    fun `the numbers are there again after a restart`() = runTest {
        signIn()
        read(asks = arrayOf(numbers("a")))
        assertEquals(snapshot, WidgetStore(folder.root.resolve("widgets")) { "salt" }.snapshot.value)
        folder.root.resolve("widgets/snapshot.json").writeText("{")
        assertEquals(WidgetSnapshot(), WidgetStore(folder.root.resolve("widgets")) { "salt" }.snapshot.value)
    }

    private inner class FakeSource : WidgetSource {
        var list = listOf(WidgetChannel("a", "Channel A"), WidgetChannel("b", "Channel B"))
        val asked = mutableListOf<String>()
        val failing = mutableMapOf<String, Exception>()
        var views: Long? = null
        var onDays: () -> Unit = {}

        private fun ask(what: String, id: String) {
            asked += what
            failing[id]?.let { throw it }
        }

        override suspend fun channels(): List<WidgetChannel> = list.also { asked += "channels" }

        override suspend fun days(channelId: String, window: AnalyticsWindow, lifetime: Boolean): ChannelDays {
            ask("days $channelId ${window.from}..${window.to}" + if (lifetime) " whole" else "", channelId)
            onDays()
            assertEquals(today, clockDay())
            val each = views ?: if (channelId == "a") 1L else 2L
            val days = generateSequence(window.from) {
                it.plusDays(1)
            }.takeWhile { it <= window.to }.map { WidgetDay(it.toString(), each) }.toList()
            return ChannelDays(days, totalViews = if (lifetime) 9_000 else 10)
        }

        private fun clockDay() = Instant.ofEpochMilli(clock).atZone(zone).toLocalDate()

        override suspend fun audience(channelId: String, window: AnalyticsWindow) = WidgetAudience().also {
            ask("audience $channelId", channelId)
        }

        override suspend fun top(channelId: String, window: AnalyticsWindow, limit: Int) =
            emptyList<WidgetVideo>().also { ask("top $channelId", channelId) }

        override suspend fun latest(channelId: String, window: AnalyticsWindow) = WidgetLatest().also {
            ask("latest $channelId", channelId)
        }

        override suspend fun live(channelId: String) = WidgetLive().also { ask("live $channelId", channelId) }
    }

    private companion object {
        const val MINUTE = 60_000L
    }
}
