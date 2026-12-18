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

    @Test fun `loads video and related`() = runTest(dispatcher) {
        WatchViewModel(FakeCatalog(), "v1").state.test {
            assertEquals(WatchUiState.Loading, awaitItem())
            val content = awaitItem() as WatchUiState.Content
            assertEquals("v1", content.video.id)
            assertEquals(listOf("v2", "v3"), content.related.map { it.id })
        }
    }

    @Test fun `opens where the viewer stopped, by the website's resume rules`() = runTest(dispatcher) {
        val long = { _: String -> sampleDetail().let { it.copy(summary = it.summary.copy(durationSeconds = 2_700)) } }
        WatchViewModel(FakeCatalog(videoResult = long), "v1", { SavedPosition(312.5, 2_700.0) }).state.test {
            skipItems(1)
            assertEquals(312_500L, (awaitItem() as WatchUiState.Content).resumeAtMs)
        }
        WatchViewModel(FakeCatalog(videoResult = long), "v1", { SavedPosition(2_650.0, 2_700.0) }).state.test {
            skipItems(1)
            assertEquals("essentially watched: from the start", null, (awaitItem() as WatchUiState.Content).resumeAtMs)
        }
        WatchViewModel(FakeCatalog(videoResult = long), "v1", { throw CoreError.Http(500) }).state.test {
            skipItems(1)
            assertEquals("a failed read never blocks the page", null, (awaitItem() as WatchUiState.Content).resumeAtMs)
        }
        val short = { id: String -> long(id).copy(isShort = true) }
        WatchViewModel(FakeCatalog(videoResult = short), "v1", { SavedPosition(30.0, 60.0) }).state.test {
            skipItems(1)
            assertEquals("Shorts start from the beginning", null, (awaitItem() as WatchUiState.Content).resumeAtMs)
        }
    }

    @Test fun `related failure does not break the page`() = runTest(dispatcher) {
        WatchViewModel(FakeCatalog(relatedResult = { networkError() }), "v1").state.test {
            skipItems(1)
            assertEquals(emptyList<Any>(), (awaitItem() as WatchUiState.Content).related)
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
