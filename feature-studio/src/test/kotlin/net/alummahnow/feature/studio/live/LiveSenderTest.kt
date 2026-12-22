package net.alummahnow.feature.studio.live

import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.LiveIngest
import net.alummahnow.core.bridge.studio.StudioError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every edge status and ordering rule in `APP-GO-LIVE.md` against [FakeEdge]. */
class LiveSenderTest {
    private val clock = LiveTestClock()
    private val edge = FakeEdge(clock)
    private val numbers = MemoryLiveNumbers()
    private val failures = CopyOnWriteArrayList<LiveRequestFailure>()
    private val statuses = CopyOnWriteArrayList<LiveSenderStatus>()
    private val refreshed = AtomicInteger(0)

    private fun sender(
        refresh: suspend () -> LiveIngest? = { FakeEdge.ingest() }
    ): LiveSender = LiveSender.create(
        ingest = FakeEdge.ingest(),
        format = LiveFormat(isUpright = false),
        deps = LiveSender.Dependencies(
            edge = edge,
            refresh = {
                refreshed.incrementAndGet()
                refresh()
            },
            numbers = numbers,
            nowMs = { FIRST_EPOCH_MS },
            uptimeSeconds = { clock.seconds },
            pauseSeconds = { clock.pause(it) },
            report = { failures += it },
            onStatus = { statuses += it }
        )
    )!!

    private suspend fun addSegments(sender: LiveSender, count: Int, run: Int = 0) {
        sender.addInitialization("init".toByteArray(), run = run)
        for (i in 0 until count) {
            sender.addSegment(
                data = ByteArray(1000) { i.toByte() },
                run = run,
                durationSeconds = 2.0,
                epochMs = FIRST_EPOCH_MS,
                bitrate = LiveFormat.MAX_BITRATE
            )
        }
    }

    private fun segPath(offset: Long): String = "720/seg_${FIRST_SEC + offset}.m4s"

    @Test
    fun `stored files go in the contract order`() = runTest {
        val s = sender()
        addSegments(s, 2)
        s.finish()
        assertEquals(LiveSender.Outcome.Finished, s.run())
        assertEquals(
            listOf("master.m3u8", "720/init.mp4", segPath(0), "720/index.m3u8", segPath(1), "720/index.m3u8"),
            edge.requests
        )
        assertEquals(emptyList<String>(), edge.violations)
        assertTrue(statuses.last().isOnAir)
        assertFalse(statuses.first { it.isOnAir }.isReconnecting)
        assertEquals(LiveNumbers(segment = FIRST_SEC + 1, initialization = 0), numbers.numbers(FakeEdge.SESSION))
        assertTrue(failures.isEmpty())
    }

    @Test
    fun `encoder restart sends next init file skips one segment number and writes discontinuity`() = runTest {
        val s = sender()
        addSegments(s, 1, run = 0)
        addSegments(s, 1, run = 1)
        s.finish()
        assertEquals(LiveSender.Outcome.Finished, s.run())
        assertTrue(edge.requests.contains("720/init_1.mp4"))
        assertTrue(edge.requests.contains(segPath(2)))
        assertTrue(edge.text("720/index.m3u8").contains("#EXT-X-DISCONTINUITY\n#EXT-X-MAP:URI=\"init_1.mp4\""))
        assertEquals(emptyList<String>(), edge.violations)
    }

    @Test
    fun `app reopened on air overwrites nothing and starts with discontinuity`() = runTest {
        numbers.save(LiveNumbers(segment = FIRST_SEC + 5, initialization = 2), FakeEdge.SESSION)
        val s = sender()
        addSegments(s, 1)
        s.finish()
        assertEquals(LiveSender.Outcome.Finished, s.run())
        assertEquals(listOf("master.m3u8", "720/init_3.mp4", segPath(7), "720/index.m3u8"), edge.requests)
        assertTrue(edge.text("720/index.m3u8").contains("#EXT-X-DISCONTINUITY\n"))
    }

    @Test
    fun `410 ends stream immediately without refreshing ingest`() = runTest {
        edge.script(FakeEdge.Reply.Status(201), FakeEdge.Reply.Status(201), FakeEdge.Reply.Status(410, "Session ended"))
        val s = sender()
        addSegments(s, 3)
        assertEquals(LiveSender.Outcome.EndedElsewhere, s.run())
        assertEquals("${segPath(0)} 410", edge.requests.last())
        assertEquals(0, refreshed.get())
    }

    @Test
    fun `403 and 404 refresh ingest once and resend segment`() = runTest {
        for (status in listOf(403, 404)) {
            val localEdge = FakeEdge(LiveTestClock())
            localEdge.script(FakeEdge.Reply.Status(201), FakeEdge.Reply.Status(201), FakeEdge.Reply.Status(status))
            val localRefreshed = AtomicInteger(0)
            val s = LiveSender.create(
                ingest = FakeEdge.ingest(),
                format = LiveFormat(isUpright = false),
                deps = LiveSender.Dependencies(
                    edge = localEdge,
                    refresh = {
                        localRefreshed.incrementAndGet()
                        FakeEdge.ingest()
                    },
                    numbers = MemoryLiveNumbers(),
                    nowMs = { FIRST_EPOCH_MS },
                    pauseSeconds = {}
                )
            )!!
            addSegments(s, 1)
            s.finish()
            assertEquals(LiveSender.Outcome.Finished, s.run())
            assertEquals(1, localRefreshed.get())
            assertEquals(
                listOf("master.m3u8", "720/init.mp4", "${segPath(0)} $status", "master.m3u8", segPath(0), "720/index.m3u8"),
                localEdge.requests
            )
        }
    }

    @Test
    fun `403 or 404 after refresh stops with KeyRefused`() = runTest {
        for (status in listOf(403, 404)) {
            val localEdge = FakeEdge()
            localEdge.always(FakeEdge.Reply.Status(status))
            val localRefreshed = AtomicInteger(0)
            val s = LiveSender.create(
                ingest = FakeEdge.ingest(),
                format = LiveFormat(isUpright = false),
                deps = LiveSender.Dependencies(
                    edge = localEdge,
                    refresh = {
                        localRefreshed.incrementAndGet()
                        FakeEdge.ingest()
                    },
                    numbers = MemoryLiveNumbers(),
                    pauseSeconds = {}
                )
            )!!
            addSegments(s, 1)
            assertEquals(LiveSender.Outcome.Failed(LiveFailure.KeyRefused), s.run())
            assertEquals(1, localRefreshed.get())
            assertEquals(2, localEdge.requests.size)
        }
    }

    @Test
    fun `replaced key returned by refresh is used`() = runTest {
        edge.acceptKey("2.new")
        val s = sender { FakeEdge.ingest(key = "2.new") }
        addSegments(s, 1)
        s.finish()
        assertEquals(LiveSender.Outcome.Finished, s.run())
        assertEquals(listOf(segPath(0)), edge.segments)
    }

    @Test
    fun `new session on refresh resets playlist and sends init again`() = runTest {
        val s = sender { FakeEdge.ingest(session = "00000000-0000-4000-8000-00000000000b") }
        edge.script(
            FakeEdge.Reply.Status(201),
            FakeEdge.Reply.Status(201),
            FakeEdge.Reply.Status(201),
            FakeEdge.Reply.Status(201),
            FakeEdge.Reply.Status(404)
        )
        addSegments(s, 2)
        s.finish()
        assertEquals(LiveSender.Outcome.Finished, s.run())
        assertEquals(listOf("master.m3u8", "720/init.mp4", segPath(1), "720/index.m3u8"), edge.requests.takeLast(4))
        assertFalse(edge.text("720/index.m3u8").contains("seg_$FIRST_SEC.m4s"))
    }

    @Test
    fun `rtmp on refresh stops with NotFromThisDevice and null stops with EndedElsewhere`() = runTest {
        edge.always(FakeEdge.Reply.Status(404))
        val s1 = sender { FakeEdge.ingest(transport = "rtmp") }
        addSegments(s1, 1)
        assertEquals(LiveSender.Outcome.Failed(LiveFailure.NotFromThisDevice), s1.run())

        val s2 = sender { null }
        addSegments(s2, 1)
        assertEquals(LiveSender.Outcome.EndedElsewhere, s2.run())
    }

    @Test
    fun `transient api error on refresh retries and permanent refusal stops`() = runTest {
        edge.script(FakeEdge.Reply.Status(403), FakeEdge.Reply.Status(403))
        val forbidden = StudioError.Forbidden()
        val errors = ArrayDeque<Throwable>(listOf(CoreError.Network(IOException("offline")), forbidden))
        val s = sender { throw errors.removeFirst() }
        addSegments(s, 1)
        assertEquals(LiveSender.Outcome.Failed(LiveFailure.Refused(forbidden)), s.run())
        assertEquals(2, refreshed.get())
    }

    @Test
    fun `5xx 429 and captive portal 200 retry with backoff 1 2 4 5 and resend master`() = runTest {
        for (status in listOf(500, 503, 429, 200)) {
            val localClock = LiveTestClock()
            val localEdge = FakeEdge(localClock)
            localEdge.script(
                FakeEdge.Reply.Status(201),
                FakeEdge.Reply.Status(201),
                FakeEdge.Reply.Status(status),
                FakeEdge.Reply.Status(status),
                FakeEdge.Reply.Status(status),
                FakeEdge.Reply.Status(status)
            )
            val localStatuses = CopyOnWriteArrayList<LiveSenderStatus>()
            val s = LiveSender.create(
                ingest = FakeEdge.ingest(),
                format = LiveFormat(isUpright = false),
                deps = LiveSender.Dependencies(
                    edge = localEdge,
                    refresh = { FakeEdge.ingest() },
                    numbers = MemoryLiveNumbers(),
                    nowMs = { FIRST_EPOCH_MS },
                    uptimeSeconds = { localClock.seconds },
                    pauseSeconds = { localClock.pause(it) },
                    onStatus = { localStatuses += it }
                )
            )!!
            addSegments(s, 1)
            s.finish()
            assertEquals(LiveSender.Outcome.Finished, s.run())
            assertEquals(listOf(1.0, 2.0, 4.0, 5.0), localClock.pauses.toList())
            assertEquals(listOf(segPath(0)), localEdge.segments)
            assertEquals(2, localEdge.requests.count { it == "master.m3u8" })
            assertTrue(localStatuses.any { it.isReconnecting })
            assertFalse(localStatuses.last().isReconnecting)
            assertEquals(emptyList<String>(), localEdge.violations)
        }
    }

    @Test
    fun `no answer holds 30 seconds then drops oldest leaving discontinuity hole`() = runTest {
        val s = sender()
        addSegments(s, 2)
        val running = async { s.run() }
        while (edge.segments.size < 2) yield()

        edge.always(FakeEdge.Reply.None)
        repeat(20) {
            s.addSegment(byteArrayOf(1), run = 0, durationSeconds = 2.0, epochMs = FIRST_EPOCH_MS, bitrate = LiveFormat.MAX_BITRATE)
        }
        while (edge.requests.none { it.endsWith(" none") }) yield()
        assertTrue(s.status.queuedSeconds <= 30.01)

        edge.always(FakeEdge.Reply.Status(201))
        s.finish()
        assertEquals(LiveSender.Outcome.Finished, running.await())

        val dropped = s.status.droppedSegments
        assertEquals(5, dropped)
        assertEquals(2 + 20 - dropped, edge.segments.size)
        val sentNumbers = edge.segments.map { it.removePrefix("720/seg_").removeSuffix(".m4s").toLong() }
        val holes = sentNumbers.zipWithNext().count { (a, b) -> b != a + 1L }
        assertEquals(1, holes)
        assertEquals(emptyList<String>(), edge.violations)
    }

    @Test
    fun `413 rejects permanently and records response`() = runTest {
        edge.script(FakeEdge.Reply.Status(413, "Too large"))
        val s = sender()
        addSegments(s, 1)
        assertEquals(LiveSender.Outcome.Failed(LiveFailure.Rejected(413)), s.run())
        assertEquals("Too large", failures.first().response)
    }

    @Test
    fun `slow segment lowers bitrate`() = runTest {
        edge.script(FakeEdge.Reply.Status(201), FakeEdge.Reply.Status(201), FakeEdge.Reply.Slow(2.5))
        val s = sender()
        addSegments(s, 1)
        s.finish()
        assertEquals(LiveSender.Outcome.Finished, s.run())
        assertEquals(LiveBitrate.STEPS[1], statuses.last().bitrate)
    }

    @Test
    fun `cancelling stops an idle sender`() = runTest {
        val s = sender()
        val running = async { s.run() }
        delay(10)
        running.cancel()
        assertTrue(running.isCancelled)
    }

    private companion object {
        const val FIRST_SEC = 1_797_811_200L
        const val FIRST_EPOCH_MS = FIRST_SEC * 1_000L
    }
}
