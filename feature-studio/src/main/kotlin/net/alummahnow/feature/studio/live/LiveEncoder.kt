package net.alummahnow.feature.studio.live

import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import net.alummahnow.core.bridge.AunLog

internal sealed interface LiveEncoderOutput {
    /** An encoder start's initialization file; it comes before the segments of its run. */
    data class Initialization(val run: Int, val data: ByteArray) : LiveEncoderOutput {
        override fun equals(other: Any?): Boolean =
            other is Initialization && run == other.run && data.contentEquals(other.data)

        override fun hashCode(): Int = 31 * run + data.contentHashCode()
    }

    data class Segment(
        val run: Int,
        val data: ByteArray,
        val durationSeconds: Double,
        val epochMs: Long,
        val bitrate: Int
    ) : LiveEncoderOutput {
        override fun equals(other: Any?): Boolean = other is Segment &&
            run == other.run &&
            data.contentEquals(other.data) &&
            durationSeconds == other.durationSeconds &&
            epochMs == other.epochMs &&
            bitrate == other.bitrate

        override fun hashCode(): Int {
            var result = run
            result = 31 * result + data.contentHashCode()
            result = 31 * result + durationSeconds.hashCode()
            result = 31 * result + epochMs.hashCode()
            result = 31 * result + bitrate
            return result
        }
    }

    /** The encoder failed several times without a segment in between. */
    data object Failed : LiveEncoderOutput
}

internal sealed interface LiveEncoderRunEvent {
    data class Initialization(val data: ByteArray) : LiveEncoderRunEvent
    data class Segment(val data: ByteArray, val durationSeconds: Double, val epochMs: Long, val bitrate: Int) : LiveEncoderRunEvent
    data object DroppedFrame : LiveEncoderRunEvent
    data class Failed(val reason: String) : LiveEncoderRunEvent
}

/** One start of the hardware encoder. Always called on [LiveEncoder]'s single worker thread. */
internal interface LiveEncoderRun {
    fun appendVideo(frame: LiveVideoFrame)
    fun appendAudio(frame: LiveAudioFrame, muted: Boolean)
    fun setBitrate(bitrate: Int)
    fun finish()
}

/** Turns captured frames into fMP4 HLS segments. */
internal interface LiveEncoding {
    fun appendVideo(frame: LiveVideoFrame)
    fun appendAudio(frame: LiveAudioFrame)
    fun setBitrate(bitrate: Int)
    fun setMuted(muted: Boolean)

    /** Closes the segment being made. The next frame starts the encoder again with identical settings. */
    fun interrupt()

    /** Closes the last segment; nothing comes out after this returns. */
    suspend fun finish()

    /** Frames the encoder could not keep up with. */
    val droppedFrames: Int
}

internal typealias EncoderRunFactory = (
    format: LiveFormat,
    bitrate: Int,
    onEvent: (LiveEncoderRunEvent) -> Unit
) -> LiveEncoderRun

/**
 * Coordinates hardware encoder runs. One [LiveEncoderRun] at a time makes segments; an interruption, a hole in the
 * capture timeline, or an error closes it and the next frame starts a new run with identical settings.
 * A slow camera alone need not interrupt audio: fMP4 gives the previous picture its actual duration.
 */
internal class LiveEncoder(
    private val format: LiveFormat,
    private val output: (LiveEncoderOutput) -> Unit,
    private val uptimeMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val makeRun: EncoderRunFactory = { fmt, br, onEvent -> MediaCodecEncoderRun(fmt, br, onEvent) }
) : LiveEncoding {
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "aun-live-encoder").apply { isDaemon = true }
    }

    private val dropped = AtomicInteger(0)
    private val framesWaiting = AtomicInteger(0)

    // Accessed only on `executor`.
    private var bitrate = LiveFormat.MAX_BITRATE
    private var isMuted = false
    private var run: LiveEncoderRun? = null
    private var runCount = 0
    private var isFinished = false
    private var failures = 0
    private var retryAtMs = 0L
    private var lastFrameNs: Long? = null
    private var capturedThroughNs = 0L

    override val droppedFrames: Int get() = dropped.get()

    override fun appendVideo(frame: LiveVideoFrame) {
        // Drop early if the encoder queue is behind so capture never stalls.
        while (true) {
            val current = framesWaiting.get()
            if (current >= MAX_WAITING_FRAMES) {
                dropped.incrementAndGet()
                return
            }
            if (framesWaiting.compareAndSet(current, current + 1)) break
        }
        submitSafe {
            try {
                encodeVideo(frame)
            } finally {
                framesWaiting.decrementAndGet()
            }
        }
    }

    override fun appendAudio(frame: LiveAudioFrame) {
        submitSafe {
            if (!isFinished && run != null) {
                // Only contiguous audio can bridge a late picture. A lone packet after a stall cannot.
                val delta = frame.timestampNs - capturedThroughNs
                if (delta in 1..MAX_CAPTURE_GAP_NS) capturedThroughNs = frame.timestampNs
                run?.appendAudio(frame, isMuted)
            }
        }
    }

    override fun setBitrate(bitrate: Int) {
        submitSafe {
            if (bitrate != this.bitrate) {
                this.bitrate = bitrate
                run?.setBitrate(bitrate)
            }
        }
    }

    override fun setMuted(muted: Boolean) {
        submitSafe { isMuted = muted }
    }

    override fun interrupt() {
        submitSafe { closeRun() }
    }

    override suspend fun finish() {
        suspendCancellableCoroutine { cont ->
            val accepted = submitSafe {
                isFinished = true
                closeRun()
                if (cont.isActive) cont.resume(Unit)
            }
            if (!accepted && cont.isActive) cont.resume(Unit)
        }
        executor.shutdown()
    }

    private fun encodeVideo(frame: LiveVideoFrame) {
        if (isFinished || uptimeMs() < retryAtMs) return
        val timestampNs = frame.timestampNs
        val previous = lastFrameNs
        if (previous != null) {
            val gapSeconds = (timestampNs - previous) / 1_000_000_000.0
            // A camera faster than 30 fps: drop frames closer than 0.7 of a frame period.
            if (gapSeconds >= 0.0 && gapSeconds < MIN_FRAME_SPACING_SECONDS) return
            val captureStalled = timestampNs - capturedThroughNs > MAX_CAPTURE_GAP_NS
            val cameraStalled = gapSeconds > MAX_VIDEO_GAP_SECONDS || gapSeconds < 0.0
            if (run != null && (captureStalled || cameraStalled)) {
                lastFrameNs = null
                closeRun()
                return
            }
        }
        lastFrameNs = timestampNs
        capturedThroughNs = timestampNs
        if (run == null) {
            val number = runCount
            runCount += 1
            run = makeRun(format, bitrate) { event -> handleRunEvent(event, number) }
        }
        run?.appendVideo(frame)
    }

    private fun handleRunEvent(event: LiveEncoderRunEvent, number: Int) {
        when (event) {
            is LiveEncoderRunEvent.Initialization -> output(LiveEncoderOutput.Initialization(number, event.data))
            is LiveEncoderRunEvent.Segment -> {
                failures = 0
                output(LiveEncoderOutput.Segment(number, event.data, event.durationSeconds, event.epochMs, event.bitrate))
            }
            LiveEncoderRunEvent.DroppedFrame -> dropped.incrementAndGet()
            is LiveEncoderRunEvent.Failed -> {
                if (isFinished) return
                AunLog.e("studio.live", "encoder run stopped", null, "reason" to event.reason)
                failures += 1
                retryAtMs = uptimeMs() + FAILURE_RETRY_BASE_MS * failures
                if (failures > MAX_FAILURES) {
                    closeRun()
                    isFinished = true
                    output(LiveEncoderOutput.Failed)
                } else {
                    closeRun()
                }
            }
        }
    }

    private fun closeRun() {
        val current = run ?: return
        run = null
        lastFrameNs = null
        runCatching { current.finish() }
    }

    private fun submitSafe(block: () -> Unit): Boolean = if (executor.isShutdown) {
        false
    } else {
        runCatching { executor.execute(block) }.isSuccess
    }

    companion object {
        private const val MAX_CAPTURE_GAP_NS = 400_000_000L

        /** Even when audio is continuous, a missing picture for over half a segment needs a fresh key frame. */
        private const val MAX_VIDEO_GAP_SECONDS = LiveFormat.SEGMENT_SECONDS / 2
        const val MAX_FAILURES = 5
        const val MAX_WAITING_FRAMES = 6
        const val FAILURE_RETRY_BASE_MS = 500L
        private const val MIN_FRAME_SPACING_SECONDS = 0.7 / LiveFormat.FRAMES_PER_SECOND
    }
}
