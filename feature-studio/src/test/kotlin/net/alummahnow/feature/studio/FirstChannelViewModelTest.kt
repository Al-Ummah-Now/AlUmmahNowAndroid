package net.alummahnow.feature.studio

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.AccountStanding
import net.alummahnow.core.bridge.studio.ChannelRefusal
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.StudioError
import net.alummahnow.core.bridge.studio.UpgradeMode
import net.alummahnow.feature.studio.channels.ChannelsUiState
import net.alummahnow.feature.studio.channels.ChannelsViewModel
import net.alummahnow.feature.studio.channels.FirstChannelError
import net.alummahnow.feature.studio.channels.FirstChannelRefresh
import net.alummahnow.feature.studio.channels.FirstChannelStep
import net.alummahnow.feature.studio.channels.FirstChannelUiState
import net.alummahnow.feature.studio.channels.FirstChannelViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FirstChannelViewModelTest {
    private val session = FakeSession()
    private val repo = FakeRepository().apply {
        channels = emptyList()
        canCreateChannel = true
    }
    private lateinit var channels: ChannelsViewModel
    private lateinit var vm: FirstChannelViewModel
    private var termsRefused = 0

    @Before fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun reset() = Dispatchers.resetMain()

    private fun open(): FirstChannelViewModel {
        channels = ChannelsViewModel(session, repo, "u1")
        vm = FirstChannelViewModel(session, repo, "u1", channels::show) { termsRefused++ }
        vm.resumed()
        return vm
    }

    private val page get() = vm.state.value as FirstChannelUiState.Page
    private val form get() = page.step as FirstChannelStep.Form
    private val opened get() = (channels.state.value as ChannelsUiState.Content).selectedId

    private fun create(name: String = "My channel") {
        vm.rename(name)
        vm.create()
    }

    private fun refuse(error: Exception) {
        repo.createAnswer = { throw error }
    }

    private fun refuse(reason: ChannelRefusal) = refuse(StudioError.ChannelRefused(reason))

    @Test
    fun `a new channel opens at once and is remembered`() {
        open()
        create("  My channel ")
        assertEquals(listOf("My channel"), repo.created)
        assertEquals("new", opened)
        assertEquals("new", session.active.value?.activeChannelId)
    }

    @Test
    fun `a blank name is never sent, a long one is cut without half a character`() {
        open()
        create("   ")
        assertTrue(repo.created.isEmpty())
        vm.rename("a".repeat(99) + "😀")
        assertEquals("a".repeat(99), form.name)
    }

    @Test
    fun `one press sends one channel`() {
        val gate = CompletableDeferred<StudioChannel>()
        repo.createAnswer = { gate.await() }
        open()
        create()
        vm.create()
        vm.refresh()
        vm.rename("Other")
        assertTrue(form.creating)
        assertEquals("My channel", form.name)
        assertEquals(1, repo.created.size)
    }

    @Test
    fun `no form when the server says no, and the upgrade page only while it is on`() {
        repo.canCreateChannel = false
        for ((mode, shown) in listOf(
            UpgradeMode.REQUEST to UpgradeMode.REQUEST,
            UpgradeMode.PAY to UpgradeMode.PAY,
            UpgradeMode.CLOSED to null,
            null to null
        )) {
            repo.upgradeMode = mode
            open()
            assertEquals(FirstChannelStep.NotAllowed(shown), page.step)
        }
        repo.tierHasChannels = true
        open()
        assertEquals(FirstChannelStep.NotAllowed(null, another = true), page.step)
    }

    @Test
    fun `a restricted account sees its state, an unknown standing does not block`() {
        repo.standing = { AccountStanding.SUSPENDED }
        assertEquals(FirstChannelStep.Suspended, open().let { page.step })
        repo.standing = { AccountStanding.PENDING_DELETION }
        assertEquals(FirstChannelStep.PendingDeletion, open().let { page.step })
        repo.standing = { throw CoreError.Http(500) }
        assertTrue(open().let { page.step } is FirstChannelStep.Form)
        repo.pendingDeletion = true
        assertEquals(FirstChannelStep.PendingDeletion, open().let { page.step })
    }

    @Test
    fun `each refusal says what helps and keeps the name`() {
        val cases = mapOf(
            ChannelRefusal.NAME_TAKEN to FirstChannelError(R.string.studio_first_name_taken, FirstChannelError.Fix.NAME),
            ChannelRefusal.NAME_INVALID to FirstChannelError(R.string.studio_first_name_invalid, FirstChannelError.Fix.NAME),
            ChannelRefusal.NO_PROFILE to FirstChannelError(R.string.studio_first_no_profile, FirstChannelError.Fix.PROFILE)
        )
        for ((reason, error) in cases) {
            refuse(reason)
            open()
            create()
            assertEquals(error, form.error)
            assertEquals("My channel", form.name)
            assertTrue(form.canCreate)
            vm.rename("Another")
            assertNull(form.error)
        }
    }

    @Test
    fun `a refusal of the account itself replaces the form`() {
        repo.upgradeMode = UpgradeMode.REQUEST
        val cases = mapOf(
            ChannelRefusal.NOT_ALLOWED to FirstChannelStep.NotAllowed(UpgradeMode.REQUEST),
            ChannelRefusal.NO_MORE to FirstChannelStep.NotAllowed(UpgradeMode.REQUEST, another = true),
            ChannelRefusal.SUSPENDED to FirstChannelStep.Suspended,
            ChannelRefusal.PENDING_DELETION to FirstChannelStep.PendingDeletion
        )
        for ((reason, step) in cases) {
            refuse(reason)
            open()
            create()
            assertEquals(step, page.step)
        }
    }

    @Test
    fun `no connection and a server error are told apart`() {
        refuse(CoreError.Network(IOException()))
        open()
        create()
        assertEquals(net.alummahnow.design.R.string.aun_error_network, form.error?.message)
        refuse(CoreError.Http(503))
        vm.create()
        assertEquals(R.string.studio_first_failed, form.error?.message)
    }

    @Test
    fun `a channel whose answer was lost is opened, not called taken`() {
        repo.createAnswer = {
            repo.channels = listOf(StudioChannel("lost", it), StudioChannel("other", "Other"))
            throw StudioError.ChannelRefused(ChannelRefusal.NAME_TAKEN)
        }
        open()
        create()
        assertEquals("lost", opened)
    }

    @Test
    fun `known missing Terms are asked for before anything is sent`() {
        repo.termsAccepted = false
        open()
        create()
        assertTrue(form.askingTerms)
        assertTrue(repo.created.isEmpty())
        vm.leaveTerms()
        assertFalse(form.askingTerms)
        assertEquals("My channel", form.name)
        vm.create()
        vm.termsAccepted()
        assertEquals("new", opened)
    }

    @Test
    fun `Terms refused by the server are read again, and never asked in a loop`() {
        refuse(ChannelRefusal.TERMS_REQUIRED)
        open()
        create()
        assertEquals(1, termsRefused)
        assertTrue(form.askingTerms)
        vm.termsAccepted()
        assertEquals(2, repo.created.size)
        assertFalse(form.askingTerms)
        assertEquals(FirstChannelError.Fix.TERMS, form.error?.fix)
        vm.reviewTerms()
        assertEquals(2, termsRefused)
        assertTrue(form.askingTerms)
    }

    @Test
    fun `access that can't be read offers a retry`() {
        repo.creatorAccessError = CoreError.Network(IOException())
        open()
        assertEquals(FirstChannelUiState.Failed(net.alummahnow.design.R.string.aun_error_network), vm.state.value)
        repo.creatorAccessError = null
        vm.load()
        assertTrue(page.step is FirstChannelStep.Form)
    }

    @Test
    fun `refresh finds access and channels given elsewhere`() {
        repo.canCreateChannel = false
        open()
        vm.refresh()
        assertEquals(FirstChannelRefresh.NothingNew, page.refresh)
        repo.creatorAccessError = CoreError.Http(500)
        vm.refresh()
        assertTrue(page.refresh is FirstChannelRefresh.Failed)
        repo.creatorAccessError = null
        repo.canCreateChannel = true
        vm.refresh()
        assertTrue(page.step is FirstChannelStep.Form)
        repo.channels = sampleChannels.take(1)
        vm.resumed()
        assertEquals("c1", opened)
    }

    @Test
    fun `coming back keeps what was typed`() {
        open()
        vm.rename("Half a na")
        vm.resumed()
        assertEquals("Half a na", form.name)
        repo.creatorAccessError = CoreError.Network(IOException())
        vm.resumed()
        assertEquals("Half a na", form.name)
    }

    @Test
    fun `an answer after an account change opens nothing`() {
        val gate = CompletableDeferred<StudioChannel>()
        repo.createAnswer = { gate.await() }
        open()
        create()
        val other = sampleAccount.copy(userId = "u2")
        session.accounts.value += other
        session.switchTo("u2")
        gate.complete(StudioChannel("new", "My channel"))
        assertEquals(ChannelsUiState.Loading, channels.state.value)
        assertNull(session.active.value?.activeChannelId)
    }

    @Test
    fun `an answer after sign-out opens nothing`() {
        val gate = CompletableDeferred<StudioChannel>()
        repo.createAnswer = { gate.await() }
        open()
        create()
        session.active.value = null
        gate.completeExceptionally(StudioError.ChannelRefused(ChannelRefusal.SUSPENDED))
        assertTrue(form.creating)
        assertEquals(ChannelsUiState.Loading, channels.state.value)
    }
}
