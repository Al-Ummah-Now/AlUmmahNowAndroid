package net.alummahnow.feature.studio.live

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.LiveIngest
import net.alummahnow.core.bridge.studio.LiveStreamDraft
import net.alummahnow.core.bridge.studio.LiveStreamStatus
import net.alummahnow.core.bridge.studio.StudioLiveRepository
import net.alummahnow.core.bridge.studio.StudioLiveStream
import net.alummahnow.design.format.AunFormat
import net.alummahnow.feature.studio.attempt

enum class EncoderStep {
    /** Title and who can watch; the server makes the stream after that. */
    SETUP,
    LOADING,
    FAILED,

    /** Server and key are shown; viewers see nothing yet. */
    READY,
    ON_AIR,
    ENDED
}

data class LiveEncoderState(
    val step: EncoderStep = EncoderStep.SETUP,
    val draft: LiveStreamDraft = LiveStreamDraft(),
    val isTitleMissing: Boolean = false,
    /** A button's request is on its way. */
    val isWorking: Boolean = false,
    val ingest: LiveIngest? = null,
    /** The encoder's picture arrives at the server. */
    val isReceiving: Boolean = false,
    /** The picture has arrived at least once: without it now, the encoder lost its connection or was stopped. */
    val hasPicture: Boolean = false,
    val viewers: Long? = null,
    val peakViewers: Long? = null,
    val startedAtMs: Long? = null,
    val endedAtMs: Long? = null,
    val hasRecording: Boolean = false,
    val thumbnailUrl: String? = null,
    val problem: LiveProblem? = null
)

/**
 * A stream that OBS or another encoder sends. Nothing of it runs on this device, so a ViewModel is enough: the page may
 * close and the stream goes on. [initialStreamId] opens a stream made earlier; [onStream] tells the id of a new one, so
 * the page finds it again after the app was closed.
 */
class LiveEncoderViewModel(
    private val repository: StudioLiveRepository,
    private val channelId: String,
    initialStreamId: String? = null,
    private val onStream: (String) -> Unit = {},
    private val nowMs: () -> Long = System::currentTimeMillis
) : ViewModel() {
    private val mutableState = MutableStateFlow(LiveEncoderState())
    val state: StateFlow<LiveEncoderState> = mutableState.asStateFlow()
    private var streamId = initialStreamId
    private var polling: Job? = null
    private var isVisible = false

    init {
        if (initialStreamId != null) load(initialStreamId)
    }

    fun updateDraft(change: (LiveStreamDraft) -> LiveStreamDraft) = mutableState.update {
        if (it.step == EncoderStep.SETUP) {
            it.copy(draft = change(it.draft), isTitleMissing = false, problem = it.problem.takeIf { p -> p != LiveProblem.TAGS_LEFT })
        } else {
            it
        }
    }

    /** Makes the stream, for its server and key. */
    fun create() {
        val now = state.value
        if (now.step != EncoderStep.SETUP || now.isWorking) return
        if (now.draft.title.isBlank()) {
            mutableState.update { it.copy(isTitleMissing = true) }
            return
        }
        val draft = now.draft.committed()
        mutableState.update { it.copy(draft = draft) }
        if (draft.hasTagsLeft) {
            mutableState.update { it.copy(problem = LiveProblem.TAGS_LEFT) }
            return
        }
        work("create stream") {
            val id = repository.createLiveStream(channelId, draft).id
            streamId = id
            onStream(id)
            load(id)
        }
    }

    fun retry() {
        streamId?.let(::load)
    }

    private fun load(id: String) {
        mutableState.update { it.copy(step = EncoderStep.LOADING, problem = null) }
        viewModelScope.launch {
            attempt(AREA, "encoder settings") {
                val stream = repository.liveStream(id, channelId)
                stream to if (stream.isOver()) null else repository.encoderIngest(id, channelId)
            }.fold(
                onSuccess = { (stream, ingest) -> show(stream, ingest) },
                onFailure = { error -> mutableState.update { it.copy(step = EncoderStep.FAILED, problem = error.liveProblem()) } }
            )
        }
    }

    private fun StudioLiveStream.isOver() = status == LiveStreamStatus.ENDED || status == LiveStreamStatus.CANCELLED

    private fun show(stream: StudioLiveStream, ingest: LiveIngest?) {
        mutableState.update {
            it.copy(
                step = when {
                    ingest == null -> EncoderStep.ENDED
                    stream.status == LiveStreamStatus.LIVE -> EncoderStep.ON_AIR
                    else -> EncoderStep.READY
                },
                draft = LiveStreamDraft(stream),
                ingest = ingest,
                hasPicture = it.hasPicture || stream.status == LiveStreamStatus.LIVE,
                startedAtMs = msOf(stream.startedAt),
                endedAtMs = msOf(stream.endedAt),
                peakViewers = listOfNotNull(it.peakViewers, stream.peakViewers).maxOrNull(),
                hasRecording = stream.hasRecording,
                thumbnailUrl = stream.thumbnailUrl
            )
        }
        poll()
    }

    private fun msOf(isoDate: String?): Long? = AunFormat.parseInstant(isoDate)?.toEpochMilli()

    fun goLive() {
        val id = streamId ?: return
        if (state.value.step != EncoderStep.READY) return
        work("start stream") {
            repository.startLiveStream(id, channelId)
            onAir()
            // Starting can move the stream to another server, with another address and key.
            attempt(AREA, "encoder settings") { repository.encoderIngest(id, channelId) }.onSuccess { fresh ->
                if (fresh != null) mutableState.update { if (it.step == EncoderStep.ON_AIR) it.copy(ingest = fresh) else it }
            }
        }
    }

    private fun onAir() = mutableState.update {
        if (it.step ==
            EncoderStep.READY
        ) {
            it.copy(step = EncoderStep.ON_AIR, startedAtMs = it.startedAtMs ?: nowMs(), problem = null)
        } else {
            it
        }
    }

    fun end() {
        val id = streamId ?: return
        if (state.value.step != EncoderStep.ON_AIR) return
        work("end stream") {
            try {
                repository.endLiveStream(id, channelId)
            } catch (_: CoreError.NotFound) {
                // Deleted in the meantime: over as well
            }
            ended()
        }
    }

    private fun ended() {
        mutableState.update { it.copy(step = EncoderStep.ENDED, ingest = null, endedAtMs = it.endedAtMs ?: nowMs(), problem = null) }
        poll()
    }

    private fun work(what: String, block: suspend () -> Unit) {
        if (state.value.isWorking) return
        mutableState.update { it.copy(isWorking = true, problem = null) }
        viewModelScope.launch {
            val answer = attempt(AREA, what) { block() }
            mutableState.update { it.copy(isWorking = false, problem = answer.exceptionOrNull()?.liveProblem() ?: it.problem) }
        }
    }

    /** The server is asked only while someone looks. */
    fun setVisible(visible: Boolean) {
        isVisible = visible
        poll()
    }

    private fun poll() {
        polling?.cancel()
        val id = streamId ?: return
        if (!isVisible) return
        polling = viewModelScope.launch {
            while (true) {
                val now = state.value
                when (now.step) {
                    EncoderStep.READY, EncoderStep.ON_AIR -> readState(id)
                    EncoderStep.ENDED -> if (now.hasRecording) return@launch else readRecording(id)
                    else -> return@launch
                }
                delay(if (state.value.step == EncoderStep.ENDED) RECORDING_EVERY_MS else STATE_EVERY_MS)
            }
        }
    }

    private suspend fun readState(id: String) {
        attempt(AREA, "live state") { repository.liveState(id, channelId) }.fold(
            onSuccess = { live ->
                mutableState.update {
                    val isFirst = live.isReceiving && !it.hasPicture
                    it.copy(
                        isReceiving = live.isReceiving,
                        hasPicture = it.hasPicture || live.isReceiving,
                        // On air from the first picture, not from the press of Go live
                        startedAtMs = if (isFirst && it.step == EncoderStep.ON_AIR) nowMs() else it.startedAtMs,
                        viewers = live.viewers,
                        peakViewers = listOfNotNull(it.peakViewers, live.viewers).maxOrNull()
                    )
                }
                if (live.status == LiveStreamStatus.LIVE) onAir()
                if (live.status == LiveStreamStatus.ENDED || live.status == LiveStreamStatus.CANCELLED) {
                    mutableState.update { it.copy(step = EncoderStep.ENDED, ingest = null, endedAtMs = it.endedAtMs ?: nowMs()) }
                }
            },
            onFailure = { error ->
                if (error is CoreError.NotFound) mutableState.update { it.copy(step = EncoderStep.FAILED, problem = LiveProblem.REMOVED) }
            }
        )
    }

    private suspend fun readRecording(id: String) {
        attempt(AREA, "ended stream") { repository.liveStream(id, channelId) }.onSuccess { stream ->
            mutableState.update {
                it.copy(
                    hasRecording = stream.hasRecording,
                    thumbnailUrl = stream.thumbnailUrl,
                    startedAtMs = msOf(stream.startedAt) ?: it.startedAtMs,
                    endedAtMs = msOf(stream.endedAt) ?: it.endedAtMs,
                    peakViewers = listOfNotNull(it.peakViewers, stream.peakViewers).maxOrNull()
                )
            }
        }
    }

    private companion object {
        const val AREA = "studio.live"
        const val STATE_EVERY_MS = 5_000L
        const val RECORDING_EVERY_MS = 15_000L
    }
}
