package net.alummahnow.feature.studio.live

import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.yield
import net.alummahnow.core.bridge.studio.LiveBroadcastService
import net.alummahnow.core.bridge.studio.LiveIngest
import net.alummahnow.core.bridge.studio.LiveStreamKey

/** Deterministic clock that advances only on pauses or slow edge replies. */
internal class LiveTestClock {
    @Volatile
    var seconds: Double = 0.0
    val pauses = CopyOnWriteArrayList<Double>()

    suspend fun pause(duration: Double) {
        pauses += duration
        seconds += duration
        yield()
    }
}

/**
 * Fake live edge enforcing `apps/api-videos/src/lib/live/edge.ts` rules: valid names, MIME types, no overwrites,
 * no segment or init listed before storage, and `master.m3u8` before `index.m3u8`.
 */
internal class FakeEdge(
    private val clock: LiveTestClock? = null
) : LiveEdgeSender {
    sealed interface Reply {
        data class Status(val code: Int, val body: String = "") : Reply
        data object None : Reply
        data class Slow(val seconds: Double) : Reply
    }

    private val lock = Any()
    private val replies = ArrayDeque<Reply>()
    private var fallback: Reply = Reply.Status(201)
    private var acceptedKey: String = KEY
    private val stored = LinkedHashMap<String, ByteArray>()
    private val log = mutableListOf<String>()
    private val broken = mutableListOf<String>()

    fun script(vararg next: Reply) = synchronized(lock) { replies.addAll(next) }
    fun always(reply: Reply) = synchronized(lock) { fallback = reply }
    fun acceptKey(key: String) = synchronized(lock) { acceptedKey = key }

    val requests: List<String> get() = synchronized(lock) { log.toList() }
    val violations: List<String> get() = synchronized(lock) { broken.toList() }
    val segments: List<String> get() = requests.filter { it.startsWith("720/seg_") && !it.contains(' ') }
    fun text(path: String): String = synchronized(lock) { stored[path]?.let { String(it, StandardCharsets.UTF_8) }.orEmpty() }

    override suspend fun put(data: ByteArray, url: String, contentType: String): LiveEdgeReply {
        yield()
        return synchronized(lock) { answerLocked(data, url, contentType) }
    }

    private fun answerLocked(data: ByteArray, url: String, contentType: String): LiveEdgeReply {
        val pathPart = url.substringAfter("://").substringAfter("/")
        val parts = pathPart.split('/').filter { it.isNotEmpty() }
        // /ingest/<session>/<key>/<file...>
        val keyPart = parts.getOrElse(2) { "" }
        val filePath = parts.drop(3).joinToString("/")
        val reply = if (replies.isEmpty()) fallback else replies.removeFirst()

        var status = 201
        var body = ""
        when (reply) {
            is Reply.Status -> {
                status = reply.code
                body = reply.body
            }
            Reply.None -> {
                log += "$filePath none"
                throw LiveNoAnswer("IOException")
            }
            is Reply.Slow -> clock?.let { it.seconds += reply.seconds }
        }
        if (status == 201 && keyPart != acceptedKey) {
            status = 403
            body = "Bad stream key"
        }
        if (status != 201) {
            log += "$filePath $status"
            return LiveEdgeReply(status, body.toByteArray(StandardCharsets.UTF_8))
        }
        checkRulesLocked(filePath, data, contentType)
        log += filePath
        stored[filePath] = data.copyOf()
        return LiveEdgeReply(201, ByteArray(0))
    }

    private fun checkRulesLocked(path: String, data: ByteArray, contentType: String) {
        if (!VALID_PATH.matches(path)) broken += "name $path"
        val isPlaylist = path.endsWith(".m3u8")
        val expectedMime = if (isPlaylist) "application/vnd.apple.mpegurl" else "video/mp4"
        if (contentType != expectedMime) broken += "type $path"
        if (!isPlaylist && stored[path] != null && !stored[path]!!.contentEquals(data)) broken += "overwrote $path"
        if (isPlaylist) checkPlaylistLocked(path, data)
    }

    private fun checkPlaylistLocked(path: String, data: ByteArray) {
        val lines = String(data, StandardCharsets.UTF_8).trimEnd().split('\n')
        if (lines.firstOrNull() != "#EXTM3U") broken += "header $path"
        if (path == "master.m3u8") return
        if (stored["master.m3u8"] == null) broken += "playlist before master"
        val referenced = lines.filterNot { it.startsWith("#") } +
            lines.mapNotNull { MAP_URI.find(it)?.groupValues?.get(1) }
        for (name in referenced) {
            if (stored["720/$name"] == null) broken += "$name listed before it was stored"
        }
    }

    companion object {
        const val SESSION = "00000000-0000-4000-8000-00000000000a"
        const val KEY = "1.S3cretKey_abc-DEF"
        private val VALID_PATH = Regex("""master\.m3u8|720/index\.m3u8|720/init(_\d{1,3})?\.mp4|720/seg_\d{1,20}\.m4s""")
        private val MAP_URI = Regex("""URI="([^"]+)"""")

        fun ingest(session: String = SESSION, key: String = KEY, transport: String = LiveIngest.HTTPS_HLS): LiveIngest =
            LiveIngest(transport = transport, url = "https://live.example.test/ingest/$session", streamKey = LiveStreamKey(key))
    }
}

internal class MemoryLiveNumbers : LiveNumberStore {
    private val map = mutableMapOf<String, LiveNumbers>()

    override fun numbers(sessionId: String): LiveNumbers? = synchronized(map) { map[sessionId] }

    override fun save(numbers: LiveNumbers, sessionId: String) {
        synchronized(map) { map[sessionId] = numbers }
    }
}

internal class FakeLiveBroadcastService(
    ingestReplies: List<Result<LiveIngest?>> = listOf(Result.success(FakeEdge.ingest())),
    endErrors: List<Throwable?> = listOf(null)
) : LiveBroadcastService {
    private val ingests = ArrayDeque(ingestReplies)
    private val endings = ArrayDeque(endErrors)
    val asked = AtomicInteger(0)
    val ended = AtomicInteger(0)

    override suspend fun liveIngest(streamId: String, channelId: String?): LiveIngest? {
        asked.incrementAndGet()
        val result = if (ingests.size > 1) ingests.removeFirst() else ingests.first()
        return result.getOrThrow()
    }

    override suspend fun endLiveStream(streamId: String, channelId: String?) {
        ended.incrementAndGet()
        val error = if (endings.size > 1) endings.removeFirst() else endings.first()
        if (error != null) throw error
    }
}

internal class FakeEncoder(
    val output: (LiveEncoderOutput) -> Unit
) : LiveEncoding {
    val bitrates = CopyOnWriteArrayList<Int>()
    val muted = AtomicReference(false)
    val interruptions = AtomicInteger(0)
    val finished = AtomicReference(false)
    val videoFrames = AtomicInteger(0)
    val audioFrames = AtomicInteger(0)
    override var droppedFrames: Int = 0

    override fun appendVideo(frame: LiveVideoFrame) {
        videoFrames.incrementAndGet()
    }

    override fun appendAudio(frame: LiveAudioFrame) {
        audioFrames.incrementAndGet()
    }

    override fun setBitrate(bitrate: Int) {
        bitrates += bitrate
    }

    override fun setMuted(muted: Boolean) {
        this.muted.set(muted)
    }

    override fun interrupt() {
        interruptions.incrementAndGet()
    }

    override suspend fun finish() {
        finished.set(true)
    }

    fun emitInit(run: Int = 0) = output(LiveEncoderOutput.Initialization(run, byteArrayOf(9)))

    fun emitSegment(run: Int = 0, duration: Double = 2.0, bitrate: Int = LiveFormat.MAX_BITRATE) =
        output(LiveEncoderOutput.Segment(run, byteArrayOf(run.toByte()), duration, 1_797_811_200_000L, bitrate))
}

internal class FakeFrameSource(
    private val failure: LiveSourceFailure? = null,
    private val isUpright: Boolean = false,
    private val torchSupported: Boolean = true
) : LiveFrameSource {
    val handler = AtomicReference<((LiveSourceEvent) -> Unit)?>(null)
    val selectedCameraId = AtomicReference("back")
    val selectedMicId = AtomicReference("phone")
    val torchState = AtomicReference(false)

    private val cameraList = listOf(LiveDevice("back", "Back"), LiveDevice("front", "Front"))
    private val micList = listOf(LiveDevice("phone", "Phone"), LiveDevice("headset", "Headset"))

    /** While set, the camera takes that long to open. */
    var startWaits: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    override suspend fun start(onEvent: (LiveSourceEvent) -> Unit) {
        startWaits?.await()
        if (failure != null) throw LiveSourceException(failure)
        handler.set(onEvent)
    }

    override suspend fun stop() {
        handler.set(null)
        torchState.set(false)
    }

    override suspend fun lockOrientation(): Boolean = isUpright

    override suspend fun cameras(): List<LiveDevice> = cameraList

    override suspend fun microphones(): List<LiveDevice> = micList

    override suspend fun currentCamera(): LiveDevice? = cameraList.firstOrNull { it.id == selectedCameraId.get() }

    override suspend fun currentMicrophone(): LiveDevice? = micList.firstOrNull { it.id == selectedMicId.get() }

    override suspend fun selectCamera(id: String) {
        selectedCameraId.set(id)
        torchState.set(false)
    }

    override suspend fun selectMicrophone(id: String) {
        selectedMicId.set(id)
    }

    override suspend fun hasTorch(): Boolean = torchSupported && selectedCameraId.get() == "back"

    override suspend fun setTorchEnabled(enabled: Boolean): Boolean {
        if (!hasTorch()) return false
        torchState.set(enabled)
        return true
    }

    fun emit(event: LiveSourceEvent) {
        handler.get()?.invoke(event)
    }
}

internal class RecordingForegroundController : LiveForegroundController {
    val events = CopyOnWriteArrayList<String>()

    var isAllowed = true

    override fun start(broadcaster: LiveBroadcaster, title: String, state: LiveBroadcasterState): Boolean {
        if (isAllowed) events += "start:$title:${state.javaClass.simpleName}"
        return isAllowed
    }

    override fun update(title: String, state: LiveBroadcasterState) {
        events += "update:$title:${state.javaClass.simpleName}"
    }

    override fun stop(broadcaster: LiveBroadcaster) {
        events += "stop"
    }
}
