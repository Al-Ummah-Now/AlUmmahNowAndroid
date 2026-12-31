package net.alummahnow.feature.home

import app.cash.turbine.test
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.model.Rail
import net.alummahnow.core.bridge.model.RailKind
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.design.components.ErrorKind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() {
        AunLog.enabled = false
        Dispatchers.setMain(dispatcher)
    }

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `loads rails`() = runTest(dispatcher) {
        val vm = HomeViewModel(FakeCatalog())
        vm.state.test {
            assertEquals(HomeUiState.Loading, awaitItem())
            val content = awaitItem() as HomeUiState.Content
            assertEquals(listOf(RailKind.TRENDING, RailKind.RECENT), content.rails.map { it.kind })
        }
    }

    @Test fun `first load failure shows a network error, retry recovers`() = runTest(dispatcher) {
        val catalog = FakeCatalog(railsResult = { networkError() })
        val vm = HomeViewModel(catalog)
        vm.state.test {
            assertEquals(HomeUiState.Loading, awaitItem())
            assertEquals(HomeUiState.Error(ErrorKind.NETWORK), awaitItem())
            catalog.railsResult = { emptyList() }
            vm.load()
            assertEquals(HomeUiState.Loading, awaitItem())
            assertTrue(awaitItem() is HomeUiState.Content)
        }
    }

    @Test fun `failed refresh keeps the rails already on screen`() = runTest(dispatcher) {
        val catalog = FakeCatalog()
        val vm = HomeViewModel(catalog)
        vm.state.test {
            skipItems(1)
            val loaded = awaitItem() as HomeUiState.Content
            catalog.railsResult = { networkError() }
            vm.load()
            assertEquals(loaded.copy(isRefreshing = true), awaitItem())
            assertEquals(loaded.copy(isRefreshing = false), awaitItem())
        }
        assertEquals(2, catalog.homeCalls)
    }

    @Test fun `Shorts stand apart from the rails, which leave them out`() = runTest(dispatcher) {
        val shorts = sampleShorts(5)
        val vm = HomeViewModel(
            FakeCatalog(
                railsResult = { listOf(Rail(RailKind.TRENDING, shorts.take(1) + sampleVideos), Rail(RailKind.RECENT, shorts)) },
                shortsResult = { VideoFeedPage(shorts) }
            )
        )
        assertTrue(vm.shorts.value.isWaiting)
        advanceUntilIdle()
        assertEquals(shorts, vm.shorts.value.videos)
        val rails = (vm.state.value as HomeUiState.Content).rails
        assertEquals("a rail of Shorts only is gone", listOf(RailKind.TRENDING), rails.map { it.kind })
        assertEquals(sampleVideos, rails.single().videos)
    }

    @Test fun `Shorts that cannot be read leave Home as it is, and a refresh asks again`() = runTest(dispatcher) {
        val catalog = FakeCatalog(shortsResult = { networkError() })
        val vm = HomeViewModel(catalog)
        advanceUntilIdle()
        assertTrue(vm.state.value is HomeUiState.Content)
        assertFalse("no row and no placeholders", vm.shorts.value.isShown)
        catalog.shortsResult = { VideoFeedPage(sampleShorts(4)) }
        vm.load()
        advanceUntilIdle()
        assertEquals(4, vm.shorts.value.videos.size)
        catalog.shortsResult = { networkError() }
        vm.load()
        advanceUntilIdle()
        assertEquals("a failed refresh keeps the row", 4, vm.shorts.value.videos.size)
    }

    @Test fun `the row knows when its pictures stop working`() = runTest(dispatcher) {
        val later = Instant.now().plusSeconds(3_600)
        val catalog = FakeCatalog(shortsResult = { VideoFeedPage(sampleShorts(4), goodUntil = later) })
        val vm = HomeViewModel(catalog)
        advanceUntilIdle()
        assertEquals(later, vm.shorts.value.goodUntil)
        // Over as it comes: asking at once again would never end
        catalog.shortsResult = { VideoFeedPage(sampleShorts(4), goodUntil = Instant.now()) }
        vm.loadShorts()
        advanceUntilIdle()
        assertNull(vm.shorts.value.goodUntil)
    }
}
