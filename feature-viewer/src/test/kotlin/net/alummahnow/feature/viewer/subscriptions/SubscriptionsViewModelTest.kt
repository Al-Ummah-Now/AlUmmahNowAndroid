package net.alummahnow.feature.viewer.subscriptions

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.viewer.SubscribedChannel
import net.alummahnow.core.bridge.viewer.SubscriptionChange
import net.alummahnow.core.bridge.viewer.SubscriptionChanges
import net.alummahnow.core.bridge.viewer.SubscriptionCounts
import net.alummahnow.core.bridge.viewer.SubscriptionFilter
import net.alummahnow.core.bridge.viewer.SubscriptionQuery
import net.alummahnow.core.bridge.viewer.ViewerRejected
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.fixtures.FakeViewerRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SubscriptionsViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun main() = Dispatchers.setMain(dispatcher)

    @After
    fun reset() = Dispatchers.resetMain()

    private fun channels(count: Int) = List(count) {
        SubscribedChannel("c$it", "Channel $it", null, isLive = it == 0, hasNew = it in 1..2)
    }

    private fun repository(count: Int) = FakeViewerRepository().apply { subscribedChannels = channels(count) }

    private fun TestScope.page(repository: ViewerRepository) = SubscriptionsViewModel(repository, "en").also { runCurrent() }

    private val SubscriptionsViewModel.ids get() = state.value.channels?.map { it.id }

    @Test
    fun `the row reads page after page, and a channel that moved is shown once`() = runTest(dispatcher) {
        val repo = repository(45)
        val row = SubscriptionRowViewModel(repo) { 0 }
        runCurrent()
        assertEquals(45, row.state.value.total)
        // Someone went live: the last of the first page is the first of the second
        repo.subscribedChannels = listOf(SubscribedChannel("c44", "Channel 44", null, isLive = true)) + channels(44)
        row.loadMore()
        runCurrent()
        val shown = row.state.value.channels.map { it.id }
        assertEquals(shown.distinct(), shown)
        assertFalse(row.state.value.hasMore)
    }

    @Test
    fun `the row keeps what it shows when it is read again in vain, and says so only with nothing to show`() = runTest(dispatcher) {
        val repo = repository(3).apply { failReads = ViewerRejected("subscriptions_unavailable", 503) }
        val row = SubscriptionRowViewModel(repo) { 0 }
        runCurrent()
        assertTrue(row.state.value.failed)
        assertFalse(row.state.value.none)
        repo.failReads = null
        row.refresh()
        runCurrent()
        repo.failReads = CoreError.Network(IOException())
        row.refresh()
        assertEquals(3, row.state.value.channels.size)
        runCurrent()
        assertFalse(row.state.value.failed)
        assertEquals(3, row.state.value.channels.size)
    }

    @Test
    fun `the row is read again after more than a minute away, and after a change elsewhere`() = runTest(dispatcher) {
        var now = 0L
        val repo = repository(3)
        val row = SubscriptionRowViewModel(repo) { now }
        runCurrent()
        now = 59_000
        row.returned()
        runCurrent()
        assertEquals(1, repo.reads.size)
        now = 61_000
        row.returned()
        runCurrent()
        assertEquals(2, repo.reads.size)
        SubscriptionChanges.tell(SubscriptionChange.Visited("c1"))
        runCurrent()
        assertFalse(row.state.value.channels[1].hasNew)
        // Gone before the server answers
        val before = repo.subscribedChannels
        repo.subscribedChannels = before.drop(1)
        SubscriptionChanges.tell(SubscriptionChange.Unsubscribed("c0"))
        runCurrent()
        assertEquals(listOf("c1", "c2"), row.state.value.channels.map { it.id })
        assertEquals(2, row.state.value.total)
        repo.subscribedChannels = before
        SubscriptionChanges.tell(SubscriptionChange.Subscribed("c0"))
        runCurrent()
        assertEquals(3, row.state.value.total)
    }

    @Test
    fun `typing asks once, for the last text`() = runTest(dispatcher) {
        val repo = repository(5)
        val vm = page(repo)
        vm.search("Ch")
        advanceTimeBy(100)
        vm.search("Channel 3")
        advanceTimeBy(301)
        runCurrent()
        assertEquals(listOf("channels::all:activity:1", "channels:Channel 3:all:activity:1"), repo.reads)
        assertEquals(listOf("c3"), vm.ids)
        vm.clearSearch()
        runCurrent()
        assertEquals("", vm.state.value.text)
        assertEquals(5, vm.ids?.size)
    }

    @Test
    fun `an unsubscribe takes the channel and its counts away, and Undo brings both back`() = runTest(dispatcher) {
        val vm = page(repository(5))
        assertEquals(SubscriptionCounts(5, 2, 1), vm.state.value.counts)
        vm.unsubscribe(vm.state.value.channels!![1])
        runCurrent()
        assertEquals(listOf("c0", "c2", "c3", "c4"), vm.ids)
        assertEquals(SubscriptionCounts(4, 1, 1), vm.state.value.counts)
        vm.undo()
        runCurrent()
        assertEquals(listOf("c0", "c1", "c2", "c3", "c4"), vm.ids)
        // Subscribed from now on: nothing is new yet
        assertEquals(SubscriptionCounts(5, 1, 1), vm.state.value.counts)
        assertNull(vm.state.value.undo)
    }

    @Test
    fun `a failed unsubscribe leaves the channel, and a failed Undo says so`() = runTest(dispatcher) {
        val repo = repository(3)
        val vm = page(repo)
        repo.failNext = CoreError.Network(IOException())
        vm.unsubscribe(vm.state.value.channels!![0])
        runCurrent()
        assertEquals(3, vm.ids?.size)
        assertNotNull(vm.state.value.error)
        vm.unsubscribe(vm.state.value.channels!![0])
        runCurrent()
        assertNull(vm.state.value.error)
        repo.failNext = CoreError.Network(IOException())
        vm.undo()
        runCurrent()
        assertTrue(vm.state.value.undo!!.failed)
        assertEquals(2, vm.ids?.size)
    }

    @Test
    fun `a channel left while the next page is on its way does not come back with it`() = runTest(dispatcher) {
        val repo = repository(40)
        val gate = CompletableDeferred<Unit>()
        val slow = object : ViewerRepository by repo {
            override suspend fun subscribedChannels(query: SubscriptionQuery, language: String, page: Int) =
                repo.subscribedChannels(query, language, page).also { if (page > 1) gate.await() }
        }
        val vm = page(slow)
        vm.loadMore()
        runCurrent()
        vm.unsubscribe(repo.subscribedChannels[30])
        runCurrent()
        gate.complete(Unit)
        runCurrent()
        assertFalse("c30" in vm.ids!!)
        assertEquals(39, vm.ids!!.size)
    }

    @Test
    fun `the last channel of a filter left behind asks what else there is`() = runTest(dispatcher) {
        val vm = page(repository(5))
        vm.filter(SubscriptionFilter.LIVE)
        runCurrent()
        assertEquals(listOf("c0"), vm.ids)
        vm.unsubscribe(vm.state.value.channels!![0])
        runCurrent()
        assertEquals(emptyList<String>(), vm.ids)
        assertFalse(vm.state.value.none)
        vm.filter(SubscriptionFilter.ALL)
        runCurrent()
        assertEquals(4, vm.ids?.size)
    }
}
