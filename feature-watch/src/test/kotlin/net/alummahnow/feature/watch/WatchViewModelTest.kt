package net.alummahnow.feature.watch

import app.cash.turbine.test
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.design.components.ErrorKind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WatchViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() {
        AunLog.enabled = false
        Dispatchers.setMain(dispatcher)
    }

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `loads video then related on its own`() = runTest(dispatcher) {
        WatchViewModel(FakeCatalog(), "v1").state.test {
            assertEquals(WatchUiState.Loading, awaitItem())
            val first = awaitItem() as WatchUiState.Content
            assertEquals("v1", first.video.id)
            // The page shows at once; related arrives after it (the website's loading state).
            assertEquals(RelatedStatus.LOADING, first.relatedStatus)
            val content = expectMostRecentItem() as WatchUiState.Content
            assertEquals(RelatedStatus.LOADED, content.relatedStatus)
            assertEquals(listOf("v2", "v3"), content.related.map { it.id })
            assertEquals(null, content.playlist)
        }
    }

    @Test fun `related failure shows Try again, which loads it`() = runTest(dispatcher) {
        var fail = true
        val catalog = FakeCatalog(relatedResult = { if (fail) networkError() else sampleVideos.drop(1) })
        val vm = WatchViewModel(catalog, "v1")
        dispatcher.scheduler.advanceUntilIdle()
        val failed = vm.state.value as WatchUiState.Content
        assertEquals(RelatedStatus.FAILED, failed.relatedStatus)
        assertEquals(emptyList<Any>(), failed.related)
        fail = false
        vm.retryRelated()
        dispatcher.scheduler.advanceUntilIdle()
        val loaded = vm.state.value as WatchUiState.Content
        assertEquals(RelatedStatus.LOADED, loaded.relatedStatus)
        assertEquals(listOf("v2", "v3"), loaded.related.map { it.id })
    }

    @Test fun `a playlist link loads the list beside the video`() = runTest(dispatcher) {
        val list = net.alummahnow.core.bridge.catalog.PublicPlaylist(
            net.alummahnow.core.bridge.catalog.DiscoveryEntity(
                id = "pl1",
                title = "Seerah",
                titleLocalized = mapOf("ar" to "السيرة"),
                channelName = "Al Kahf",
                channelNameLocalized = mapOf("ar" to "الكهف")
            ),
            sampleVideos
        )
        var fail = true
        val vm = WatchViewModel(FakeCatalog(playlistResult = { if (fail) networkError() else list }), "v1", listId = "pl1")
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(PlaylistLoad.Failed, (vm.state.value as WatchUiState.Content).playlist)
        fail = false
        vm.retryPlaylist()
        dispatcher.scheduler.advanceUntilIdle()
        val ready = (vm.state.value as WatchUiState.Content).playlist as PlaylistLoad.Ready
        assertEquals("السيرة", ready.titleIn("ar"))
        assertEquals("Seerah", ready.titleIn("en"))
        assertEquals("الكهف", ready.ownerIn("ar"))
        assertEquals(sampleVideos.map { it.id }, ready.videos.map { it.id })
    }

    @Test fun `opens where the viewer stopped, by the website's resume rules`() = runTest(dispatcher) {
        val long = { _: String -> sampleDetail().let { it.copy(summary = it.summary.copy(durationSeconds = 2_700)) } }
        WatchViewModel(FakeCatalog(videoResult = long), "v1", { SavedPosition(312.5, 2_700.0) }).state.test {
            skipItems(1)
            assertEquals(312_500L, (awaitItem() as WatchUiState.Content).resumeAtMs)
            cancelAndIgnoreRemainingEvents()
        }
        WatchViewModel(FakeCatalog(videoResult = long), "v1", { SavedPosition(2_650.0, 2_700.0) }).state.test {
            skipItems(1)
            assertEquals("essentially watched: from the start", null, (awaitItem() as WatchUiState.Content).resumeAtMs)
            cancelAndIgnoreRemainingEvents()
        }
        WatchViewModel(FakeCatalog(videoResult = long), "v1", { throw CoreError.Http(500) }).state.test {
            skipItems(1)
            assertEquals("a failed read never blocks the page", null, (awaitItem() as WatchUiState.Content).resumeAtMs)
            cancelAndIgnoreRemainingEvents()
        }
        val short = { id: String -> long(id).copy(isShort = true) }
        WatchViewModel(FakeCatalog(videoResult = short), "v1", { SavedPosition(30.0, 60.0) }).state.test {
            skipItems(1)
            assertEquals("Shorts start from the beginning", null, (awaitItem() as WatchUiState.Content).resumeAtMs)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun `video still processing is shown as not available`() = runTest(dispatcher) {
        WatchViewModel(FakeCatalog(videoResult = { sampleDetail(ready = false) }), "v1").state.test {
            skipItems(1)
            assertEquals(WatchUiState.Error(ErrorKind.NOT_FOUND), awaitItem())
        }
    }

    @Test fun `errors map to localised kinds`() = runTest(dispatcher) {
        WatchViewModel(FakeCatalog(videoResult = { throw CoreError.NotFound(it) }), "x").state.test {
            skipItems(1)
            assertEquals(WatchUiState.Error(ErrorKind.NOT_FOUND), awaitItem())
        }
        WatchViewModel(FakeCatalog(videoResult = { throw CoreError.Http(500) }), "x").state.test {
            skipItems(1)
            assertEquals(WatchUiState.Error(ErrorKind.GENERIC), awaitItem())
        }
    }
}
