package net.alummahnow.feature.studio.live

import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.LiveRefusal
import net.alummahnow.core.bridge.studio.StudioError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** End-to-end state machine tests for [LiveBroadcaster]. */
class LiveBroadcasterTest {
    private val clock = LiveTestClock()
    private val camera = FakeFrameSource()
    private val edge = FakeEdge(clock)
    private val foreground = RecordingForegroundController()
    private val encoders = CopyOnWriteArrayList<FakeEncoder>()

    private fun broadcaster(
        service: FakeLiveBroadcastService = FakeLiveBroadcastService(),
        source: FakeFrameSource = camera,
        nowMs: () -> Long = System::currentTimeMillis
    ): LiveBroadcaster = LiveBroadcaster(
        source = source,
        service = service,
        edge = edge,
        numbers = MemoryLiveNumbers(),
        foreground = foreground,
        report = {},
        nowMs = nowMs,
        uptimeSeconds = { clock.seconds },
        pauseSeconds = { delay((it * 10.0).toLong().coerceAtLeast(1L)) },
        makeEncoder = { _, output -> FakeEncoder(output).also { encoders += it } },
        dispatcher = Dispatchers.Default
    )

    private suspend fun eventually(timeoutMs: Long = 5_000L, predicate: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return true
            delay(5)
        }
        return predicate()
    }

    private suspend fun goOnAir(live: LiveBroadcaster): FakeEncoder {
        live.goLive(streamId = "s1", title = "Evening adhkar")
        val encoder = encoders.last()
        encoder.emitInit(0)
        encoder.emitSegment(0)
        assertTrue(eventually { live.state.value == LiveBroadcasterState.Live })
        return encoder
    }

    @Test
    fun `full lifecycle from idle to preview to live to ended with foreground service`() = runBlocking {
        var now = 1_797_811_200_000L
        val service = FakeLiveBroadcastService()
        val live = broadcaster(service, nowMs = { now })

        assertEquals(LiveBroadcasterState.Idle, live.state.value)
        live.openCamera()
        assertEquals(LiveBroadcasterState.Previewing, live.state.value)
        assertEquals(2, live.cameras.value.size)
        assertTrue(live.canSwitchCamera)
        assertEquals(2, live.microphones.value.size)
        assertTrue(live.hasTorch.value)
        assertTrue(encoders.isEmpty())

        live.goLive(streamId = "s1", title = "Evening adhkar")
        assertEquals(LiveBroadcasterState.Preparing, live.state.value)
        assertEquals(0L, live.elapsedSeconds(now))
        assertTrue(foreground.events.any { it.startsWith("start:Evening adhkar:") })

        val encoder = encoders.last()
        encoder.emitInit(0)
        encoder.emitSegment(0)
        assertTrue(eventually { live.state.value == LiveBroadcasterState.Live })
        assertNotNull(live.startedAtMs.value)
        assertEquals(65L, live.elapsedSeconds(now + 65_000L))

        // Weak connection check when bitrate steps down.
        edge.script(FakeEdge.Reply.Slow(2.5))
        encoder.emitSegment(0)
        assertTrue(eventually { live.health.value.level == LiveHealth.Level.REDUCED })
        assertTrue(eventually { encoder.bitrates.contains(LiveBitrate.STEPS[1]) })

        now += 120_000L
        encoder.emitSegment(0)
        live.end()
        assertEquals(LiveBroadcasterState.Ended(byCreator = true), live.state.value)
        assertTrue(encoder.finished.get())
        assertEquals(3, edge.segments.size)
        assertEquals(1, service.ended.get())
        assertEquals(120L, live.elapsedSeconds(now + 999_000L))
        assertEquals("stop", foreground.events.last())

        live.closeCamera()
        assertNull(camera.handler.get())
    }

    @Test
    fun `rtmp ingest fails before encoder starts and stops foreground service`() = runBlocking {
        val live = broadcaster(FakeLiveBroadcastService(listOf(Result.success(FakeEdge.ingest(transport = "rtmp")))))
        live.goLive("s1")
        assertEquals(LiveBroadcasterState.Failed(LiveFailure.NotFromThisDevice), live.state.value)
        assertTrue(encoders.isEmpty())
        assertTrue(edge.requests.isEmpty())
        assertEquals("stop", foreground.events.last())
    }

    @Test
    fun `api refusal surfaces reason and stops foreground service`() = runBlocking {
        val refusal = StudioError.UpgradeRequired("live")
        val live = broadcaster(FakeLiveBroadcastService(listOf(Result.failure(refusal))))
        live.goLive("s1")
        assertEquals(LiveBroadcasterState.Failed(LiveFailure.Refused(refusal)), live.state.value)
        assertEquals("stop", foreground.events.last())
    }

    @Test
    fun `camera permission denied fails before calling server`() = runBlocking {
        val service = FakeLiveBroadcastService()
        val live = broadcaster(service, source = FakeFrameSource(failure = LiveSourceFailure.CameraDenied))
        live.goLive("s1")
        assertEquals(LiveBroadcasterState.Failed(LiveFailure.Source(LiveSourceFailure.CameraDenied)), live.state.value)
        assertEquals(0, service.asked.get())
    }

    @Test
    fun `lost connection enters Reconnecting and recovers to Live`() = runBlocking {
        val live = broadcaster()
        val encoder = goOnAir(live)
        edge.always(FakeEdge.Reply.None)
        encoder.emitSegment(0)
        assertTrue(eventually { live.state.value == LiveBroadcasterState.Reconnecting })
        edge.always(FakeEdge.Reply.Status(201))
        assertTrue(eventually { live.state.value == LiveBroadcasterState.Live })
        assertEquals(2, edge.segments.size)
        live.end()
    }

    @Test
    fun `audio focus or camera interruption pauses encoder and resumes with init_1 and discontinuity`() = runBlocking {
        val service = FakeLiveBroadcastService()
        val live = broadcaster(service)
        val encoder = goOnAir(live)

        camera.emit(LiveSourceEvent.Interrupted(LiveInterruption.IN_USE_ELSEWHERE))
        assertTrue(eventually { live.state.value == LiveBroadcasterState.Interrupted(LiveInterruption.IN_USE_ELSEWHERE) })
        assertEquals(1, encoder.interruptions.get())
        assertEquals(0, service.ended.get())
        val sent = encoder.videoFrames.get()
        camera.emit(LiveSourceEvent.Video(testFrame(4, 4, 0)))
        assertEquals("a paused stream shows nothing the camera sees", sent, encoder.videoFrames.get())

        camera.emit(LiveSourceEvent.Resumed)
        assertTrue(eventually { live.state.value == LiveBroadcasterState.Live })
        camera.emit(LiveSourceEvent.Video(testFrame(4, 4, 0)))
        assertEquals(sent + 1, encoder.videoFrames.get())
        encoder.emitInit(1)
        encoder.emitSegment(1)
        assertTrue(eventually { edge.requests.contains("720/init_1.mp4") })

        live.end()
        assertTrue(edge.text("720/index.m3u8").contains("#EXT-X-DISCONTINUITY"))
    }

    @Test
    fun `410 ended elsewhere stops encoder without calling endLiveStream`() = runBlocking {
        val service = FakeLiveBroadcastService()
        val live = broadcaster(service)
        val encoder = goOnAir(live)
        edge.always(FakeEdge.Reply.Status(410))
        encoder.emitSegment(0)
        assertTrue(eventually { live.state.value == LiveBroadcasterState.Ended(byCreator = false) })
        assertTrue(eventually { encoder.finished.get() })
        assertEquals(0, service.ended.get())
    }

    @Test
    fun `refused key and encoder failure stop stream cleanly`() = runBlocking {
        val live1 = broadcaster()
        val enc1 = goOnAir(live1)
        edge.always(FakeEdge.Reply.Status(403))
        enc1.emitSegment(0)
        assertTrue(eventually { live1.state.value == LiveBroadcasterState.Failed(LiveFailure.KeyRefused) })

        edge.always(FakeEdge.Reply.Status(201))
        val live2 = broadcaster()
        val enc2 = goOnAir(live2)
        enc2.output(LiveEncoderOutput.Failed)
        assertTrue(eventually { live2.state.value == LiveBroadcasterState.Failed(LiveFailure.Encoder) })
    }

    @Test
    fun `camera fatal failure fails stream and can be reopened`() = runBlocking {
        val live = broadcaster()
        goOnAir(live)
        camera.emit(LiveSourceEvent.Failed(LiveSourceFailure.System(-1)))
        assertTrue(eventually { live.state.value == LiveBroadcasterState.Failed(LiveFailure.Source(LiveSourceFailure.System(-1))) })
        assertTrue(eventually { camera.handler.get() == null })
        live.openCamera()
        assertEquals(LiveBroadcasterState.Previewing, live.state.value)
    }

    @Test
    fun `mute torch switch camera and select microphone work`() = runBlocking {
        val live = broadcaster()
        live.setMuted(true)
        val encoder = goOnAir(live)
        assertTrue(encoder.muted.get())
        live.setMuted(false)
        assertFalse(encoder.muted.get())

        live.setTorchEnabled(true)
        assertTrue(live.isTorchEnabled.value)

        assertEquals("back", live.camera.value?.id)
        live.switchCamera()
        assertEquals("front", live.camera.value?.id)
        assertFalse(live.hasTorch.value)
        assertFalse(live.isTorchEnabled.value)

        live.selectMicrophone(LiveDevice("headset", "Headset"))
        assertEquals("headset", live.microphone.value?.id)

        live.end()
    }

    @Test
    fun `end retries transient failures and EndNotConfirmed can be retried`() = runBlocking {
        val transient = CoreError.Network(IOException("offline"))
        val service1 = FakeLiveBroadcastService(endErrors = listOf(transient, transient, null))
        val live1 = broadcaster(service1)
        val enc1 = goOnAir(live1)
        edge.always(FakeEdge.Reply.None)
        enc1.emitSegment(0)
        live1.end()
        assertEquals(LiveBroadcasterState.Ended(byCreator = true), live1.state.value)
        assertEquals(3, service1.ended.get())

        edge.always(FakeEdge.Reply.Status(201))
        val service2 = FakeLiveBroadcastService(endErrors = listOf(StudioError.Forbidden(), null))
        val live2 = broadcaster(service2)
        goOnAir(live2)
        live2.end()
        assertEquals(LiveBroadcasterState.Failed(LiveFailure.EndNotConfirmed), live2.state.value)
        live2.end()
        assertEquals(LiveBroadcasterState.Ended(byCreator = true), live2.state.value)
    }

    @Test
    fun `end after a failure on air tells the server the stream is over`() = runBlocking {
        val service = FakeLiveBroadcastService()
        val live = broadcaster(service)
        goOnAir(live)
        camera.emit(LiveSourceEvent.Failed(LiveSourceFailure.System(-1)))
        assertTrue(eventually { live.state.value is LiveBroadcasterState.Failed })
        assertEquals(0, service.ended.get())
        live.end()
        assertEquals(LiveBroadcasterState.Ended(byCreator = true), live.state.value)
        assertEquals(1, service.ended.get())
    }

    @Test
    fun `a stream deleted in the meantime counts as ended`() = runBlocking {
        val live = broadcaster(FakeLiveBroadcastService(endErrors = listOf(CoreError.NotFound("s1"))))
        goOnAir(live)
        live.end()
        assertEquals(LiveBroadcasterState.Ended(byCreator = true), live.state.value)
    }

    @Test
    fun `after an ended stream reset goes back to the preview and a new stream starts from zero`() = runBlocking {
        val live = broadcaster()
        goOnAir(live)
        live.reset()
        assertEquals("nothing is reset on air", LiveBroadcasterState.Live, live.state.value)
        live.end()
        live.openCamera()
        assertEquals(LiveBroadcasterState.Ended(byCreator = true), live.state.value)
        live.reset()
        assertEquals(LiveBroadcasterState.Previewing, live.state.value)
        assertNull(live.startedAtMs.value)
        goOnAir(live)
        live.end()
        live.closeCamera()
        live.reset()
        assertEquals(LiveBroadcasterState.Idle, live.state.value)
    }

    @Test
    fun `a foreground service the system refuses is a failure and nothing is sent`() = runBlocking {
        foreground.isAllowed = false
        val service = FakeLiveBroadcastService()
        val live = broadcaster(service)
        live.goLive("s1")
        assertEquals(LiveBroadcasterState.Failed(LiveFailure.AppNotOpen), live.state.value)
        assertEquals(0, service.asked.get())
        assertTrue(encoders.isEmpty())
    }

    @Test
    fun `a busy live server is asked again, a refusal is not`() {
        assertTrue(LiveSender.isTransientApiError(StudioError.LiveRefused(LiveRefusal.BUSY)))
        assertTrue(LiveSender.isTransientApiError(StudioError.LiveRefused(LiveRefusal.PROVIDER)))
        assertFalse(LiveSender.isTransientApiError(StudioError.LiveRefused(LiveRefusal.TERMS)))
    }
}
