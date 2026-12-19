package net.alummahnow.feature.viewer

import app.cash.turbine.test
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.viewer.ChatModeration
import net.alummahnow.core.bridge.viewer.ChatPermissions
import net.alummahnow.core.bridge.viewer.ReportReason
import net.alummahnow.core.bridge.viewer.ViewerRejected
import net.alummahnow.feature.viewer.chat.ChatViewModel
import net.alummahnow.feature.viewer.terms.ViewerTermsStore
import net.alummahnow.fixtures.FakeViewerRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelTest {
    private val me = "u-salma"
    private var clock = 1_000_000L

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    private fun accepted() = ViewerTermsStore().apply { accept(me) }

    private fun chat(repo: FakeViewerRepository?, userId: String? = me, terms: ViewerTermsStore = accepted()) =
        ChatViewModel(repo, "live-1", userId, terms) { clock }

    @Test
    fun `a guest is asked to sign in`() = runTest {
        val vm = chat(FakeViewerRepository(), userId = null)
        assertFalse(vm.state.value.signedIn)
        vm.notices.test {
            assertFalse(vm.send("Salam"))
            assertEquals(ViewerNotice.SignInNeeded, awaitItem())
        }
    }

    @Test
    fun `the first message waits for the terms`() = runTest {
        val repo = FakeViewerRepository()
        val vm = chat(repo, terms = ViewerTermsStore())
        assertFalse(vm.send(" Salam "))
        assertEquals("Salam", vm.state.value.pendingTerms)
        assertTrue(repo.calls.isEmpty())
        vm.acceptTerms()
        assertNull(vm.state.value.pendingTerms)
        assertEquals(listOf("chat:Salam"), repo.calls)
    }

    @Test
    fun `a sent message is handed on and the gap is kept`() = runTest {
        val repo = FakeViewerRepository()
        val vm = chat(repo)
        vm.sent.test {
            assertTrue(vm.send("Salam"))
            assertEquals("Salam", awaitItem().text)
        }
        assertEquals(clock + 2_000, vm.state.value.waitUntilMs)
        vm.notices.test {
            assertFalse(vm.send("Again"))
            assertEquals(ViewerNotice.Plain(R.string.viewer_chat_wait), awaitItem())
        }
        clock += 2_000
        assertTrue(vm.send("Again"))
        assertEquals(listOf("chat:Salam", "chat:Again"), repo.calls)
    }

    @Test
    fun `slow mode sets the gap and moderators wait one second`() = runTest {
        val repo = FakeViewerRepository().apply {
            chatPermissions =
                ChatPermissions(enabled = true, canPost = true, canModerate = false, slowModeSeconds = 30, subscribersOnly = false)
        }
        val vm = chat(repo)
        vm.send("Salam")
        assertEquals(clock + 30_000, vm.state.value.waitUntilMs)

        val mod = FakeViewerRepository().apply {
            chatPermissions =
                ChatPermissions(enabled = true, canPost = true, canModerate = true, slowModeSeconds = 30, subscribersOnly = false)
        }
        val modVm = chat(mod)
        modVm.send("Salam")
        assertEquals(clock + 1_000, modVm.state.value.waitUntilMs)
    }

    @Test
    fun `the server's refusals are explained and slow mode's wait is kept`() = runTest {
        val repo = FakeViewerRepository()
        val vm = chat(repo)
        vm.notices.test {
            repo.failNext = ViewerRejected(ViewerRejected.CHAT_LINK, 400)
            vm.send("see x.test")
            assertEquals(ViewerNotice.Plain(R.string.viewer_chat_link), awaitItem())
            repo.failNext = ViewerRejected(ViewerRejected.CHAT_SLOW_MODE, 429, retryAfterMs = 12_000)
            vm.send("Salam")
            assertEquals(ViewerNotice.Plain(R.string.viewer_chat_wait), awaitItem())
            repo.failNext = ViewerRejected(ViewerRejected.CHAT_DUPLICATE, 400)
            clock += 12_000
            vm.send("Salam")
            assertEquals(ViewerNotice.Plain(R.string.viewer_chat_duplicate), awaitItem())
        }
        assertEquals(clock, vm.state.value.waitUntilMs)
    }

    @Test
    fun `only a moderator moderates`() = runTest {
        val repo = FakeViewerRepository()
        val vm = chat(repo)
        vm.moderate("m1", ChatModeration.REMOVE)
        assertTrue(repo.calls.isEmpty())

        repo.chatPermissions = repo.chatPermissions.copy(canModerate = true)
        vm.load()
        var done = false
        vm.moderate("m1", ChatModeration.REMOVE) { done = true }
        assertTrue(done)
        vm.notices.test {
            vm.moderate("m2", ChatModeration.BLOCK_AUTHOR)
            assertEquals(ViewerNotice.Plain(R.string.viewer_chat_blocked_author), awaitItem())
        }
        assertEquals(listOf("moderate:m1:remove", "moderate:m2:block_author"), repo.calls)
    }

    @Test
    fun `a viewer removes their own message without moderating`() = runTest {
        val repo = FakeViewerRepository()
        val vm = chat(repo)
        var done = false
        vm.notices.test {
            vm.removeOwn("m3") { done = true }
            assertEquals(ViewerNotice.Plain(R.string.viewer_chat_removed_own), awaitItem())
        }
        assertTrue(done)
        assertEquals(listOf("moderate:m3:remove"), repo.calls)
    }

    @Test
    fun `a guest removes nothing`() = runTest {
        val repo = FakeViewerRepository()
        chat(repo, userId = null).removeOwn("m3")
        assertTrue(repo.calls.isEmpty())
    }

    @Test
    fun `a message is reported`() = runTest {
        val repo = FakeViewerRepository()
        val vm = chat(repo)
        vm.notices.test {
            vm.report("m2", ReportReason.HARASSMENT, "rude")
            assertEquals(ViewerNotice.Plain(R.string.viewer_report_sent), awaitItem())
        }
        assertEquals(listOf("report:live_chat:m2"), repo.calls)
    }
}
