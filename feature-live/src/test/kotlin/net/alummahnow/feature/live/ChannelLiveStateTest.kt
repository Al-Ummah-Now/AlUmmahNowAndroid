package net.alummahnow.feature.live

import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.live.LiveStatus
import net.alummahnow.core.bridge.live.LiveStatus.CANCELLED
import net.alummahnow.core.bridge.live.LiveStatus.ENDED
import net.alummahnow.core.bridge.live.LiveStatus.LIVE
import net.alummahnow.core.bridge.live.LiveStatus.SCHEDULED
import net.alummahnow.core.bridge.live.LiveStream
import net.alummahnow.core.bridge.live.LiveStreamPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChannelLiveStateTest {
    private val now = Instant.parse("2026-12-27T18:00:00Z")
    private val live = FakeLive()
    private val state = ChannelLiveState("c1", live) { now }

    @Before fun setUp() {
        AunLog.enabled = false
    }

    private fun stream(id: String, status: LiveStatus, hoursFromNow: Long? = null, hasRecording: Boolean = false): LiveStream {
        val at = hoursFromNow?.let { now + Duration.ofHours(it) }
        return LiveStream(id, id, status, scheduledStart = at, endedAt = at, hasRecording = hasRecording)
    }

    private fun answer(status: LiveStatus, vararg streams: LiveStream, cursor: String? = null, next: String? = null) {
        live.channel[status to cursor] = LiveStreamPage(streams.toList(), next)
    }

    @Test fun `coming is soonest first without what never started, past has a recording`() = runTest {
        answer(
            SCHEDULED,
            stream("later", SCHEDULED, 9),
            stream("gone", SCHEDULED, -6),
            stream("late", SCHEDULED, -5),
            stream("off", CANCELLED, 1)
        )
        answer(ENDED, stream("old", ENDED, -50, true), stream("none", ENDED, -2), stream("new", ENDED, -3, true))
        state.load()
        assertEquals(listOf("late", "later"), state.upcoming.map { it.id })
        assertEquals(listOf("new", "old"), state.past.map { it.id })
        assertFalse(state.hasFailed)
    }

    @Test fun `recordings are looked for past streams without one and more are added`() = runTest {
        answer(ENDED, stream("none", ENDED, -1), next = "2")
        answer(ENDED, stream("a", ENDED, -2, true), cursor = "2", next = "3")
        answer(ENDED, stream("a", ENDED, -2, true), stream("b", ENDED, -3, true), cursor = "3")
        state.load()
        assertEquals(listOf("a"), state.past.map { it.id })
        assertTrue(state.hasMorePast)
        state.loadMorePast()
        assertEquals(listOf("a", "b"), state.past.map { it.id })
        assertFalse(state.hasMorePast)
    }

    @Test fun `only what is on air is asked for each minute and everything when that changed`() = runTest {
        answer(LIVE, stream("a", LIVE))
        val following = backgroundScope.launch { state.follow() }
        runCurrent()
        assertEquals(listOf("a"), state.onAir.map { it.id })
        live.channelReads.clear()
        advanceTimeBy(59_000)
        assertTrue(live.channelReads.isEmpty())
        advanceTimeBy(2_000)
        assertEquals(listOf(LIVE), live.channelReads)

        live.channelReads.clear()
        live.channel.clear()
        answer(ENDED, stream("a", ENDED, 0, true))
        advanceTimeBy(60_000)
        assertEquals(listOf(LIVE, LIVE, SCHEDULED, ENDED), live.channelReads)
        assertTrue(state.onAir.isEmpty())
        assertEquals(listOf("a"), state.past.map { it.id })
        following.cancel()
    }

    @Test fun `live switched off is quiet and a failure can be tried again`() = runTest {
        for (status in listOf(LIVE, SCHEDULED, ENDED)) live.channelErrors[status] = CoreError.NotFound("off")
        state.load()
        assertTrue(state.isEmpty)
        assertFalse(state.hasFailed)

        val broken = ChannelLiveState("c1", live) { now }
        for (status in listOf(LIVE, SCHEDULED, ENDED)) live.channelErrors[status] = CoreError.Http(503)
        broken.load()
        assertTrue(broken.hasFailed)
        live.channelErrors.clear()
        answer(LIVE, stream("a", LIVE))
        broken.load()
        assertFalse(broken.hasFailed)
        assertEquals(listOf("a"), broken.onAir.map { it.id })

        // What was read stays when a later read fails
        live.channelErrors[LIVE] = CoreError.Http(503)
        broken.refresh()
        assertEquals(listOf("a"), broken.onAir.map { it.id })
        assertFalse(broken.hasFailed)
    }
}
