package net.alummahnow.feature.studio.live

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.LiveBroadcastService as LiveBroadcastApi
import net.alummahnow.core.bridge.studio.LiveChatLine
import net.alummahnow.core.bridge.studio.LiveChatPage
import net.alummahnow.core.bridge.studio.LiveIngest
import net.alummahnow.core.bridge.studio.LiveRefusal
import net.alummahnow.core.bridge.studio.LiveStreamDraft
import net.alummahnow.core.bridge.studio.LiveStreamStatus
import net.alummahnow.core.bridge.studio.StudioError
import net.alummahnow.core.bridge.studio.StudioLiveRepository
import net.alummahnow.core.bridge.studio.StudioLiveState
import net.alummahnow.core.bridge.studio.StudioLiveStream
import net.alummahnow.core.bridge.studio.TagInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val OWNER = LiveOwner("u1", "c1")

/** The live routes, with every write in [log]. */
internal class FakeLiveRepository : StudioLiveRepository {
    val log = mutableListOf<String>()
    var sentTags: TagInput? = null
    var createError: Throwable? = null
    var createWaits: CompletableDeferred<Unit>? = null
    var ingest: Result<LiveIngest?> = Result.success(FakeEdge.ingest())
    var ingestWaits: CompletableDeferred<Unit>? = null
    var endWaits: CompletableDeferred<Unit>? = null
    var endError: Throwable? = null
    var live: Result<StudioLiveState> = Result.success(StudioLiveState(LiveStreamStatus.LIVE, viewers = 128, isChatOpen = true))
    var lines = listOf<LiveChatLine>()
    val chatAsked = mutableListOf<String?>()
    var sendError: Throwable? = null
    var stream = StudioLiveStream("s1", "Evening adhkar", LiveStreamStatus.ENDED, peakViewers = 164)
    var streams: Result<List<StudioLiveStream>> = Result.success(emptyList())

    override suspend fun liveStreams(channelId: String) = streams.getOrThrow()
    override suspend fun liveStream(streamId: String, channelId: String) = stream
    override suspend fun createLiveStream(channelId: String, draft: LiveStreamDraft): StudioLiveStream {
        createWaits?.await()
        createError?.let { throw it }
        sentTags = draft.tags
        log += "create $channelId ${draft.title} private=${draft.isPrivate} chat=${draft.allowChat}"
        return StudioLiveStream("s1", draft.title, LiveStreamStatus.SCHEDULED)
    }
    override suspend fun updateLiveStream(streamId: String, channelId: String, draft: LiveStreamDraft) {
        log += "update $streamId ${draft.title}"
    }
    override suspend fun deleteLiveStream(streamId: String, channelId: String) {
        log += "delete $streamId"
    }
    override suspend fun encoderIngest(streamId: String, channelId: String): LiveIngest? = ingest.getOrThrow()
    override suspend fun startLiveStream(streamId: String, channelId: String) {
        createError?.let { throw it }
        log += "start $streamId"
    }
    override suspend fun liveState(streamId: String, channelId: String) = live.getOrThrow()
    override suspend fun liveChat(streamId: String, channelId: String, afterId: String?): LiveChatPage {
        chatAsked += afterId
        return LiveChatPage(lines.drop(lines.indexOfFirst { it.id == afterId } + 1))
    }
    override suspend fun sendLiveChat(streamId: String, channelId: String, text: String): LiveChatLine? {
        sendError?.let { throw it }
        log += "chat $text"
        return LiveChatLine("mine", "Noor Studio", text = text)
    }
    override suspend fun liveIngest(streamId: String, channelId: String?): LiveIngest? {
        ingestWaits?.await()
        return ingest.getOrThrow()
    }
    override suspend fun endLiveStream(streamId: String, channelId: String?) {
        endWaits?.await()
        endError?.let { throw it }
        log += "end $streamId $channelId"
    }
}

internal class MemoryLiveStore(var record: LiveRecord? = null) : LiveSessionStore {
    override fun load() = record
    override fun save(record: LiveRecord) {
        this.record = record
    }
    override fun clear() {
        record = null
    }
}

/** The state a broadcast is held in, over the real [LiveBroadcaster] with a camera, an encoder and a server of the tests. */
@OptIn(ExperimentalCoroutinesApi::class)
class LiveSessionTest {
    private val repo = FakeLiveRepository()
    private val store = MemoryLiveStore()
    private val clock = LiveTestClock()
    private val edge = FakeEdge(clock)
    private val foreground = RecordingForegroundController()
    private val encoders = mutableListOf<FakeEncoder>()
    private var camera = FakeFrameSource()
    private var missing: LiveProblem? = null

    private class Rig(val session: LiveSession, val scope: CoroutineScope, val broadcaster: LiveBroadcaster) {
        val state get() = session.state.value
    }

    private fun TestScope.rig(): Rig {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        lateinit var broadcaster: LiveBroadcaster
        val make = { api: LiveBroadcastApi ->
            LiveBroadcaster(
                source = camera,
                service = api,
                edge = edge,
                numbers = MemoryLiveNumbers(),
                foreground = foreground,
                report = {},
                nowMs = { NOW + testScheduler.currentTime },
                uptimeSeconds = { testScheduler.currentTime / 1_000.0 },
                pauseSeconds = { delay((it * 1_000).toLong()) },
                makeEncoder = { _, output -> FakeEncoder(output).also { encoders += it } },
                dispatcher = dispatcher
            ).also { broadcaster = it }
        }
        val session = LiveSession(
            scope = scope,
            repositoryFor = { if (it == OWNER.userId) repo else error("another account") },
            store = store,
            missingPermission = { missing },
            nowMs = { NOW + testScheduler.currentTime },
            makeBroadcaster = make
        )
        return Rig(session, scope, broadcaster)
    }

    /** The scope's loops never end by themselves, so the test ends them. */
    private fun live(block: suspend TestScope.(Rig) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val rig = rig()
        try {
            block(rig)
        } finally {
            rig.scope.cancel()
        }
    }

    private fun Rig.setUp(title: String = "Evening adhkar") {
        session.open(OWNER)
        session.pageShown()
        session.updateDraft { it.copy(title = title) }
    }

    private fun TestScope.goOnAir(rig: Rig): FakeEncoder {
        rig.session.goLive()
        val encoder = encoders.last()
        encoder.emitInit()
        encoder.emitSegment()
        advanceTimeBy(100)
        assertEquals(LiveStep.ON_AIR, rig.state.step)
        return encoder
    }

    @Test fun `a tag that is too long is not cut and stops the start`() = live { rig ->
        rig.setUp()
        val long = "x".repeat(60)
        rig.session.updateDraft { it.copy(tags = TagInput(text = "fiqh, $long")) }
        rig.session.goLive()
        assertEquals(LiveStep.SETUP, rig.state.step)
        assertEquals(LiveProblem.TAGS_LEFT, rig.state.problem)
        assertEquals(TagInput(listOf("fiqh"), long), rig.state.draft.tags)
        assertTrue(repo.log.isEmpty())
        rig.session.updateDraft { it.copy(tags = it.tags?.typed(" salah ")) }
        assertNull(rig.state.problem)
        goOnAir(rig)
        assertEquals(TagInput(listOf("fiqh", "salah")), repo.sentTags)
    }

    @Test fun `from the setup to the page after the stream`() = live { rig ->
        rig.setUp()
        assertEquals(LiveStep.SETUP, rig.state.step)
        assertEquals("back", rig.state.camera?.id)
        rig.session.goLive()
        assertEquals(LiveStep.STARTING, rig.state.step)
        assertEquals(LiveRecord(OWNER, "s1", "Evening adhkar", null), store.record)
        assertNull(rig.state.startedAtMs)

        encoders.last().emitInit()
        encoders.last().emitSegment()
        advanceTimeBy(100)
        assertEquals(LiveStep.ON_AIR, rig.state.step)
        assertEquals(LiveConnection.GOOD, rig.state.connection)
        assertEquals(128L, rig.state.viewers)
        assertNotNull(store.record?.startedAtMs)
        assertEquals(60L, rig.state.elapsedSeconds(rig.state.startedAtMs!! + 60_000))

        rig.session.end()
        advanceTimeBy(20_000)
        assertEquals(LiveStep.ENDED, rig.state.step)
        assertTrue(rig.state.endedHere)
        assertEquals("the server counted more than this device saw", 164L, rig.state.peakViewers)
        assertNull(store.record)
        assertNull("the camera is closed", camera.handler.get())
        assertEquals(listOf("create c1 Evening adhkar private=false chat=true", "end s1 c1"), repo.log)

        repo.stream = repo.stream.copy(hasRecording = true)
        advanceTimeBy(15_000)
        assertTrue(rig.state.hasRecording)
        rig.session.close()
        assertEquals(LiveStep.CLOSED, rig.state.step)
        assertEquals("nothing of an ended stream is deleted", 2, repo.log.size)
    }

    @Test fun `a second stream starts clean`() = live { rig ->
        rig.setUp()
        goOnAir(rig)
        rig.session.end()
        advanceTimeBy(20_000)
        rig.session.close()
        rig.session.open(OWNER)
        assertEquals(LiveStep.SETUP, rig.state.step)
        assertEquals("", rig.state.draft.title)
        assertNull(rig.state.startedAtMs)
        assertNotNull(camera.handler.get())
        rig.session.updateDraft { it.copy(title = "Again") }
        goOnAir(rig)
        assertEquals(LiveStep.ON_AIR, rig.state.step)
    }

    @Test fun `a title is needed`() = live { rig ->
        rig.setUp(title = "  ")
        rig.session.goLive()
        assertTrue(rig.state.isTitleMissing)
        assertEquals(LiveStep.SETUP, rig.state.step)
        rig.session.updateDraft { it.copy(title = "A") }
        assertFalse(rig.state.isTitleMissing)
        assertTrue(repo.log.isEmpty())
    }

    @Test fun `without permission nothing opens and nothing starts`() = live { rig ->
        missing = LiveProblem.CAMERA_DENIED
        rig.setUp()
        assertEquals(LiveProblem.CAMERA_DENIED, rig.state.problem)
        assertNull(camera.handler.get())
        rig.session.goLive()
        assertEquals(LiveStep.SETUP, rig.state.step)
        assertTrue(repo.log.isEmpty())
        assertTrue(foreground.events.isEmpty())

        missing = null
        rig.session.pageShown()
        assertNull(rig.state.problem)
        assertNotNull(camera.handler.get())
    }

    @Test fun `each refusal of the server goes back to the setup with its reason, and the next try reuses the stream`() = live { rig ->
        rig.setUp()
        repo.createError = StudioError.LiveRefused(LiveRefusal.TERMS)
        rig.session.goLive()
        assertEquals(LiveStep.SETUP, rig.state.step)
        assertEquals(LiveProblem.TERMS, rig.state.problem)
        repo.createError = CoreError.Network(IOException("offline"))
        rig.session.goLive()
        assertEquals(LiveProblem.NETWORK, rig.state.problem)

        repo.createError = null
        repo.ingest = Result.failure(StudioError.LiveRefused(LiveRefusal.BUSY))
        rig.session.goLive()
        assertEquals(LiveProblem.BUSY, rig.state.problem)
        assertEquals("s1", rig.state.streamId)
        assertNull(store.record)

        repo.ingest = Result.success(FakeEdge.ingest(transport = "rtmp"))
        rig.session.updateDraft { it.copy(title = "Morning adhkar") }
        rig.session.goLive()
        assertEquals(LiveProblem.NOT_FROM_THIS_DEVICE, rig.state.problem)
        assertEquals(listOf("create c1 Evening adhkar private=false chat=true", "update s1 Morning adhkar"), repo.log)

        rig.session.close()
        assertEquals("the stream nobody saw goes away", "delete s1", repo.log.last())
        assertNull(camera.handler.get())
    }

    @Test fun `the same refusal twice is shown twice`() = live { rig ->
        rig.setUp()
        repo.ingest = Result.failure(StudioError.LiveRefused(LiveRefusal.BUSY))
        repeat(2) {
            rig.session.goLive()
            assertEquals(LiveStep.SETUP, rig.state.step)
            assertEquals(LiveProblem.BUSY, rig.state.problem)
        }
    }

    @Test fun `a planned stream is not deleted when its page is closed`() = live { rig ->
        rig.session.open(OWNER, StudioLiveStream("planned", "Friday khutbah", LiveStreamStatus.SCHEDULED, isPrivate = true))
        rig.session.pageShown()
        assertEquals("Friday khutbah", rig.state.draft.title)
        assertTrue(rig.state.draft.isPrivate)
        rig.session.close()
        assertTrue(repo.log.isEmpty())
    }

    @Test fun `leaving the page keeps the stream, and closes the camera before it`() = live { rig ->
        rig.setUp()
        rig.session.pageHidden()
        assertNull(camera.handler.get())
        rig.session.pageShown()
        assertNotNull(camera.handler.get())
        goOnAir(rig)
        rig.session.pageHidden()
        rig.session.close()
        rig.session.open(LiveOwner("u2", "c2"))
        assertEquals("another account does not take it over", OWNER, rig.state.owner)
        assertEquals(LiveStep.ON_AIR, rig.state.step)
        assertNotNull(camera.handler.get())
        rig.session.pageShown()
        assertEquals(LiveStep.ON_AIR, rig.state.step)
    }

    @Test fun `a start is given up when the app left the screen before it`() = live { rig ->
        rig.setUp()
        repo.createWaits = CompletableDeferred()
        rig.session.goLive()
        rig.session.pageHidden()
        repo.createWaits?.complete(Unit)
        assertEquals(LiveStep.SETUP, rig.state.step)
        assertEquals(LiveProblem.APP_NOT_OPEN, rig.state.problem)
        assertTrue(foreground.events.isEmpty())
    }

    @Test fun `connection lost and back, weak, and paused by a call`() = live { rig ->
        rig.setUp()
        val encoder = goOnAir(rig)
        edge.always(FakeEdge.Reply.None)
        encoder.emitSegment()
        advanceTimeBy(3_000)
        assertEquals(LiveStep.ON_AIR, rig.state.step)
        assertEquals(LiveConnection.RECONNECTING, rig.state.connection)
        edge.always(FakeEdge.Reply.Status(201))
        advanceTimeBy(30_000)
        assertTrue(rig.state.connection == LiveConnection.GOOD || rig.state.connection == LiveConnection.WEAK)

        camera.emit(LiveSourceEvent.Interrupted(LiveInterruption.IN_USE_ELSEWHERE))
        assertEquals(LiveConnection.PAUSED_IN_USE, rig.state.connection)
        assertEquals(LiveStep.ON_AIR, rig.state.step)
        camera.emit(LiveSourceEvent.Resumed)
        assertTrue(rig.state.connection != LiveConnection.PAUSED_IN_USE)
    }

    @Test fun `cancel before the first picture takes the stream away`() = live { rig ->
        rig.setUp()
        rig.session.goLive()
        rig.session.cancelStart()
        advanceTimeBy(20_000)
        assertEquals(LiveStep.SETUP, rig.state.step)
        assertFalse(rig.state.isCancelling)
        assertNull(rig.state.streamId)
        assertNull(rig.state.problem)
        assertEquals("delete s1", repo.log.last())
        assertNull(store.record)
        goOnAir(rig)
    }

    @Test fun `cancel while the stream is still being made`() = live { rig ->
        rig.setUp()
        repo.createWaits = CompletableDeferred()
        rig.session.goLive()
        rig.session.cancelStart()
        assertTrue(rig.state.isCancelling)
        repo.createWaits?.complete(Unit)
        assertEquals(LiveStep.SETUP, rig.state.step)
        assertEquals("delete s1", repo.log.last())
        assertTrue(encoders.isEmpty())
    }

    @Test fun `End stream in the notification before the first picture goes back to the setup`() = live { rig ->
        rig.setUp()
        val ingestWaits = CompletableDeferred<Unit>()
        repo.ingestWaits = ingestWaits
        rig.session.goLive()
        assertEquals(LiveStep.STARTING, rig.state.step)
        rig.broadcaster.requestEnd()
        ingestWaits.complete(Unit)
        assertEquals(LiveStep.SETUP, rig.state.step)
        assertEquals("delete s1", repo.log.last())
        assertTrue(encoders.isEmpty())
    }

    @Test fun `ending while the camera still opens again sends nothing more`() = live { rig ->
        rig.setUp()
        goOnAir(rig)
        camera.emit(LiveSourceEvent.Failed(LiveSourceFailure.System(4)))
        assertNull("off air the camera is closed", camera.handler.get())
        val cameraWaits = CompletableDeferred<Unit>()
        camera.startWaits = cameraWaits
        rig.session.goLive()
        assertEquals(LiveStep.STARTING, rig.state.step)
        rig.session.end()
        advanceTimeBy(1_000)
        cameraWaits.complete(Unit)
        advanceTimeBy(20_000)
        assertEquals(LiveStep.ENDED, rig.state.step)
        assertEquals("end s1 c1", repo.log.last())
        assertEquals("no second encoder was made", 1, encoders.size)
        assertNull("and the camera closed again", camera.handler.get())
    }

    @Test fun `signing out while the server does not answer still stops the picture`() = live { rig ->
        rig.setUp()
        goOnAir(rig)
        repo.endWaits = CompletableDeferred()
        rig.session.leave("u1")
        delay(1) // lets the camera close
        assertEquals(LiveStep.CLOSED, rig.state.step)
        assertEquals("stop", foreground.events.last())
        assertNull(camera.handler.get())
        assertNull(store.record)
    }

    @Test fun `an end that is still under way does not reach into the next account's stream`() = live { rig ->
        rig.setUp()
        goOnAir(rig)
        val endWaits = CompletableDeferred<Unit>()
        repo.endWaits = endWaits
        rig.broadcaster.requestEnd() // the notification's own, which no page can cancel
        advanceTimeBy(1_000)
        assertEquals(LiveStep.ENDING, rig.state.step)
        rig.session.leave("u1")
        delay(1)
        rig.session.open(LiveOwner("u2", "c2"))
        rig.session.pageShown()
        val before = foreground.events.size
        endWaits.complete(Unit)
        advanceTimeBy(20_000)
        assertEquals(LiveStep.SETUP, rig.state.step)
        assertEquals(LiveBroadcasterState.Previewing, rig.broadcaster.state.value)
        assertEquals(before, foreground.events.size)
    }

    @Test fun `a stream that stopped can go on or be ended`() = live { rig ->
        rig.setUp()
        goOnAir(rig)
        val started = rig.state.startedAtMs
        camera.emit(LiveSourceEvent.Failed(LiveSourceFailure.System(4)))
        assertEquals(LiveStep.STOPPED, rig.state.step)
        assertEquals(LiveProblem.CAMERA_FAILED, rig.state.problem)
        assertNotNull(store.record)

        goOnAir(rig)
        assertEquals("the same stream, with its first start", started, rig.state.startedAtMs)
        assertEquals(1, repo.log.count { it.startsWith("create") })

        camera.emit(LiveSourceEvent.Failed(LiveSourceFailure.System(4)))
        rig.session.end()
        advanceTimeBy(20_000)
        assertEquals(LiveStep.ENDED, rig.state.step)
        assertEquals("end s1 c1", repo.log.last())
    }

    @Test fun `an end the server does not confirm can be tried again`() = live { rig ->
        rig.setUp()
        goOnAir(rig)
        repo.endError = StudioError.Forbidden()
        rig.session.end()
        advanceTimeBy(20_000)
        assertEquals(LiveStep.STOPPED, rig.state.step)
        assertEquals(LiveProblem.END_NOT_CONFIRMED, rig.state.problem)
        rig.session.end()
        advanceTimeBy(20_000)
        assertEquals(LiveProblem.END_NOT_CONFIRMED, rig.state.problem)
        assertEquals(LiveStep.STOPPED, rig.state.step)
        assertNotNull("the next start of the app asks again", store.record)
        repo.endError = null
        rig.session.end()
        advanceTimeBy(20_000)
        assertEquals(LiveStep.ENDED, rig.state.step)
        assertNull(store.record)
    }

    @Test fun `ended somewhere else`() = live { rig ->
        rig.setUp()
        val encoder = goOnAir(rig)
        edge.always(FakeEdge.Reply.Status(410))
        repo.ingest = Result.success(null)
        encoder.emitSegment()
        advanceTimeBy(5_000)
        assertEquals(LiveStep.ENDED, rig.state.step)
        assertFalse(rig.state.endedHere)
    }

    @Test fun `a new process offers to end the stream it finds on the server`() = live { rig ->
        store.record = LiveRecord(OWNER, "s9", "Evening adhkar", NOW - 60_000)
        rig.session.restore("u2")
        assertEquals("not this account's", LiveStep.CLOSED, rig.state.step)
        rig.session.restore("u1")
        assertEquals(LiveStep.LEFT_OVER, rig.state.step)
        assertEquals("Evening adhkar", rig.state.draft.title)
        assertNull(rig.state.chatCount)
        rig.session.end()
        advanceTimeBy(1_000)
        assertEquals(LiveStep.ENDED, rig.state.step)
        assertEquals("end s9 c1", repo.log.single())
        assertNull(store.record)
    }

    @Test fun `a new process goes on with the same stream`() = live { rig ->
        store.record = LiveRecord(OWNER, "s9", "Evening adhkar", NOW - 60_000)
        rig.session.restore("u1")
        rig.session.pageShown()
        goOnAir(rig)
        assertEquals("s9", rig.state.streamId)
        assertEquals(NOW - 60_000, rig.state.startedAtMs)
        assertTrue("no second stream is made", repo.log.isEmpty())
    }

    @Test fun `a new process forgets a stream the server has ended, and asks when it cannot know`() = live { rig ->
        val record = LiveRecord(OWNER, "s9", "Evening adhkar", NOW)
        store.record = record
        repo.live = Result.success(StudioLiveState(LiveStreamStatus.ENDED))
        rig.session.restore("u1")
        assertEquals(LiveStep.CLOSED, rig.state.step)
        assertNull(store.record)

        store.record = record
        repo.live = Result.failure(CoreError.Network(IOException("offline")))
        val second = rig()
        second.session.restore("u1")
        assertEquals(LiveStep.LEFT_OVER, second.state.step)
        repo.endError = CoreError.Network(IOException("offline"))
        second.session.end()
        advanceTimeBy(1_000)
        assertEquals(LiveProblem.END_NOT_CONFIRMED, second.state.problem)
        second.scope.cancel()
    }

    @Test fun `signing out ends the stream first`() = live { rig ->
        rig.setUp()
        goOnAir(rig)
        rig.session.leave("u2")
        assertEquals(LiveStep.ON_AIR, rig.state.step)
        rig.session.leave("u1")
        assertEquals("end s1 c1", repo.log.last())
        assertEquals(LiveStep.CLOSED, rig.state.step)
        assertNull(store.record)
        assertNull(camera.handler.get())
    }

    @Test fun `chat is read from where it was, counted once, and written`() = live { rig ->
        repo.lines = listOf(LiveChatLine("m1", "Maryam", text = "Salam"), LiveChatLine("m2", "Omar", text = "Clear"))
        rig.setUp()
        goOnAir(rig)
        assertEquals(2, rig.state.chatCount)
        rig.session.setChatText(" Welcome ")
        rig.session.sendChat()
        assertEquals("chat Welcome", repo.log.last())
        assertEquals("", rig.state.chatText)
        assertEquals(3, rig.state.chatCount)

        repo.lines = repo.lines + LiveChatLine("m3", "Yusuf", text = "Which one?") + LiveChatLine("mine", "Noor Studio", text = "Welcome")
        advanceTimeBy(11_000)
        assertEquals("a message before the creator's own is not skipped", listOf(null, "m2"), repo.chatAsked)
        assertEquals(4, rig.state.chatCount)

        repo.sendError = StudioError.LiveRefused(LiveRefusal.CHAT_SLOW)
        rig.session.setChatText("More")
        rig.session.sendChat()
        assertEquals(LiveProblem.CHAT_SLOW, rig.state.chatProblem)
        assertEquals("what was written stays", "More", rig.state.chatText)
    }

    private companion object {
        const val NOW = 1_797_811_200_000L
    }
}
