package net.alummahnow.feature.studio.live

import java.io.IOException
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.LiveIngest
import net.alummahnow.core.bridge.studio.StudioError

/** Why a stream from this device stopped, or could not start. */
sealed interface LiveFailure {
    /** The server's settings are for another encoder: one is on air already, or the server takes no streams from apps. */
    data object NotFromThisDevice : LiveFailure

    /** The server refused the stream key, also after the settings were read again. */
    data object KeyRefused : LiveFailure

    /** The API refused (not in the tier, terms, removed, network). */
    data class Refused(val error: Throwable) : LiveFailure

    /** The live server refused a file for good. */
    data class Rejected(val status: Int) : LiveFailure

    /** Capture permission or hardware failure. */
    data class Source(val failure: LiveSourceFailure) : LiveFailure

    /** The system did not let the stream start, because the app was no longer on the screen. */
    data object AppNotOpen : LiveFailure

    /** The device's encoder failed again and again. */
    data object Encoder : LiveFailure

    /** Sending stopped, but the server has not confirmed the end. Calling `end()` tries again. */
    data object EndNotConfirmed : LiveFailure
}

/** What the sender knows, after every change. */
data class LiveSenderStatus(
    /** The first playlist is stored: people can watch. */
    val isOnAir: Boolean = false,
    val isReconnecting: Boolean = false,
    val queuedSeconds: Double = 0.0,
    val droppedSegments: Int = 0,
    val bitrate: Int = LiveFormat.MAX_BITRATE,
    /** Bits per second the last segment was sent with. */
    val uplink: Int = 0
)

/**
 * Sends the encoder's output to the live edge, in the order the contract asks for: `master.m3u8`, the initialization
 * file, a segment, and only then the playlist that lists it. One request at a time.
 */
internal class LiveSender private constructor(
    initialIngest: LiveIngest,
    private val format: LiveFormat,
    private val deps: Dependencies
) {
    sealed interface Outcome {
        /** Everything was sent after [finish]. */
        data object Finished : Outcome
        data object EndedElsewhere : Outcome
        data class Failed(val failure: LiveFailure) : Outcome
        data object Cancelled : Outcome
    }

    data class Dependencies(
        val edge: LiveEdgeSender,
        /** Reads the ingest settings again; null when the stream is over. */
        val refresh: suspend () -> LiveIngest?,
        val numbers: LiveNumberStore,
        val nowMs: () -> Long = System::currentTimeMillis,
        /** A monotonic clock in seconds for durations that never jumps. */
        val uptimeSeconds: () -> Double = { System.nanoTime() / 1_000_000_000.0 },
        val pauseSeconds: suspend (Double) -> Unit = { delay((it * 1000.0).toLong()) },
        val report: (LiveRequestFailure) -> Unit = LiveRequestFailure::log,
        val onStatus: (LiveSenderStatus) -> Unit = {}
    )

    private sealed interface Step {
        data object Main : Step
        data class Initialization(val run: Int, val number: Int, val data: ByteArray) : Step
        data class Segment(val segment: LiveSegment, val initName: String) : Step
        data object Playlist : Step
    }

    private sealed interface Answer {
        data class Stored(val seconds: Double) : Answer
        data object Ended : Answer
        data object Refused : Answer
        data class Rejected(val status: Int) : Answer
        data object Unavailable : Answer
        data object Cancelled : Answer
    }

    private val mutex = Mutex()
    private val wake = Channel<Unit>(Channel.CONFLATED)

    private var ingest: LiveIngest = initialIngest
    private val queue = LiveSegmentQueue()
    private val segmentNumbers = LiveSegmentNumbers()
    private val bitrate = LiveBitrate()
    private var stored: LiveNumbers? = deps.numbers.numbers(initialIngest.sessionId)
    private var playlist: LivePlaylist = LivePlaylist(continues = stored != null)

    /** Initialization data by encoder start, and the names of those the server has. */
    private val initializations = mutableMapOf<Int, ByteArray>()
    private val initNames = mutableMapOf<Int, String>()
    private var needsMain = true
    private var needsPlaylist = false

    /** The settings were read again and nothing has been stored since. */
    private var hasRefreshed = false
    private var failures = 0
    private var isFinishing = false

    @Volatile
    var status: LiveSenderStatus = LiveSenderStatus()
        private set

    suspend fun addInitialization(data: ByteArray, run: Int) {
        mutex.withLock { initializations[run] = data }
    }

    suspend fun addSegment(data: ByteArray, run: Int, durationSeconds: Double, epochMs: Long, bitrate: Int) {
        val snapshot = mutex.withLock {
            val number = segmentNumbers.next(run = run, nowEpochMs = deps.nowMs(), storedSegment = stored?.segment)
            queue.append(LiveSegment(number, run, data, durationSeconds, epochMs, bitrate))
            publishLocked()
        }
        deps.onStatus(snapshot)
        wake.trySend(Unit)
    }

    /** No more segments come: [run] returns once the queue is empty. */
    suspend fun finish() {
        mutex.withLock { isFinishing = true }
        wake.trySend(Unit)
    }

    suspend fun run(): Outcome {
        while (true) {
            val step = mutex.withLock { nextStepLocked() }
            if (step == null) {
                val done = mutex.withLock { isFinishing && nextStepLocked() == null }
                if (done) return Outcome.Finished
                try {
                    wake.receive()
                } catch (_: CancellationException) {
                    return Outcome.Cancelled
                }
                continue
            }
            if (step is Step.Initialization && (step.number > LiveFiles.MAX_INIT_NUMBER || step.data.isEmpty())) {
                return Outcome.Failed(LiveFailure.Encoder)
            }
            val outcome = handleStepResult(step, send(step))
            if (outcome != null) return outcome
        }
    }

    private suspend fun handleStepResult(step: Step, answer: Answer): Outcome? = when (answer) {
        is Answer.Stored -> {
            val snapshot = mutex.withLock { completedLocked(step, answer.seconds) }
            deps.onStatus(snapshot)
            null
        }
        Answer.Ended -> Outcome.EndedElsewhere
        is Answer.Rejected -> Outcome.Failed(LiveFailure.Rejected(answer.status))
        Answer.Cancelled -> Outcome.Cancelled
        Answer.Unavailable -> {
            waitToRetry()
            null
        }
        Answer.Refused -> readSettingsAgain()
    }

    private fun nextStepLocked(): Step? = when {
        needsMain && (needsPlaylist || queue.first != null) -> Step.Main
        needsPlaylist -> Step.Playlist
        else -> {
            val segment = queue.first
            if (segment == null) {
                null
            } else {
                val name = initNames[segment.run]
                if (name != null) {
                    Step.Segment(segment, name)
                } else {
                    val number = (stored?.initialization ?: -1) + 1
                    Step.Initialization(segment.run, number, initializations[segment.run] ?: ByteArray(0))
                }
            }
        }
    }

    private suspend fun send(step: Step): Answer {
        val (path, data, activeIngest) = mutex.withLock {
            val payload = when (step) {
                Step.Main -> LiveFiles.MAIN to format.mainPlaylist.toByteArray(StandardCharsets.UTF_8)
                Step.Playlist -> "${LiveFormat.RENDITION}/${LiveFiles.PLAYLIST}" to playlist.text.toByteArray(StandardCharsets.UTF_8)
                is Step.Initialization -> "${LiveFormat.RENDITION}/${LiveFiles.initialization(step.number)}" to step.data
                is Step.Segment -> {
                    queue.isSending = true
                    "${LiveFormat.RENDITION}/${LiveFiles.segment(step.segment.number)}" to step.segment.data
                }
            }
            Triple(payload.first, payload.second, ingest)
        }
        val url = activeIngest.fileUrl(path) ?: return Answer.Rejected(HTTP_BAD_REQUEST)
        val key = activeIngest.streamKey
        val start = deps.uptimeSeconds()
        return try {
            val contentType = if (path.endsWith(".m3u8")) MIME_HLS else MIME_MP4
            val reply = deps.edge.put(data, url, contentType)
            val elapsed = deps.uptimeSeconds() - start
            classifyReply(url, reply, elapsed, key)
        } catch (error: LiveNoAnswer) {
            deps.report(LiveRequestFailure.create(url, null, "no answer (${error.reason})", key))
            val took = deps.uptimeSeconds() - start
            if (step is Step.Segment && took > step.segment.durationSeconds) {
                val snapshot = mutex.withLock {
                    adjustBitrateLocked(step.segment, took)
                    publishLocked()
                }
                deps.onStatus(snapshot)
            }
            Answer.Unavailable
        } catch (_: CancellationException) {
            Answer.Cancelled
        } finally {
            mutex.withLock { queue.isSending = false }
        }
    }

    private fun classifyReply(
        url: String,
        reply: LiveEdgeReply,
        elapsedSeconds: Double,
        key: net.alummahnow.core.bridge.studio.LiveStreamKey
    ): Answer = when (reply.status) {
        HTTP_CREATED -> Answer.Stored(elapsedSeconds)
        HTTP_GONE -> Answer.Ended
        else -> {
            val text = String(reply.body, StandardCharsets.UTF_8)
            deps.report(LiveRequestFailure.create(url, reply.status, text, key))
            when (reply.status) {
                HTTP_FORBIDDEN, HTTP_NOT_FOUND -> Answer.Refused
                // 408 and 429 ask to come back later. Another 2xx or a 3xx is not the edge but a Wi-Fi sign-in page.
                HTTP_TIMEOUT, HTTP_TOO_MANY, in 200..399, in 500..599 -> Answer.Unavailable
                else -> Answer.Rejected(reply.status)
            }
        }
    }

    private fun completedLocked(step: Step, seconds: Double): LiveSenderStatus {
        failures = 0
        when (step) {
            Step.Main -> needsMain = false
            is Step.Initialization -> {
                initNames[step.run] = LiveFiles.initialization(step.number)
                saveLocked(LiveNumbers(segment = stored?.segment ?: 0L, initialization = step.number))
            }
            is Step.Segment -> {
                queue.removeFirst()
                hasRefreshed = false
                playlist.add(step.segment.number, step.segment.durationSeconds, step.segment.epochMs, step.initName)
                needsPlaylist = true
                saveLocked(LiveNumbers(segment = step.segment.number, initialization = stored?.initialization ?: 0))
                // Earlier encoder starts are not needed again: their segments are sent or dropped.
                initializations.keys.removeAll { it < step.segment.run }
                val uplinkBps = ((step.segment.data.size * 8.0) / maxOf(seconds, 0.001)).toInt()
                status = status.copy(uplink = uplinkBps)
                adjustBitrateLocked(step.segment, seconds)
            }
            Step.Playlist -> {
                needsPlaylist = false
                status = status.copy(isOnAir = true, isReconnecting = false)
            }
        }
        return publishLocked()
    }

    private fun saveLocked(numbers: LiveNumbers) {
        stored = numbers
        deps.numbers.save(numbers, ingest.sessionId)
    }

    private fun adjustBitrateLocked(segment: LiveSegment, tookSeconds: Double) {
        bitrate.sent(segment, tookSeconds = tookSeconds, waitingSeconds = queue.seconds)
        status = status.copy(bitrate = bitrate.current)
    }

    /** 1, 2, 4, then every 5 s. `master.m3u8` goes first again: small, so it also checks cheaply that the edge is back. */
    private suspend fun waitToRetry() {
        val (snapshot, waitSeconds) = mutex.withLock {
            status = status.copy(isReconnecting = true)
            needsMain = true
            failures += 1
            val backoff = minOf(MAX_BACKOFF_SECONDS, (1 shl minOf(failures - 1, 3)).toDouble())
            publishLocked() to backoff
        }
        deps.onStatus(snapshot)
        try {
            deps.pauseSeconds(waitSeconds)
        } catch (_: CancellationException) {
            // Checked on next loop / caller cancellation.
        }
    }

    /** 403 or 404: the key may have been replaced. Once, until a segment is stored again. */
    @Suppress("TooGenericExceptionCaught") // Any API or transport error from refresh is classified as transient or refusal.
    private suspend fun readSettingsAgain(): Outcome? {
        if (mutex.withLock { hasRefreshed }) return Outcome.Failed(LiveFailure.KeyRefused)
        return try {
            val fresh = deps.refresh() ?: return Outcome.EndedElsewhere
            if (fresh.folderUrl == null) return Outcome.Failed(LiveFailure.NotFromThisDevice)
            mutex.withLock {
                if (fresh.sessionId != ingest.sessionId) {
                    // Another session starts empty: every file goes there again.
                    stored = deps.numbers.numbers(fresh.sessionId)
                    playlist = LivePlaylist(continues = stored != null)
                    initNames.clear()
                    needsPlaylist = false
                }
                ingest = fresh
                needsMain = true
                hasRefreshed = true
            }
            null
        } catch (_: CancellationException) {
            Outcome.Cancelled
        } catch (error: Throwable) {
            if (!isTransientApiError(error)) {
                Outcome.Failed(LiveFailure.Refused(error))
            } else {
                waitToRetry()
                null
            }
        }
    }

    private fun publishLocked(): LiveSenderStatus {
        val next = status.copy(queuedSeconds = queue.seconds, droppedSegments = queue.dropped)
        status = next
        return next
    }

    companion object {
        private const val MIME_HLS = "application/vnd.apple.mpegurl"
        private const val MIME_MP4 = "video/mp4"
        private const val HTTP_CREATED = 201
        private const val HTTP_BAD_REQUEST = 400
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_NOT_FOUND = 404
        private const val HTTP_TIMEOUT = 408
        private const val HTTP_GONE = 410
        private const val HTTP_TOO_MANY = 429
        private const val MAX_BACKOFF_SECONDS = 5.0

        fun create(ingest: LiveIngest, format: LiveFormat, deps: Dependencies): LiveSender? =
            if (ingest.folderUrl == null) null else LiveSender(ingest, format, deps)

        fun isTransientApiError(error: Throwable): Boolean = when (error) {
            is CoreError.Network -> true
            is CoreError.Http -> error.code == HTTP_TIMEOUT || error.code == HTTP_TOO_MANY || error.code >= 500
            is StudioError.LiveRefused -> error.reason.isPassing
            is IOException -> true
            else -> false
        }
    }
}
