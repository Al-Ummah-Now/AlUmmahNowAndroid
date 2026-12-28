package net.alummahnow.feature.studio.live

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.camera.core.Preview
import androidx.compose.ui.graphics.ImageBitmap
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.LiveBroadcastService as LiveBroadcastApi
import net.alummahnow.core.bridge.studio.LiveIngest
import net.alummahnow.core.bridge.studio.LiveStreamDraft
import net.alummahnow.core.bridge.studio.LiveStreamStatus
import net.alummahnow.core.bridge.studio.StudioLiveRepository
import net.alummahnow.core.bridge.studio.StudioLiveStream
import net.alummahnow.feature.studio.attempt

/**
 * The one stream this device can send, from the preview to the page after it. The app owns it, next to the foreground
 * service: a rotation, leaving the page, another account or the background do not touch a stream on air. Pages show
 * [state], call the functions below, and say when they are on the screen ([pageShown], [pageHidden]).
 *
 * Every function is for the main thread; [scope] runs there.
 */
class LiveSession internal constructor(
    private val scope: CoroutineScope,
    private val repositoryFor: (userId: String) -> StudioLiveRepository,
    private val store: LiveSessionStore,
    /** What is missing before the camera may open: a refused permission, or null. */
    private val missingPermission: () -> LiveProblem?,
    private val attachPreview: (Preview.SurfaceProvider?) -> Unit = {},
    private val nowMs: () -> Long = System::currentTimeMillis,
    makeBroadcaster: (LiveBroadcastApi) -> LiveBroadcaster
) {
    private val mutableState = MutableStateFlow(LiveSessionState())
    val state: StateFlow<LiveSessionState> = mutableState.asStateFlow()

    private val broadcaster = makeBroadcaster(OwnersService())
    private val cameraLock = Mutex()
    private var isPageShown = false
    private var starting: Job? = null
    private var ending: Job? = null
    private var watching: Job? = null
    private var restoredFor: String? = null

    /** The last message the server listed. Not the last one shown: what the creator just wrote may be ahead of others. */
    private var lastReadChat: String? = null

    /** Made by this page, so closing the page before going live takes it away again. */
    private var isStreamOurs = false
    private var sentDraft: LiveStreamDraft? = null

    /** Who sends each stream of this process: a late answer never goes out as another account. */
    private val senders = mutableMapOf<String, String>()

    /** Whoever started the stream, whatever account is active or page is open by now. */
    private inner class OwnersService : LiveBroadcastApi {
        override suspend fun liveIngest(streamId: String, channelId: String?): LiveIngest? =
            repositoryOf(streamId).liveIngest(streamId, channelId)
        override suspend fun endLiveStream(streamId: String, channelId: String?) =
            repositoryOf(streamId).endLiveStream(streamId, channelId)
    }

    private fun repositoryOf(streamId: String): StudioLiveRepository = repositoryFor(senders[streamId] ?: throw CoreError.NotSignedIn())

    init {
        scope.launch { broadcaster.state.collect(::onBroadcaster) }
        scope.launch { broadcaster.health.collect { onBroadcaster(broadcaster.state.value) } }
        scope.launch { broadcaster.startedAtMs.collect { if (it != null) onFirstPicture(it) } }
        scope.launch { broadcaster.cameras.collect { all -> mutableState.update { it.copy(cameras = all) } } }
        scope.launch { broadcaster.camera.collect { one -> mutableState.update { it.copy(camera = one) } } }
        scope.launch { broadcaster.microphones.collect { all -> mutableState.update { it.copy(microphones = choices(all)) } } }
        scope.launch { broadcaster.microphone.collect { one -> mutableState.update { it.copy(microphone = one) } } }
        scope.launch { broadcaster.hasTorch.collect { has -> mutableState.update { it.copy(hasTorch = has) } } }
        scope.launch { broadcaster.isTorchEnabled.collect { on -> mutableState.update { it.copy(isTorchOn = on) } } }
        scope.launch { broadcaster.isMuted.collect { muted -> mutableState.update { it.copy(isMuted = muted) } } }
    }

    // region Opening and closing

    /** Opens the setup for a new stream, or for [stream] planned earlier. A stream that is open already stays. */
    fun open(owner: LiveOwner, stream: StudioLiveStream? = null) {
        val now = state.value
        val isSame = now.owner == owner && (stream == null || stream.id == now.streamId)
        if (now.isOpen || (now.step == LiveStep.SETUP && isSame)) return
        if (now.step == LiveStep.SETUP) discardStream()
        broadcaster.reset()
        broadcaster.setMuted(false)
        isStreamOurs = false
        val draft = stream?.let(::LiveStreamDraft) ?: LiveStreamDraft()
        sentDraft = draft.takeIf { stream != null }
        mutableState.update { devicesOf(it).copy(step = LiveStep.SETUP, owner = owner, streamId = stream?.id, draft = draft) }
        if (isPageShown) openCamera()
    }

    /** Leaves the setup or the page after the stream. A stream on air stays. */
    fun close() {
        val step = state.value.step
        if (step == LiveStep.SETUP) discardStream()
        // A stream whose end the server has not confirmed stays in the store: the next start of the app asks about it
        if (step != LiveStep.SETUP && step != LiveStep.ENDED && step != LiveStep.STOPPED) return
        watching?.cancel()
        broadcaster.reset()
        mutableState.update { devicesOf(it) }
        closeCamera()
    }

    /**
     * For an app that was killed on air: asks the server whether [userId]'s stream is still shown, and if so offers to
     * go on or to end it.
     */
    fun restore(userId: String) {
        val record = store.load() ?: return
        if (state.value.step != LiveStep.CLOSED || record.owner.userId != userId || restoredFor == userId) return
        restoredFor = userId
        scope.launch {
            val answer = attempt(AREA, "left-over stream") {
                repositoryFor(userId).liveState(record.streamId, record.owner.channelId).status
            }
            if (state.value.step != LiveStep.CLOSED) return@launch
            val isGone = answer.exceptionOrNull() is CoreError.NotFound
            // Without an answer it may well be on: better to ask than to leave a stream without its creator
            if (isGone || answer.getOrNull()?.let { it != LiveStreamStatus.LIVE } == true) {
                store.clear()
                return@launch
            }
            mutableState.update {
                devicesOf(it).copy(
                    step = LiveStep.LEFT_OVER,
                    owner = record.owner,
                    streamId = record.streamId,
                    draft = LiveStreamDraft(record.title),
                    startedAtMs = record.startedAtMs ?: nowMs(),
                    chatCount = null
                )
            }
        }
    }

    /** Before [userId] is signed out: their stream ends first, while their token still works. */
    suspend fun leave(userId: String) {
        val now = state.value
        if (now.owner?.userId == userId && now.isOpen) {
            end()
            withTimeoutOrNull(LEAVE_TIMEOUT_MS) {
                ending?.join()
                // Or an end asked for in the notification
                state.first { it.step != LiveStep.ENDING }
            }
            ending?.cancel()
        }
        senders.values.removeAll { it == userId }
        if (store.load()?.owner?.userId == userId) store.clear()
        if (now.owner?.userId != userId) return
        starting?.cancel()
        watching?.cancel()
        // Also when the end above took too long: nothing of this account may still be sent
        broadcaster.abandon()
        mutableState.update { devicesOf(it) }
        closeCamera()
    }

    /** A page without a stream, that still knows the devices. */
    private fun devicesOf(from: LiveSessionState) = LiveSessionState(
        cameras = from.cameras,
        camera = from.camera,
        microphones = from.microphones,
        microphone = from.microphone,
        hasTorch = from.hasTorch
    )

    private fun discardStream() {
        val now = state.value
        val streamId = now.streamId
        val owner = now.owner
        val isOurs = isStreamOurs
        isStreamOurs = false
        sentDraft = null
        mutableState.update { it.copy(streamId = null) }
        forget(streamId)
        if (!isOurs || streamId == null || owner == null) return
        scope.launch {
            attempt(AREA, "discard stream") { repositoryFor(owner.userId).deleteLiveStream(streamId, owner.channelId) }
        }
    }

    /** Only [streamId]'s record: another one still waits for its owner. */
    private fun forget(streamId: String?) {
        if (streamId != null && store.load()?.streamId == streamId) store.clear()
    }

    // endregion

    // region Camera and microphone

    /** The page is on the screen, with the permissions the person gave: the preview opens. */
    fun pageShown() {
        isPageShown = true
        if (wantsPreview()) openCamera()
        if (state.value.step == LiveStep.ENDED) watchRecording()
    }

    /** The page or the app left the screen. Off air nobody needs the camera; on air it goes on. */
    fun pageHidden() {
        isPageShown = false
        attachPreview(null)
        if (!isSending()) closeCamera()
        if (state.value.step == LiveStep.ENDED) watching?.cancel()
    }

    fun setPreview(provider: Preview.SurfaceProvider?) = attachPreview(provider)

    fun keepPicture(picture: ImageBitmap?) {
        if (picture != null) mutableState.update { it.copy(lastPicture = picture) }
    }

    private fun wantsPreview() = isPageShown && state.value.step == LiveStep.SETUP

    private fun isSending() = when (state.value.step) {
        LiveStep.STARTING, LiveStep.ON_AIR, LiveStep.ENDING -> true
        else -> false
    }

    private fun openCamera() {
        val missing = missingPermission()
        if (missing != null) {
            mutableState.update { it.copy(problem = missing) }
            return
        }
        mutableState.update { if (it.problem in CAMERA_PROBLEMS) it.copy(problem = null) else it }
        scope.launch {
            cameraLock.withLock { if (wantsPreview()) broadcaster.openCamera() }
            onBroadcaster(broadcaster.state.value)
        }
    }

    private fun closeCamera() {
        scope.launch { cameraLock.withLock { if (!wantsPreview() && !isSending()) broadcaster.closeCamera() } }
    }

    fun switchCamera() {
        scope.launch { broadcaster.switchCamera() }
    }

    fun selectMicrophone(device: LiveDevice) {
        scope.launch { broadcaster.selectMicrophone(device) }
    }

    /** A headset may have come or gone since the page opened. */
    fun refreshDevices() {
        scope.launch { broadcaster.refreshDevices() }
    }

    fun toggleMute() = broadcaster.setMuted(!state.value.isMuted)

    fun toggleTorch() {
        scope.launch { broadcaster.setTorchEnabled(!state.value.isTorchOn) }
    }

    /** One entry for the built-in microphones, which all have the same name, and none for lines that are no microphone. */
    private fun choices(all: List<LiveDevice>): List<LiveDevice> = all
        .filter { it.kind != LiveDeviceKind.OTHER || it.name != null }
        .distinctBy { if (it.kind == LiveDeviceKind.BUILT_IN_MICROPHONE) it.kind.name else it.id }

    // endregion

    // region On air

    fun updateDraft(change: (LiveStreamDraft) -> LiveStreamDraft) = mutableState.update {
        if (it.step == LiveStep.SETUP) {
            it.copy(draft = change(it.draft), isTitleMissing = false, problem = it.problem.takeIf { p -> p != LiveProblem.TAGS_LEFT })
        } else {
            it
        }
    }

    /** From the setup, after a stop, or to go on with a stream the app was closed on. */
    fun goLive() {
        val now = state.value
        if (now.step != LiveStep.SETUP && now.step != LiveStep.STOPPED && now.step != LiveStep.LEFT_OVER) return
        if (now.draft.title.isBlank()) {
            mutableState.update { it.copy(isTitleMissing = true) }
            return
        }
        val draft = now.draft.committed()
        val problem = missingPermission() ?: LiveProblem.TAGS_LEFT.takeIf { draft.hasTagsLeft }
        mutableState.update { it.copy(draft = draft, problem = problem ?: it.problem) }
        if (problem != null) return
        mutableState.update { it.copy(step = LiveStep.STARTING, problem = null, connection = LiveConnection.GOOD, endedAtMs = null) }
        starting = scope.launch { startSending() }
    }

    private suspend fun startSending() {
        val now = state.value
        val owner = now.owner ?: return
        val streamId = attempt(AREA, "prepare stream") { preparedStream(owner, now) }.getOrElse { error ->
            if (!state.value.isCancelling) stopped(error.liveProblem())
            return
        }
        mutableState.update { it.copy(streamId = streamId) }
        val isCancelled = state.value.isCancelling
        // Android gives the camera to a service only when the app is on the screen
        if (!isCancelled && !isPageShown) stopped(LiveProblem.APP_NOT_OPEN)
        if (isCancelled || !isPageShown) return
        store.save(LiveRecord(owner, streamId, now.draft.title.trim(), now.startedAtMs))
        senders[streamId] = owner.userId
        cameraLock.withLock {
            // Cancelled or ended while the camera was still busy
            if (state.value.isCancelling || state.value.step != LiveStep.STARTING) return
            broadcaster.goLive(streamId, owner.channelId, now.draft.title.trim())
        }
        val after = broadcaster.state.value
        val isGivenUp = after == LiveBroadcasterState.Idle || after == LiveBroadcasterState.Previewing
        if (isGivenUp) startGivenUp() else onBroadcaster(after)
    }

    /** End stream in the notification, before the first picture. */
    private suspend fun startGivenUp() {
        val now = state.value
        if (now.isCancelling || now.step != LiveStep.STARTING) return
        if (now.startedAtMs != null) {
            mutableState.update { it.copy(step = LiveStep.ENDING) }
            endOnServer()
            return
        }
        discardStream()
        mutableState.update { it.copy(step = LiveStep.SETUP, problem = null) }
        if (!isPageShown) closeCamera()
    }

    /** The stream on the server, with the fields as they are now. */
    private suspend fun preparedStream(owner: LiveOwner, now: LiveSessionState): String {
        val repository = repositoryFor(owner.userId)
        val existing = now.streamId
        if (existing == null) {
            val id = repository.createLiveStream(owner.channelId, now.draft).id
            isStreamOurs = true
            sentDraft = now.draft
            return id
        }
        if (now.startedAtMs == null && sentDraft != now.draft) {
            repository.updateLiveStream(existing, owner.channelId, now.draft)
            sentDraft = now.draft
        }
        return existing
    }

    /** Back to the setup before anyone could watch. */
    fun cancelStart() {
        val now = state.value
        if (now.step != LiveStep.STARTING || now.isCancelling) return
        if (now.startedAtMs != null) {
            end()
            return
        }
        mutableState.update { it.copy(isCancelling = true) }
        scope.launch {
            broadcaster.end()
            starting?.join()
            if (state.value.startedAtMs != null) {
                // The first picture was quicker
                mutableState.update { it.copy(isCancelling = false) }
                onBroadcaster(broadcaster.state.value)
                return@launch
            }
            discardStream()
            broadcaster.reset()
            mutableState.update { it.copy(step = LiveStep.SETUP, isCancelling = false, problem = null) }
            if (isPageShown) openCamera() else closeCamera()
        }
    }

    /** Ends the stream, or asks the server again when it has not confirmed. */
    fun end() {
        if (!state.value.isOpen || state.value.step == LiveStep.ENDING) return
        ending = scope.launch { endNow() }
    }

    private suspend fun endNow() {
        mutableState.update { it.copy(step = LiveStep.ENDING, problem = null) }
        val streamId = state.value.streamId
        broadcaster.end()
        if (state.value.streamId != streamId) return
        val after = broadcaster.state.value
        val isAnswered = after is LiveBroadcasterState.Ended || after == LiveBroadcasterState.Failed(LiveFailure.EndNotConfirmed)
        // A stream from before the app was closed: the broadcaster does not know it
        if (isAnswered) onBroadcaster(after) else endOnServer()
    }

    private suspend fun endOnServer() {
        val now = state.value
        val streamId = now.streamId ?: return
        val owner = now.owner ?: return
        val answer = attempt(AREA, "end stream") { repositoryFor(owner.userId).endLiveStream(streamId, owner.channelId) }
        if (answer.isSuccess ||
            answer.exceptionOrNull() is CoreError.NotFound
        ) {
            ended(byCreator = true)
        } else {
            stopped(LiveProblem.END_NOT_CONFIRMED)
        }
    }

    private fun onBroadcaster(next: LiveBroadcasterState) {
        val now = state.value
        if (now.step == LiveStep.CLOSED || now.step == LiveStep.LEFT_OVER || now.step == LiveStep.ENDED) return
        when (next) {
            LiveBroadcasterState.Idle, LiveBroadcasterState.Previewing, LiveBroadcasterState.Preparing -> Unit
            LiveBroadcasterState.Live -> sending(
                if (broadcaster.health.value.level ==
                    LiveHealth.Level.GOOD
                ) {
                    LiveConnection.GOOD
                } else {
                    LiveConnection.WEAK
                }
            )
            LiveBroadcasterState.Reconnecting -> sending(LiveConnection.RECONNECTING)
            is LiveBroadcasterState.Interrupted -> sending(
                when (next.reason) {
                    LiveInterruption.IN_USE_ELSEWHERE -> LiveConnection.PAUSED_IN_USE
                    LiveInterruption.CAMERA_UNAVAILABLE -> LiveConnection.PAUSED_CAMERA
                }
            )
            LiveBroadcasterState.Ending -> if (!now.isCancelling) mutableState.update { it.copy(step = LiveStep.ENDING) }
            is LiveBroadcasterState.Ended -> if (!now.isCancelling) ended(next.byCreator)
            is LiveBroadcasterState.Failed -> if (!now.isCancelling) stopped(next.failure.problem())
        }
    }

    private fun sending(connection: LiveConnection) = mutableState.update {
        // Not on air before the first picture is there, also when the connection goes before that
        val step = if (broadcaster.startedAtMs.value != null) LiveStep.ON_AIR else LiveStep.STARTING
        if (it.step == LiveStep.STARTING || it.step == LiveStep.ON_AIR) it.copy(step = step, connection = connection) else it
    }

    private fun onFirstPicture(atMs: Long) {
        mutableState.update { if (it.startedAtMs == null) it.copy(startedAtMs = atMs) else it }
        val now = state.value
        val owner = now.owner ?: return
        val streamId = now.streamId ?: return
        store.save(LiveRecord(owner, streamId, now.draft.title.trim(), now.startedAtMs))
        watchStream(owner, streamId)
    }

    private fun stopped(problem: LiveProblem) {
        watching?.cancel()
        val wasSeen = state.value.startedAtMs != null
        if (!wasSeen) forget(state.value.streamId)
        mutableState.update {
            it.copy(
                step = if (wasSeen) LiveStep.STOPPED else LiveStep.SETUP,
                problem = problem,
                endedAtMs = if (wasSeen) broadcaster.endedAtMs.value ?: nowMs() else null
            )
        }
        if (!isPageShown || wasSeen) closeCamera()
    }

    private fun ended(byCreator: Boolean) {
        if (state.value.step == LiveStep.ENDED) return
        watching?.cancel()
        forget(state.value.streamId)
        isStreamOurs = false
        mutableState.update {
            it.copy(
                step = LiveStep.ENDED,
                endedHere = byCreator,
                endedAtMs = it.endedAtMs ?: broadcaster.endedAtMs.value ?: nowMs(),
                problem = null
            )
        }
        closeCamera()
        if (isPageShown) watchRecording()
    }

    // endregion

    // region Viewers and chat

    private fun watchStream(owner: LiveOwner, streamId: String) {
        watching?.cancel()
        lastReadChat = null
        watching = scope.launch {
            val repository = repositoryFor(owner.userId)
            var chatAtMs = 0L
            while (true) {
                var pause = STATE_EVERY_MS
                attempt(AREA, "live state") { repository.liveState(streamId, owner.channelId) }.onSuccess { live ->
                    pause = maxOf(STATE_EVERY_MS, live.pollAfterMs ?: 0)
                    mutableState.update {
                        it.copy(
                            viewers = live.viewers,
                            peakViewers = listOfNotNull(it.peakViewers, live.viewers).maxOrNull(),
                            isChatOpen = live.isChatOpen
                        )
                    }
                }
                if (state.value.isChatOpen && nowMs() - chatAtMs >= CHAT_EVERY_MS) {
                    chatAtMs = nowMs()
                    readChat(repository, owner, streamId)
                }
                delay(pause)
            }
        }
    }

    private suspend fun readChat(repository: StudioLiveRepository, owner: LiveOwner, streamId: String) {
        attempt(AREA, "live chat") { repository.liveChat(streamId, owner.channelId, lastReadChat) }.onSuccess { page ->
            lastReadChat = page.lines.lastOrNull()?.id ?: lastReadChat.takeIf { !page.restart }
            mutableState.update { now ->
                val known = now.chat.mapTo(HashSet()) { it.id }
                val fresh = page.lines.filter { it.id !in known }
                val count = if (page.restart) null else now.chatCount?.plus(fresh.size)
                now.copy(chat = ((if (page.restart) emptyList() else now.chat) + fresh).takeLast(CHAT_KEPT), chatCount = count)
            }
        }
    }

    fun setChatText(text: String) = mutableState.update { it.copy(chatText = text, chatProblem = null) }

    fun sendChat() {
        val now = state.value
        val text = now.chatText.trim()
        val owner = now.owner ?: return
        val streamId = now.streamId ?: return
        if (text.isEmpty() || now.isSendingChat) return
        mutableState.update { it.copy(isSendingChat = true, chatProblem = null) }
        scope.launch {
            val answer = attempt(AREA, "write chat") { repositoryFor(owner.userId).sendLiveChat(streamId, owner.channelId, text) }
            if (state.value.streamId != streamId) return@launch
            answer.fold(
                onSuccess = { line ->
                    mutableState.update {
                        val fresh = listOfNotNull(line).filter { one -> it.chat.none { known -> known.id == one.id } }
                        it.copy(isSendingChat = false, chatText = "", chat = it.chat + fresh, chatCount = it.chatCount?.plus(fresh.size))
                    }
                },
                onFailure = { error -> mutableState.update { it.copy(isSendingChat = false, chatProblem = error.liveProblem()) } }
            )
        }
    }

    /** While the page after the stream is on the screen: the server's own count, and whether the recording is there. */
    private fun watchRecording() {
        val now = state.value
        val owner = now.owner ?: return
        val streamId = now.streamId ?: return
        watching?.cancel()
        watching = scope.launch {
            while (!state.value.hasRecording) {
                attempt(AREA, "ended stream") { repositoryFor(owner.userId).liveStream(streamId, owner.channelId) }.onSuccess { stream ->
                    mutableState.update {
                        it.copy(
                            hasRecording = stream.hasRecording,
                            thumbnailUrl = stream.thumbnailUrl,
                            peakViewers = listOfNotNull(it.peakViewers, stream.peakViewers).maxOrNull()
                        )
                    }
                }
                delay(RECORDING_EVERY_MS)
            }
        }
    }

    // endregion

    companion object {
        private const val AREA = "studio.live"
        private const val STATE_EVERY_MS = 5_000L
        private const val CHAT_EVERY_MS = 10_000L
        private const val RECORDING_EVERY_MS = 15_000L
        private const val CHAT_KEPT = 200

        /** The last seconds of video get 15 s to leave the device, then the server is told. */
        private const val LEAVE_TIMEOUT_MS = 25_000L

        private val CAMERA_PROBLEMS = setOf(
            LiveProblem.CAMERA_DENIED,
            LiveProblem.MICROPHONE_DENIED,
            LiveProblem.NO_CAMERA,
            LiveProblem.NO_MICROPHONE,
            LiveProblem.CAMERA_FAILED
        )

        /** The real one: this device's camera and microphone. [scope] is the app's, on the main thread. */
        fun create(context: Context, scope: CoroutineScope, repositoryFor: (userId: String) -> StudioLiveRepository): LiveSession {
            val app = context.applicationContext
            val source = CameraXFrameSource(app)
            return LiveSession(
                scope = scope,
                repositoryFor = repositoryFor,
                store = SharedPrefsLiveSessionStore(app),
                missingPermission = { missingLivePermission(app) },
                attachPreview = source::setPreviewSurfaceProvider,
                makeBroadcaster = { service -> LiveBroadcaster(app, source, service) }
            )
        }
    }
}

/** The first permission going live still needs, as the page explains it. */
internal fun missingLivePermission(context: Context): LiveProblem? {
    fun isGranted(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    return when {
        !isGranted(Manifest.permission.CAMERA) -> LiveProblem.CAMERA_DENIED
        !isGranted(Manifest.permission.RECORD_AUDIO) -> LiveProblem.MICROPHONE_DENIED
        else -> null
    }
}
