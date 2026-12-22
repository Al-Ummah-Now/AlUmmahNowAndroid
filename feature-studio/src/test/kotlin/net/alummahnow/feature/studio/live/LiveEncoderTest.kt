package net.alummahnow.feature.studio.live

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verifies [LiveEncoder] restart rules, identical settings across runs, frame drops, and error backoff. */
class LiveEncoderTest {
    private class StubRun(
        val format: LiveFormat,
        val initialBitrate: Int,
        val onEvent: (LiveEncoderRunEvent) -> Unit
    ) : LiveEncoderRun {
        val videos = CopyOnWriteArrayList<Long>()
        val audios = CopyOnWriteArrayList<Boolean>()
        val bitrates = CopyOnWriteArrayList<Int>()

        @Volatile
        var finished = false

        override fun appendVideo(frame: LiveVideoFrame) {
            videos += frame.timestampNs
        }

        override fun appendAudio(frame: LiveAudioFrame, muted: Boolean) {
            audios += muted
        }

        override fun setBitrate(bitrate: Int) {
            bitrates += bitrate
        }

        override fun finish() {
            finished = true
        }
    }

    private fun frame(timestampMs: Long): LiveVideoFrame = LiveVideoFrame(
        width = 4,
        height = 4,
        rotationDegrees = 0,
        timestampNs = timestampMs * 1_000_000L,
        y = ByteArray(16),
        u = ByteArray(4),
        v = ByteArray(4),
        yRowStride = 4,
        uvRowStride = 2,
        uvPixelStride = 1
    )

    private fun audio(timestampMs: Long): LiveAudioFrame =
        LiveAudioFrame(ShortArray(64), sampleRate = 48_000, channelCount = 1, timestampNs = timestampMs * 1_000_000L)

    @Test
    fun `gap over 400ms and interrupt start new encoder run with identical format and bitrate`() = runTest {
        val runs = CopyOnWriteArrayList<StubRun>()
        val outputs = CopyOnWriteArrayList<LiveEncoderOutput>()
        val uptime = AtomicLong(1_000L)
        val format = LiveFormat(isUpright = true)

        val encoder = LiveEncoder(
            format = format,
            output = { outputs += it },
            uptimeMs = { uptime.get() },
            makeRun = { fmt, br, onEvent ->
                StubRun(fmt, br, onEvent).also { runs += it }
            }
        )

        encoder.setBitrate(1_800_000)
        encoder.setMuted(true)
        encoder.appendVideo(frame(0))
        encoder.appendVideo(frame(10)) // < 23.3 ms: dropped by 30 fps cap
        encoder.appendVideo(frame(34))
        encoder.appendAudio(audio(34))

        // Gap > 400 ms closes run 0; the following frame opens run 1.
        encoder.appendVideo(frame(500))
        encoder.appendVideo(frame(534))

        // Explicit interrupt closes run 1; next frame opens run 2.
        encoder.interrupt()
        encoder.appendVideo(frame(600))

        encoder.finish()

        assertEquals(3, runs.size)
        assertTrue(runs.all { it.format == format })
        assertTrue(runs.all { it.initialBitrate == 1_800_000 })
        assertTrue(runs.all { it.finished })
        assertEquals(listOf(0L, 34_000_000L), runs[0].videos.toList())
        assertEquals(listOf(true), runs[0].audios.toList())
        assertEquals(listOf(534_000_000L), runs[1].videos.toList())
        assertEquals(listOf(600_000_000L), runs[2].videos.toList())
    }

    @Test
    fun `slow camera with continuing audio keeps a single timeline instead of one frame per run`() = runTest {
        val runs = CopyOnWriteArrayList<StubRun>()
        val encoder = LiveEncoder(
            format = LiveFormat(isUpright = true),
            output = {},
            makeRun = { fmt, br, onEvent -> StubRun(fmt, br, onEvent).also { runs += it } }
        )
        encoder.appendVideo(frame(0))
        repeat(4) { index ->
            repeat(25) { packet -> encoder.appendAudio(audio(index * 500L + packet * 20L)) }
            encoder.appendVideo(frame((index + 1) * 500L))
        }
        encoder.finish()

        assertEquals(1, runs.size)
        assertEquals((0L..4L).map { it * 500_000_000L }, runs.single().videos.toList())
        assertEquals(100, runs.single().audios.size)
    }

    @Test
    fun `late audio cannot bridge a capture stall and continuous audio cannot hide camera loss`() = runTest {
        val runs = CopyOnWriteArrayList<StubRun>()
        val encoder = LiveEncoder(
            format = LiveFormat(isUpright = true),
            output = {},
            makeRun = { fmt, br, onEvent -> StubRun(fmt, br, onEvent).also { runs += it } }
        )
        encoder.appendVideo(frame(0))
        encoder.appendAudio(audio(480))
        encoder.appendVideo(frame(500))
        encoder.appendVideo(frame(534))
        repeat(60) { encoder.appendAudio(audio(534 + it * 20L)) }
        encoder.appendVideo(frame(1_734))
        encoder.appendVideo(frame(1_768))
        encoder.finish()

        assertEquals(3, runs.size)
        assertTrue(runs.all { it.finished })
    }

    @Test
    fun `consecutive failures back off and emit Failed after maxFailures`() = runTest {
        val runs = CopyOnWriteArrayList<StubRun>()
        val outputs = CopyOnWriteArrayList<LiveEncoderOutput>()
        val uptime = AtomicLong(0L)

        val encoder = LiveEncoder(
            format = LiveFormat(isUpright = false),
            output = { outputs += it },
            uptimeMs = { uptime.get() },
            makeRun = { fmt, br, onEvent ->
                val run = StubRun(fmt, br, onEvent)
                runs += run
                run
            }
        )

        var ts = 0L
        repeat(LiveEncoder.MAX_FAILURES + 1) { attempt ->
            encoder.appendVideo(frame(ts))
            ts += 34L
            // Wait for run creation then fail it.
            val deadline = System.currentTimeMillis() + 2_000L
            while (runs.size <= attempt && System.currentTimeMillis() < deadline) Thread.sleep(5)
            runs[attempt].onEvent(LiveEncoderRunEvent.Failed("codec error"))
            // Advance uptime past 500ms * failures backoff.
            uptime.addAndGet(LiveEncoder.FAILURE_RETRY_BASE_MS * (attempt + 2))
        }
        encoder.finish()

        assertTrue(outputs.contains(LiveEncoderOutput.Failed))
    }

    @Test
    fun `run events propagate initialization segment and dropped frames`() = runTest {
        val runs = CopyOnWriteArrayList<StubRun>()
        val outputs = CopyOnWriteArrayList<LiveEncoderOutput>()
        val encoder = LiveEncoder(
            format = LiveFormat(isUpright = false),
            output = { outputs += it },
            makeRun = { fmt, br, onEvent -> StubRun(fmt, br, onEvent).also { runs += it } }
        )
        encoder.appendVideo(frame(0))
        val deadline = System.currentTimeMillis() + 2_000L
        while (runs.isEmpty() && System.currentTimeMillis() < deadline) Thread.sleep(5)
        runs[0].onEvent(LiveEncoderRunEvent.Initialization(byteArrayOf(1, 2)))
        runs[0].onEvent(LiveEncoderRunEvent.Segment(byteArrayOf(3, 4), 2.0, 1000L, LiveFormat.MAX_BITRATE))
        runs[0].onEvent(LiveEncoderRunEvent.DroppedFrame)
        encoder.finish()

        assertEquals(1, encoder.droppedFrames)
        assertEquals(2, outputs.size)
        assertTrue(outputs[0] is LiveEncoderOutput.Initialization)
        assertTrue(outputs[1] is LiveEncoderOutput.Segment)
    }
}
