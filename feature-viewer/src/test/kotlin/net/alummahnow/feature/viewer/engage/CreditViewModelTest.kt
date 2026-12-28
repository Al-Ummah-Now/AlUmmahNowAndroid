package net.alummahnow.feature.viewer.engage

import app.cash.turbine.test
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.model.CreditedChannel
import net.alummahnow.core.bridge.model.VideoCredit
import net.alummahnow.core.bridge.viewer.SubscriptionState
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.feature.viewer.ViewerNotice
import net.alummahnow.fixtures.FakeViewerRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CreditViewModelTest {
    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    /** Subscribed to [channels]; [read] is every channel asked about. */
    private class Account(vararg subscribed: String) : ViewerRepository by FakeViewerRepository() {
        val channels = subscribed.toMutableSet()
        val read = mutableListOf<String>()
        var isDown = false
        override suspend fun subscription(channelId: String): SubscriptionState {
            read += channelId
            if (isDown) throw IOException("offline")
            return SubscriptionState(channelId, channelId in channels, 10)
        }
        override suspend fun setSubscribed(channelId: String, subscribed: Boolean): SubscriptionState {
            if (isDown) throw IOException("offline")
            if (subscribed) channels += channelId else channels -= channelId
            return SubscriptionState(channelId, subscribed, if (subscribed) 11 else 9)
        }
    }

    private val a = CreditedChannel("a", "A")
    private val b = CreditedChannel("b", "B")
    private val c = CreditedChannel("c", "C")
    private val credit = VideoCredit(listOf(a, b, c))
    private val nobody = { _: String -> false }
    private fun CreditViewModel.all(isOwn: (String) -> Boolean = nobody, of: VideoCredit = credit) = of.subscribedToAll(state.value, isOwn)

    @Test
    fun `the button is Subscribed only with all, and asks no more than it needs`() = runTest {
        val none = Account()
        assertFalse(CreditViewModel(none, "u", credit).all())
        assertEquals("the owner answers it", listOf("a"), none.read)
        val some = Account("a", "c")
        assertFalse(CreditViewModel(some, "u", credit).all())
        assertEquals(listOf("a", "b"), some.read)
        assertTrue(CreditViewModel(Account("a", "b", "c"), "u", credit).all())
    }

    @Test
    fun `what the page's own answer says is not asked again`() = runTest {
        val known = VideoCredit(listOf(a, b.copy(isSubscribed = true, subscriberCount = 7)))
        val account = Account("a", "b")
        assertTrue(CreditViewModel(account, "u", known).all(of = known))
        assertEquals(listOf("a"), account.read)
    }

    @Test
    fun `the viewer's own channel does not count`() = runTest {
        val account = Account("a", "c")
        val isOwn = { id: String -> id == "b" }
        assertTrue(CreditViewModel(account, "u", credit, isOwn).all(isOwn))
        assertFalse("b" in account.read)
        assertFalse("nothing but own channels", VideoCredit(listOf(b, b)).subscribedToAll(emptyMap(), isOwn))
    }

    @Test
    fun `one channel is subscribed to and the others stay`() = runTest {
        val account = Account("a")
        val vm = CreditViewModel(account, "u", credit)
        vm.readAll()
        vm.toggle(b)
        assertEquals(setOf("a", "b"), account.channels)
        assertEquals(CreditSubscription(true, 11), vm.state.value["b"])
        vm.toggle(a)
        assertEquals(setOf("b"), account.channels)
        assertEquals(CreditSubscription(false, 9), vm.state.value["a"])
    }

    @Test
    fun `a failed save goes back and says so`() = runTest {
        val account = Account("a")
        val vm = CreditViewModel(account, "u", credit)
        vm.readAll()
        account.isDown = true
        vm.notices.test {
            vm.toggle(b)
            assertTrue(awaitItem() != ViewerNotice.SignInNeeded)
        }
        assertEquals(CreditSubscription(false, 10), vm.state.value["b"])
    }

    @Test
    fun `a guest is asked to sign in, and nothing is sent`() = runTest {
        val account = Account()
        val vm = CreditViewModel(account, null, credit)
        vm.notices.test {
            vm.toggle(a)
            assertEquals(ViewerNotice.SignInNeeded, awaitItem())
        }
        assertEquals(emptySet<String>(), account.channels)
        vm.readAll()
        assertEquals("a guest sees the counts", 10L, vm.state.value["c"]?.subscribers)
        assertNull(vm.state.value["c"]?.subscribed)
    }

    @Test
    fun `a video made for kids asks nothing about the viewer`() = runTest {
        val account = Account("a", "b", "c")
        CreditViewModel(account, "u", credit.copy(madeForKids = true)).readAll()
        assertEquals(emptyList<String>(), account.read)
    }

    @Test
    fun `a state that cannot be read is not Subscribed`() = runTest {
        val account = Account("a", "b", "c").apply { isDown = true }
        assertFalse(CreditViewModel(account, "u", credit).all())
    }
}
