package net.alummahnow.feature.studio.live

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.LiveIngest
import net.alummahnow.core.bridge.studio.LiveRefusal
import net.alummahnow.core.bridge.studio.LiveStreamKey
import net.alummahnow.core.bridge.studio.LiveStreamStatus
import net.alummahnow.core.bridge.studio.StudioError
import net.alummahnow.core.bridge.studio.StudioLiveState
import net.alummahnow.core.bridge.studio.TagInput
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LiveEncoderViewModelTest {
    private val repo = FakeLiveRepository()
    private val made = mutableListOf<String>()
    private val dispatcher = UnconfinedTestDispatcher()

    @Before fun main() = Dispatchers.setMain(dispatcher)

    @After fun reset() = Dispatchers.resetMain()

    private fun page(streamId: String? = null, block: suspend TestScope.(LiveEncoderViewModel) -> Unit) = runTest(dispatcher) {
        val model = LiveEncoderViewModel(repo, "c1", streamId, onStream = { made += it }, nowMs = { 1_000 })
        try {
            model.setVisible(true)
            block(model)
        } finally {
            model.setVisible(false)
        }
    }

    private fun server(status: LiveStreamStatus, receiving: Boolean = false, viewers: Long? = null) {
        repo.stream = repo.stream.copy(status = status)
        repo.live = Result.success(StudioLiveState(status, isReceiving = receiving, viewers = viewers))
    }

    @Test fun `from the title to the page after the stream`() = page { model ->
        server(LiveStreamStatus.SCHEDULED)
        model.create()
        assertTrue(model.state.value.isTitleMissing)
        assertTrue(repo.log.isEmpty())

        model.updateDraft { it.copy(title = "Evening adhkar") }
        assertFalse(model.state.value.isTitleMissing)
        model.create()
        assertEquals(EncoderStep.READY, model.state.value.step)
        assertNotNull(model.state.value.ingest)
        assertFalse(model.state.value.isReceiving)
        assertEquals(listOf("s1"), made)

        server(LiveStreamStatus.SCHEDULED, receiving = true)
        advanceTimeBy(5_001)
        assertTrue(model.state.value.isReceiving)

        model.goLive()
        assertEquals(EncoderStep.ON_AIR, model.state.value.step)
        server(LiveStreamStatus.LIVE, receiving = true, viewers = 40)
        advanceTimeBy(5_001)
        assertEquals(40L, model.state.value.viewers)

        model.end()
        assertEquals(EncoderStep.ENDED, model.state.value.step)
        assertNull("the key is gone with the stream", model.state.value.ingest)
        assertEquals("the server's own count is the higher one", 164L, model.state.value.peakViewers)
        assertEquals(listOf("create c1 Evening adhkar private=false chat=true", "start s1", "end s1 c1"), repo.log)
    }

    @Test fun `a tag that is too long is not cut and stops the stream from being made`() = page { model ->
        server(LiveStreamStatus.SCHEDULED)
        val long = "x".repeat(60)
        model.updateDraft { it.copy(title = "Evening adhkar", tags = TagInput(text = "fiqh, $long")) }
        model.create()
        assertEquals(LiveProblem.TAGS_LEFT, model.state.value.problem)
        assertEquals(TagInput(listOf("fiqh"), long), model.state.value.draft.tags)
        assertTrue(repo.log.isEmpty())
        model.updateDraft { it.copy(tags = it.tags?.typed(" salah ")) }
        assertNull(model.state.value.problem)
        model.create()
        assertEquals(EncoderStep.READY, model.state.value.step)
        assertEquals(TagInput(listOf("fiqh", "salah")), repo.sentTags)
    }

    @Test fun `go live comes first, then the picture`() {
        server(LiveStreamStatus.SCHEDULED)
        page("s1") { model ->
            val moved = LiveIngest("rtmp", "rtmp://other.example.test/live", LiveStreamKey("k-2"))
            repo.ingest = Result.success(moved)
            model.goLive()
            assertEquals(EncoderStep.ON_AIR, model.state.value.step)
            assertFalse("the encoder was not started yet", model.state.value.hasPicture)
            assertEquals("the server it moved to", moved, model.state.value.ingest)

            server(LiveStreamStatus.LIVE, receiving = true)
            advanceTimeBy(5_001)
            assertTrue(model.state.value.hasPicture)
            server(LiveStreamStatus.LIVE, receiving = false)
            advanceTimeBy(5_001)
            assertFalse(model.state.value.isReceiving)
            assertTrue("lost, not waited for", model.state.value.hasPicture)
        }
    }

    @Test fun `the steps follow the kind of address`() {
        fun way(transport: String) = EncoderWay.of(LiveIngest(transport, "", LiveStreamKey("k")))
        assertEquals(EncoderWay.RTMP, way("rtmp"))
        assertEquals(EncoderWay.RTMP, way("rtmps"))
        assertEquals(EncoderWay.HTTPS, way("https-hls"))
        assertEquals(EncoderWay.OTHER, way("srt"))
    }

    @Test fun `a stream made earlier opens as it is on the server`() {
        server(LiveStreamStatus.LIVE, receiving = true)
        page("s1") { assertEquals(EncoderStep.ON_AIR, it.state.value.step) }
        server(LiveStreamStatus.ENDED)
        page("s1") { assertEquals(EncoderStep.ENDED, it.state.value.step) }
    }

    @Test fun `ended somewhere else`() {
        server(LiveStreamStatus.LIVE, receiving = true)
        page("s1") { model ->
            server(LiveStreamStatus.ENDED)
            advanceTimeBy(5_001)
            assertEquals(EncoderStep.ENDED, model.state.value.step)
        }
    }

    @Test fun `a refusal is explained and the page stays`() {
        server(LiveStreamStatus.SCHEDULED, receiving = true)
        page("s1") { model ->
            repo.createError = StudioError.LiveRefused(LiveRefusal.NOT_NOW)
            model.goLive()
            assertEquals(EncoderStep.READY, model.state.value.step)
            assertEquals(LiveProblem.NOT_NOW, model.state.value.problem)
            assertFalse(model.state.value.isWorking)
        }
    }

    @Test fun `no settings from the server can be tried again`() {
        server(LiveStreamStatus.SCHEDULED)
        val ingest = repo.ingest
        repo.ingest = Result.failure(CoreError.Unavailable("offline"))
        page("s1") { model ->
            assertEquals(EncoderStep.FAILED, model.state.value.step)
            repo.ingest = ingest
            model.retry()
            assertEquals(EncoderStep.READY, model.state.value.step)
        }
    }

    @Test fun `a stream deleted meanwhile says so`() {
        server(LiveStreamStatus.SCHEDULED)
        page("s1") { model ->
            repo.live = Result.failure(CoreError.NotFound("s1"))
            advanceTimeBy(5_001)
            assertEquals(LiveProblem.REMOVED, model.state.value.problem)
        }
    }
}
