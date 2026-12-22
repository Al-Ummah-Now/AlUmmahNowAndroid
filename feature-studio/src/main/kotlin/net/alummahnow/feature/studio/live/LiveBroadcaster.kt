package net.alummahnow.feature.studio.live

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.LiveBroadcastService
import net.alummahnow.core.bridge.studio.LiveIngest

/** How the stream is doing, for the page that shows it. */
data class LiveHealth(
    /** Bits per second the encoder aims for. */
    val bitrate: Int = LiveFormat.MAX_BITRATE,
    /** Bits per second the last segment was sent with; 0 before the first. */
    val uplink: Int = 0,
    /** Seconds of video waiting in memory. */
    val queuedSeconds: Double = 0.0,
    /** Two-second segments viewers will never get, because the connection was away for too long. */
    val droppedSegments: Int = 0,
    val droppedFrames: Int = 0
) {
    enum class Level { GOOD, REDUCED, POOR }

    val level: Level
        get() = when {
            queuedSeconds >= LiveSegmentQueue.LIMIT_SECONDS / 3.0 -> Level.POOR
            bitrate < LiveFormat.MAX_BITRATE -> Level.REDUCED
            else -> Level.GOOD
        }
}

/** High-level state of the broadcast engine, covering preview, setup, on air, weak connection, end and ended. */
sealed interface LiveBroadcasterState {
    data object Idle : LiveBroadcasterState

    /** The camera is open and nothing is sent. */
    data object Previewing : LiveBroadcasterState

    /** Reading settings, starting the encoder and sending the first segment. */
    data object Preparing : LiveBroadcasterState

    data object Live : LiveBroadcasterState

    /** The server or the network does not answer; video waits in memory. */
    data object Reconnecting : LiveBroadcasterState

    /** Camera or microphone was interrupted; the stream stays on air and continues on resume. */
    data class Interrupted(val reason: LiveInterruption) : LiveBroadcasterState

    /** The last segments are being drained and the server is being notified. */
    data object Ending : LiveBroadcasterState

    /** [byCreator] is false when the stream was ended somewhere else (`410`). */
    data class Ended(val byCreator: Boolean) : LiveBroadcasterState

    data class Failed(val failure: LiveFailure) : LiveBroadcasterState
}

/** Coordinates the Android foreground service while a stream is active. */
interface LiveForegroundController {
    /** False when the system does not allow it now, such as when the app is no longer on the screen. */
    fun start(broadcaster: LiveBroadcaster, title: String, state: LiveBroadcasterState): Boolean
    fun update(title: String, state: LiveBroadcasterState)
    fun stop(broadcaster: LiveBroadcaster)
}

object NoOpLiveForegroundController : LiveForegroundController {
    override fun start(broadcaster: LiveBroadcaster, title: String, state: LiveBroadcasterState) = true
    override fun update(title: String, state: LiveBroadcasterState) = Unit
    override fun stop(broadcaster: LiveBroadcaster) = Unit
}

internal typealias EncoderFactory = (format: LiveFormat, output: (LiveEncoderOutput) -> Unit) -> LiveEncoding

/**
 * Goes live from this device (`docs/live-broadcast/APP-GO-LIVE.md`): the camera, the encoder, the sender, and the
 * foreground service together, and the state flows a page observes.
 *
 * Call [openCamera] first for the preview; then [goLive], and [end] when the creator ends it. Leaving the app keeps
 * the stream on air via [LiveBroadcastService]; camera or audio focus loss pauses encoding as [LiveBroadcasterState.Interrupted]
 * without ending the stream and resumes automatically.
 */
class LiveBroadcaster internal constructor(
    private val source: LiveFrameSource,
    private val service: LiveBroadcastService,
    private val edge: LiveEdgeSender,
    private val numbers: LiveNumberStore,
    private val foreground: LiveForegroundController = NoOpLiveForegroundController,
    private val report: (LiveRequestFailure) -> Unit = LiveRequestFailure::log,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val uptimeSeconds: () -> Double = { System.nanoTime() / 1_000_000_000.0 },
    private val pauseSeconds: suspend (Double) -> Unit = { delay((it * 1000.0).toLong()) },
    private val makeEncoder: EncoderFactory = { format, output -> LiveEncoder(format, output) },
    dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate
) {
    /** Production constructor using [LiveEdgeClient], [SharedPrefsLiveNumbers] and [LiveBroadcastService]. */
    constructor(
        context: Context,
        source: LiveFrameSource,
        service: LiveBroadcastService,
        report: (LiveRequestFailure) -> Unit = LiveRequestFailure::log
    ) : this(
        source = source,
        service = service,
        edge = LiveEdgeClient(),
        numbers = SharedPrefsLiveNumbers(context),
        foreground = AndroidLiveForegroundController(context),
        report = report
    )

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    private val _state = MutableStateFlow<LiveBroadcasterState>(LiveBroadcasterState.Idle)
    val state: StateFlow<LiveBroadcasterState> = _state.asStateFlow()

    private val _health = MutableStateFlow(LiveHealth())
    val health: StateFlow<LiveHealth> = _health.asStateFlow()

    private val _isMuted = MutableStateFlow(false)
    val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    private val _isTorchEnabled = MutableStateFlow(false)
    val isTorchEnabled: StateFlow<Boolean> = _isTorchEnabled.asStateFlow()

    private val _hasTorch = MutableStateFlow(false)
    val hasTorch: StateFlow<Boolean> = _hasTorch.asStateFlow()

    private val _cameras = MutableStateFlow<List<LiveDevice>>(emptyList())
    val cameras: StateFlow<List<LiveDevice>> = _cameras.asStateFlow()

    private val _camera = MutableStateFlow<LiveDevice?>(null)
    val camera: StateFlow<LiveDevice?> = _camera.asStateFlow()

    private val _microphones = MutableStateFlow<List<LiveDevice>>(emptyList())
    val microphones: StateFlow<List<LiveDevice>> = _microphones.asStateFlow()

    private val _microphone = MutableStateFlow<LiveDevice?>(null)
    val microphone: StateFlow<LiveDevice?> = _microphone.asStateFlow()

    private val _startedAtMs = MutableStateFlow<Long?>(null)
    val startedAtMs: StateFlow<Long?> = _startedAtMs.asStateFlow()

    private val _endedAtMs = MutableStateFlow<Long?>(null)
    val endedAtMs: StateFlow<Long?> = _endedAtMs.asStateFlow()

    private val _streamTitle = MutableStateFlow("")
    val streamTitle: StateFlow<String> = _streamTitle.asStateFlow()

    val canSwitchCamera: Boolean get() = _cameras.value.size > 1

    private class Session(
        val streamId: String,
        val channelId: String?,
        val encoder: LiveEncoding,
        val sender: LiveSender,
        val outputs: Channel<LiveEncoderOutput>,
        val tasks: List<Job>,
        val sending: kotlinx.coroutines.Deferred<LiveSender.Outcome>
    )

    @Volatile
    private var routedEncoder: LiveEncoding? = null

    private var session: Session? = null
    private var isStarting = false

    /** [end] was called while [goLive] had not come to a session yet, whatever it was waiting for. */
    private var isStartAborted = false

    /** Grows with [abandon]: an [end] from before it must not touch what came after. */
    private var generation = 0
    private var isCameraOpen = false
    private var foregroundActive = false
    private var interruption: LiveInterruption? = null
    private var senderStatus = LiveSenderStatus()
    private var sourceJob: Job? = null
    private var unconfirmedEnd: Pair<String, String?>? = null

    /** Seconds on air, interruptions included; 0 before the first segment. Stops at the end. */
    fun elapsedSeconds(currentMs: Long = nowMs()): Long {
        val started = _startedAtMs.value ?: return 0L
        val end = _endedAtMs.value ?: currentMs
        return maxOf(0L, (end - started) / 1_000L)
    }

    // region Camera & audio controls

    /** Starts capture and opens the preview. */
    suspend fun openCamera() {
        if (isCameraOpen) return
        isCameraOpen = true
        val events = Channel<LiveSourceEvent>(Channel.UNLIMITED)
        sourceJob = scope.launch {
            for (event in events) handleSourceEvent(event)
        }
        try {
            source.start { event ->
                when (event) {
                    is LiveSourceEvent.Video -> routedEncoder?.appendVideo(event.frame)
                    is LiveSourceEvent.Audio -> routedEncoder?.appendAudio(event.frame)
                    else -> events.trySend(event)
                }
            }
            loadDevices()
            val cur = _state.value
            if (cur == LiveBroadcasterState.Idle || (cur is LiveBroadcasterState.Failed && cur.failure is LiveFailure.Source)) {
                setState(LiveBroadcasterState.Previewing)
            }
        } catch (error: LiveSourceException) {
            isCameraOpen = false
            sourceJob?.cancel()
            sourceJob = null
            setState(LiveBroadcasterState.Failed(LiveFailure.Source(error.failure)))
        } catch (error: CancellationException) {
            isCameraOpen = false
            sourceJob?.cancel()
            sourceJob = null
            throw error
        } catch (_: Exception) {
            isCameraOpen = false
            sourceJob?.cancel()
            sourceJob = null
            setState(LiveBroadcasterState.Failed(LiveFailure.Source(LiveSourceFailure.System(-1))))
        }
    }

    /** Stops the camera. Does nothing while on air: call [end] first. */
    suspend fun closeCamera() {
        if (session != null || isStarting || !isCameraOpen) return
        isCameraOpen = false
        sourceJob?.cancel()
        sourceJob = null
        interruption = null
        _isTorchEnabled.value = false
        _hasTorch.value = false
        source.stop()
        if (_state.value == LiveBroadcasterState.Previewing) {
            setState(LiveBroadcasterState.Idle)
        }
    }

    /** Reads the cameras and microphones again: a headset may have been plugged in or out. */
    suspend fun refreshDevices() {
        if (isCameraOpen) loadDevices()
    }

    /**
     * Puts a stream that ended or failed behind, so a new one can start: back to the preview, or to idle with the
     * camera closed. Does nothing on air.
     */
    fun reset() {
        if (session != null || isStarting) return
        val over = _state.value is LiveBroadcasterState.Ended || _state.value is LiveBroadcasterState.Failed
        if (!over) return
        unconfirmedEnd = null
        _startedAtMs.value = null
        _endedAtMs.value = null
        _streamTitle.value = ""
        _health.value = LiveHealth()
        setState(if (isCameraOpen) LiveBroadcasterState.Previewing else LiveBroadcasterState.Idle)
    }

    fun setMuted(muted: Boolean) {
        _isMuted.value = muted
        session?.encoder?.setMuted(muted)
    }

    /** Switches to the next camera (front/back). A failure leaves the current camera in use. */
    suspend fun switchCamera() {
        val list = _cameras.value
        if (list.size <= 1) return
        val currentIdx = list.indexOfFirst { it.id == _camera.value?.id }
        val next = list[(currentIdx + 1) % list.size]
        selectCamera(next)
    }

    @Suppress("TooGenericExceptionCaught") // Camera switch failures leave the current camera running.
    suspend fun selectCamera(device: LiveDevice) {
        try {
            source.selectCamera(device.id)
            _isTorchEnabled.value = false
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AunLog.e("studio.live", "camera switch failed", error)
        }
        loadDevices()
    }

    @Suppress("TooGenericExceptionCaught") // Microphone switch failures leave the current mic running.
    suspend fun selectMicrophone(device: LiveDevice) {
        try {
            source.selectMicrophone(device.id)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AunLog.e("studio.live", "microphone switch failed", error)
        }
        loadDevices()
    }

    suspend fun setTorchEnabled(enabled: Boolean) {
        if (!_hasTorch.value) return
        if (source.setTorchEnabled(enabled)) {
            _isTorchEnabled.value = enabled
        }
    }

    private suspend fun loadDevices() {
        _cameras.value = source.cameras()
        _microphones.value = source.microphones()
        _camera.value = source.currentCamera()
        _microphone.value = source.currentMicrophone()
        _hasTorch.value = source.hasTorch()
        if (!_hasTorch.value) _isTorchEnabled.value = false
    }

    private fun handleSourceEvent(event: LiveSourceEvent) {
        when (event) {
            is LiveSourceEvent.Interrupted -> {
                interruption = event.reason
                // The page says the stream is paused, so nothing the camera sees goes out until it is over
                routedEncoder = null
                session?.encoder?.interrupt()
                updateState()
            }
            LiveSourceEvent.Resumed -> {
                interruption = null
                if (_state.value != LiveBroadcasterState.Ending) routedEncoder = session?.encoder
                updateState()
            }
            is LiveSourceEvent.Failed -> {
                fail(LiveFailure.Source(event.failure))
                isCameraOpen = false
                interruption = null
                sourceJob?.cancel()
                sourceJob = null
                scope.launch { runCatching { source.stop() } }
            }
            is LiveSourceEvent.Video, is LiveSourceEvent.Audio -> Unit
        }
    }

    // endregion

    // region On air

    /** Sends the camera to the stream. Opens the camera first when it is not open. */
    suspend fun goLive(streamId: String, channelId: String? = null, title: String = "") {
        if (session != null || isStarting || _state.value == LiveBroadcasterState.Ending) return
        isStarting = true
        isStartAborted = false
        try {
            if (!isCameraOpen) openCamera()
            if (isCameraOpen && !isStartAborted) prepareAndStart(streamId, channelId, title)
        } finally {
            isStarting = false
        }
    }

    private suspend fun prepareAndStart(streamId: String, channelId: String?, title: String) {
        _streamTitle.value = title
        _startedAtMs.value = null
        _endedAtMs.value = null
        unconfirmedEnd = null
        _health.value = LiveHealth()
        senderStatus = LiveSenderStatus()
        setState(LiveBroadcasterState.Preparing)
        if (!startForeground()) {
            setState(LiveBroadcasterState.Failed(LiveFailure.AppNotOpen))
            return
        }

        val ingest = fetchIngest(streamId, channelId) ?: return
        when {
            _state.value != LiveBroadcasterState.Preparing -> stopForeground()
            ingest.folderUrl == null -> failBeforeSession(LiveFailure.NotFromThisDevice)
            else -> beginSession(ingest, streamId, channelId)
        }
    }

    @Suppress("TooGenericExceptionCaught") // Any API or transport failure surfaces as LiveFailure.Refused.
    private suspend fun fetchIngest(streamId: String, channelId: String?): LiveIngest? = try {
        val settings = service.liveIngest(streamId, channelId)
        if (_state.value != LiveBroadcasterState.Preparing) {
            stopForeground()
            null
        } else if (settings == null) {
            setState(LiveBroadcasterState.Ended(byCreator = false))
            stopForeground()
            null
        } else {
            settings
        }
    } catch (error: CancellationException) {
        stopForeground()
        throw error
    } catch (error: Throwable) {
        if (_state.value == LiveBroadcasterState.Preparing) {
            failBeforeSession(LiveFailure.Refused(error))
        } else {
            stopForeground()
        }
        null
    }

    private suspend fun beginSession(ingest: LiveIngest, streamId: String, channelId: String?) {
        val format = LiveFormat(isUpright = source.lockOrientation())
        if (isStartAborted || _state.value != LiveBroadcasterState.Preparing) {
            stopForeground()
            return
        }
        val statuses = Channel<LiveSenderStatus>(Channel.CONFLATED)
        val deps = LiveSender.Dependencies(
            edge = edge,
            refresh = { service.liveIngest(streamId, channelId) },
            numbers = numbers,
            nowMs = nowMs,
            uptimeSeconds = uptimeSeconds,
            pauseSeconds = pauseSeconds,
            report = report,
            onStatus = { statuses.trySend(it) }
        )
        val liveSender = LiveSender.create(ingest, format, deps)
        if (liveSender == null) {
            failBeforeSession(LiveFailure.NotFromThisDevice)
            return
        }

        val outputs = Channel<LiveEncoderOutput>(Channel.UNLIMITED)
        val encoder = makeEncoder(format) { outputs.trySend(it) }
        encoder.setMuted(_isMuted.value)

        val sending = scope.async { liveSender.run() }
        val feed = scope.launch {
            for (item in outputs) {
                when (item) {
                    is LiveEncoderOutput.Initialization -> liveSender.addInitialization(item.data, item.run)
                    is LiveEncoderOutput.Segment ->
                        liveSender.addSegment(item.data, item.run, item.durationSeconds, item.epochMs, item.bitrate)
                    LiveEncoderOutput.Failed -> fail(LiveFailure.Encoder)
                }
            }
            liveSender.finish()
        }
        val watch = scope.launch {
            for (status in statuses) handleSenderStatus(status)
        }
        val outcome = scope.launch {
            val result = sending.await()
            handleSendingStopped(result)
        }

        session = Session(
            streamId = streamId,
            channelId = channelId,
            encoder = encoder,
            sender = liveSender,
            outputs = outputs,
            tasks = listOf(feed, watch, outcome),
            sending = sending
        )
        if (interruption == null) routedEncoder = encoder
        updateState()
    }

    private fun handleSenderStatus(status: LiveSenderStatus) {
        val active = session ?: return
        if (status.bitrate != senderStatus.bitrate) {
            active.encoder.setBitrate(status.bitrate)
        }
        senderStatus = status
        _health.value = LiveHealth(
            bitrate = status.bitrate,
            uplink = status.uplink,
            queuedSeconds = status.queuedSeconds,
            droppedSegments = status.droppedSegments,
            droppedFrames = active.encoder.droppedFrames
        )
        if (status.isOnAir && _startedAtMs.value == null) {
            _startedAtMs.value = nowMs()
        }
        updateState()
    }

    private fun updateState() {
        if (session == null || _state.value == LiveBroadcasterState.Ending) return
        val activeInterruption = interruption
        val next = when {
            activeInterruption != null -> LiveBroadcasterState.Interrupted(activeInterruption)
            senderStatus.isReconnecting -> LiveBroadcasterState.Reconnecting
            senderStatus.isOnAir -> LiveBroadcasterState.Live
            else -> LiveBroadcasterState.Preparing
        }
        setState(next)
    }

    private fun handleSendingStopped(outcome: LiveSender.Outcome) {
        if (session == null || _state.value == LiveBroadcasterState.Ending) return
        when (outcome) {
            LiveSender.Outcome.EndedElsewhere -> stopSession(LiveBroadcasterState.Ended(byCreator = false))
            is LiveSender.Outcome.Failed -> stopSession(LiveBroadcasterState.Failed(outcome.failure))
            LiveSender.Outcome.Finished, LiveSender.Outcome.Cancelled -> Unit
        }
    }

    private fun failBeforeSession(failure: LiveFailure) {
        setState(LiveBroadcasterState.Failed(failure))
        stopForeground()
    }

    private fun fail(failure: LiveFailure) {
        if (_state.value == LiveBroadcasterState.Ending) return
        if (session == null) {
            failBeforeSession(failure)
        } else {
            stopSession(LiveBroadcasterState.Failed(failure))
        }
    }

    /** Off air at once; what waits in memory is not sent. The camera stays open. */
    private fun stopSession(finalState: LiveBroadcasterState) {
        val active = session ?: return
        session = null
        routedEncoder = null
        active.sending.cancel()
        active.outputs.close()
        active.tasks.forEach { it.cancel() }
        scope.launch { active.encoder.finish() }
        _endedAtMs.value = nowMs()
        // The server still shows the stream as live: [end] has to tell it, unless [goLive] goes on with it
        if (finalState is LiveBroadcasterState.Failed) unconfirmedEnd = active.streamId to active.channelId
        setState(finalState)
        stopForeground()
    }

    /**
     * Ends the stream: sends what is left, for at most 15 s, then tells the server. When the server does not confirm,
     * the state is [LiveBroadcasterState.Failed] with [LiveFailure.EndNotConfirmed], and calling [end] again retries
     * confirmation. After any other failure on air, [end] tells the server too. A [goLive] that is still starting is
     * given up, so no picture or sound leaves the device after this.
     */
    suspend fun end() {
        if (session == null && isStarting) isStartAborted = true
        val pending = unconfirmedEnd
        if (pending != null) {
            confirmEnd(pending.first, pending.second)
            return
        }
        if (session == null && isStarting && _state.value == LiveBroadcasterState.Preparing) {
            setState(if (isCameraOpen) LiveBroadcasterState.Previewing else LiveBroadcasterState.Idle)
            stopForeground()
            return
        }
        val active = session?.takeIf { _state.value != LiveBroadcasterState.Ending } ?: return

        val mine = generation
        setState(LiveBroadcasterState.Ending)
        routedEncoder = null
        active.encoder.finish()
        active.outputs.close()

        val deadline = scope.launch {
            pauseSeconds(DRAIN_SECONDS)
            active.sending.cancel()
        }
        val outcome = try {
            active.sending.await()
        } catch (_: CancellationException) {
            LiveSender.Outcome.Cancelled
        }
        deadline.cancel()
        active.sending.cancel()
        if (generation != mine) return

        session = null
        active.tasks.forEach { it.cancel() }
        _endedAtMs.value = nowMs()

        if (outcome == LiveSender.Outcome.EndedElsewhere) {
            setState(LiveBroadcasterState.Ended(byCreator = false))
            stopForeground()
        } else {
            confirmEnd(active.streamId, active.channelId)
        }
    }

    /**
     * Off air at once, without the last seconds and without telling the server: for an account that leaves the device.
     * Whatever [end] could not finish stops here.
     */
    fun abandon() {
        generation += 1
        isStartAborted = true
        val active = session
        session = null
        routedEncoder = null
        if (active != null) {
            active.sending.cancel()
            active.outputs.close()
            active.tasks.forEach { it.cancel() }
            scope.launch { active.encoder.finish() }
        }
        unconfirmedEnd = null
        _startedAtMs.value = null
        _endedAtMs.value = null
        setState(if (isCameraOpen) LiveBroadcasterState.Previewing else LiveBroadcasterState.Idle)
        stopForeground()
    }

    /** Triggers [end] on the broadcaster's scope (used by the foreground service notification action). */
    fun requestEnd() {
        scope.launch { end() }
    }

    private suspend fun confirmEnd(streamId: String, channelId: String?) {
        setState(LiveBroadcasterState.Ending)
        unconfirmedEnd = null
        val mine = generation
        val isConfirmed = tryConfirmEnd(streamId, channelId)
        if (generation != mine) return
        if (isConfirmed) {
            setState(LiveBroadcasterState.Ended(byCreator = true))
        } else {
            unconfirmedEnd = streamId to channelId
            setState(LiveBroadcasterState.Failed(LiveFailure.EndNotConfirmed))
        }
        stopForeground()
    }

    @Suppress("TooGenericExceptionCaught") // Any API or transport failure is retried if transient, else marked EndNotConfirmed.
    private suspend fun tryConfirmEnd(streamId: String, channelId: String?): Boolean {
        var attempt = 1
        while (attempt <= END_ATTEMPTS) {
            val isPassing = try {
                service.endLiveStream(streamId, channelId)
                null
            } catch (error: CancellationException) {
                throw error
            } catch (_: CoreError.NotFound) {
                // Deleted in the meantime
                null
            } catch (error: Throwable) {
                LiveSender.isTransientApiError(error)
            }
            if (isPassing == null) return true
            if (!isPassing || attempt >= END_ATTEMPTS) return false
            try {
                pauseSeconds((1 shl attempt).toDouble())
            } catch (_: CancellationException) {
                return false
            }
            attempt += 1
        }
        return false
    }

    private fun setState(next: LiveBroadcasterState) {
        if (_state.value == next) return
        _state.value = next
        if (foregroundActive) {
            foreground.update(_streamTitle.value, next)
        }
    }

    private fun startForeground(): Boolean {
        foregroundActive = foreground.start(this, _streamTitle.value, _state.value)
        return foregroundActive
    }

    private fun stopForeground() {
        if (!foregroundActive) return
        foregroundActive = false
        foreground.stop(this)
    }

    // endregion

    companion object {
        /** Seconds the last segments get to leave the device after End stream. */
        const val DRAIN_SECONDS = 15.0
        private const val END_ATTEMPTS = 4
    }
}
