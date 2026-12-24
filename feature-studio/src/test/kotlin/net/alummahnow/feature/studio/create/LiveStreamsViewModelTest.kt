package net.alummahnow.feature.studio.create

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.studio.LiveStreamStatus
import net.alummahnow.core.bridge.studio.StudioLiveStream
import net.alummahnow.feature.studio.live.FakeLiveRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LiveStreamsViewModelTest {
    private val repo = FakeLiveRepository()
    private val streams = listOf(StudioLiveStream("s1", "Friday khutbah", LiveStreamStatus.SCHEDULED))

    @Before fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun reset() = Dispatchers.resetMain()

    @Test fun `a first failure can be tried again`() {
        repo.streams = Result.failure(IOException("offline"))
        val model = LiveStreamsViewModel(repo, "c1")
        assertEquals(LiveStreamsState.Loading, model.state.value)
        model.load()
        assertEquals(LiveStreamsState.Failed, model.state.value)
        repo.streams = Result.success(streams)
        model.load()
        assertEquals(LiveStreamsState.Content(streams), model.state.value)
    }

    @Test fun `a failed refresh keeps the list`() {
        repo.streams = Result.success(streams)
        val model = LiveStreamsViewModel(repo, "c1").apply { load() }
        repo.streams = Result.failure(IOException("offline"))
        model.load()
        assertEquals(LiveStreamsState.Content(streams), model.state.value)
    }
}
