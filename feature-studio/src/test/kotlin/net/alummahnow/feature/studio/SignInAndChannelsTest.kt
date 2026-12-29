package net.alummahnow.feature.studio

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.SignInMode
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.account.R as AccountR
import net.alummahnow.feature.account.signin.SignInUiState
import net.alummahnow.feature.account.signin.SignInViewModel
import net.alummahnow.feature.studio.channels.AccountSheet
import net.alummahnow.feature.studio.channels.ChannelPickerScreen
import net.alummahnow.feature.studio.channels.ChannelsUiState
import net.alummahnow.feature.studio.channels.ChannelsViewModel
import net.alummahnow.feature.studio.dashboard.DashboardScreen
import net.alummahnow.feature.studio.dashboard.DashboardUiState
import net.alummahnow.feature.studio.signin.SignInScreen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class SignInAndChannelsTest {
    @get:Rule val compose = createComposeRule()

    @Before fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun reset() = Dispatchers.resetMain()

    // --- ViewModels ---

    @Test
    fun `sign-in opens the browser, completes, and reports a cancelled redirect`() = runTest {
        val session = FakeSession(signedIn = false)
        val vm = SignInViewModel(session)
        assertEquals("https://auth.example/authorize?mode=DEFAULT", vm.start(SignInMode.DEFAULT))
        assertEquals(SignInUiState.InBrowser, vm.state.value)
        var done = false
        vm.complete("alummahnow-studio://auth/callback?code=x&state=y") { done = true }
        assertTrue(done)
        assertEquals("u1", session.active.value?.userId)

        session.completeError = IllegalStateException("denied")
        vm.complete("alummahnow-studio://auth/callback?error=access_denied&state=y")
        assertEquals(SignInUiState.Error(AccountR.string.studio_signin_cancelled), vm.state.value)
        session.completeError = CoreError.Network(java.io.IOException())
        vm.complete("alummahnow-studio://auth/callback?code=x&state=y")
        assertEquals(SignInUiState.Error(net.alummahnow.design.R.string.aun_error_network), vm.state.value)
    }

    @Test
    fun `closing the browser returns to idle`() {
        val vm = SignInViewModel(FakeSession(signedIn = false))
        vm.start(SignInMode.ADD_ACCOUNT)
        vm.browserClosed()
        assertEquals(SignInUiState.Idle, vm.state.value)
    }

    @Test
    fun `one channel is selected automatically, several ask, the choice is remembered`() = runTest {
        val session = FakeSession()
        val repo = FakeRepository()
        val vm = ChannelsViewModel(session, repo)
        val s = vm.state.value as ChannelsUiState.Content
        assertNull(s.selectedId)
        vm.select("c2")
        assertEquals("c2", (vm.state.value as ChannelsUiState.Content).selected?.id)
        assertEquals("c2", session.active.value?.activeChannelId)

        repo.channels = repo.channels.take(1)
        val single = ChannelsViewModel(FakeSession(), repo)
        assertEquals("c1", (single.state.value as ChannelsUiState.Content).selectedId)

        repo.channelsError = CoreError.Network(java.io.IOException())
        val failed = ChannelsViewModel(FakeSession(), repo)
        assertTrue(failed.state.value is ChannelsUiState.Error)
    }

    @Test
    fun `stale account channels response is cancelled and never overwrites active account`() = runTest {
        val accountA = sampleAccount.copy(userId = "uA")
        val accountB = sampleAccount.copy(userId = "uB")
        val session = FakeSession().apply {
            accounts.value = listOf(accountA, accountB)
            active.value = accountA
        }
        val gateA = kotlinx.coroutines.CompletableDeferred<List<net.alummahnow.core.bridge.studio.StudioChannel>>()
        val gateB = kotlinx.coroutines.CompletableDeferred<List<net.alummahnow.core.bridge.studio.StudioChannel>>()
        val repo = object : net.alummahnow.core.bridge.studio.StudioRepository by FakeRepository() {
            override suspend fun channels(): List<net.alummahnow.core.bridge.studio.StudioChannel> =
                if (session.active.value?.userId == "uA") gateA.await() else gateB.await()
        }
        val vm = ChannelsViewModel(session, repo)
        assertTrue(vm.state.value is ChannelsUiState.Loading)

        // Switch to account B before account A's channels load finishes.
        session.switchTo("uB")
        // Complete account A's stale request first; it must be ignored and never set activeChannelId on B.
        gateA.complete(listOf(sampleChannels[0].copy(id = "ch-a")))
        assertNull(session.active.value?.activeChannelId)
        assertTrue(vm.state.value is ChannelsUiState.Loading)

        // Now complete account B's request.
        gateB.complete(listOf(sampleChannels[1].copy(id = "ch-b")))
        val content = vm.state.value as ChannelsUiState.Content
        assertEquals(listOf("ch-b"), content.channels.map { it.id })
        assertEquals("ch-b", content.selectedId)
        assertEquals("ch-b", session.active.value?.activeChannelId)
    }

    // --- UI behaviour ---

    @Test
    fun `sign-out asks first and Cancel keeps the account`() {
        RuntimeEnvironment.setQualifiers("en-ldltr")
        val signedOut = mutableListOf<String>()
        compose.setContent {
            AunTheme {
                AccountSheet(
                    listOf(sampleAccount),
                    "u1",
                    sampleChannels[0],
                    {},
                    {},
                    { signedOut += it },
                    {},
                    {},
                    webHost = "videos.alummahnow.net"
                )
            }
        }
        compose.onNodeWithTag("sign-out-u1").performClick()
        compose.onNodeWithTag("confirm-dialog").assertExists()
        compose.onNodeWithTag("confirm-cancel").performClick()
        assertTrue(signedOut.isEmpty())
        compose.onNodeWithTag("sign-out-u1").performClick()
        compose.onNodeWithTag("confirm-ok").performClick()
        assertEquals(listOf("u1"), signedOut)
    }

    @Test
    fun `picker shows Arabic channel names in Arabic`() {
        RuntimeEnvironment.setQualifiers("ar-ldrtl")
        var picked: String? = null
        compose.setContent { AunTheme { ChannelPickerScreen(ChannelsUiState.Content(sampleChannels, null), { picked = it }, {}, {}) } }
        compose.onNodeWithText("أناشيد").performClick()
        assertEquals("c2", picked)
    }

    // --- Screenshots ---

    private val signIn = @androidx.compose.runtime.Composable { SignInScreen(SignInUiState.Idle, {}, null, null, passkeySupported = true) }
    private val signInNoPasskeys = @androidx.compose.runtime.Composable { SignInScreen(SignInUiState.Idle, {}, null, null) }
    private val signInError = @androidx.compose.runtime.Composable {
        SignInScreen(SignInUiState.Error(AccountR.string.studio_signin_failed), {}, null, null)
    }
    private val picker = @androidx.compose.runtime.Composable {
        ChannelPickerScreen(ChannelsUiState.Content(sampleChannels, "c1"), {}, {}, {})
    }
    private val dashboard = @androidx.compose.runtime.Composable {
        DashboardScreen(
            DashboardUiState.Content(
                net.alummahnow.core.bridge.studio.CreatorAccess(true, false, null),
                net.alummahnow.fixtures.BrandChannel.counts
            ),
            {}
        )
    }

    @Test fun signInEnLight() = shoot("signin", Lang.EN, ThemeMode.LIGHT, content = signIn)

    @Test fun signInEnDark() = shoot("signin", Lang.EN, ThemeMode.DARK, content = signIn)

    @Test fun signInArDark() = shoot("signin", Lang.AR, ThemeMode.DARK, content = signIn)

    @Test fun signInArLight() = shoot("signin", Lang.AR, ThemeMode.LIGHT, content = signIn)

    @Test fun signInNoPasskeysEnLight() = shoot("signin_no_passkeys", Lang.EN, ThemeMode.LIGHT, content = signInNoPasskeys)

    @Test fun signInTabletEnDark() = shoot("signin", Lang.EN, ThemeMode.DARK, Device.TABLET, signIn)

    @Test fun signInTabletArDark() = shoot("signin", Lang.AR, ThemeMode.DARK, Device.TABLET, signIn)

    @Test fun signInTabletArLight() = shoot("signin", Lang.AR, ThemeMode.LIGHT, Device.TABLET, signIn)

    @Test
    fun `sign-in screen offers a passkey and the browser as another way`() {
        var passkey = 0
        var browser = 0
        compose.setContent {
            AunTheme { SignInScreen(SignInUiState.Idle, { browser++ }, null, null, passkeySupported = true, onPasskey = { passkey++ }) }
        }
        compose.onNodeWithTag("signin-passkey").performClick()
        compose.onNodeWithTag("signin-button").performClick()
        assertEquals(1, passkey)
        assertEquals(1, browser)
    }

    @Test
    fun `account sheet offers Add a passkey`() {
        var added = 0
        compose.setContent {
            AunTheme {
                AccountSheet(
                    listOf(sampleAccount),
                    sampleAccount.userId,
                    null,
                    {},
                    {},
                    {},
                    {},
                    {},
                    onAddPasskey = { added++ },
                    webHost = "videos.alummahnow.net"
                )
            }
        }
        compose.onNodeWithTag("add-passkey").performClick()
        assertEquals(1, added)
    }

    @Test fun signInErrorArDark() = shoot("signin_error", Lang.AR, ThemeMode.DARK, content = signInError)

    @Test fun pickerEnLight() = shoot("channels", Lang.EN, ThemeMode.LIGHT, content = picker)

    @Test fun pickerEnDark() = shoot("channels", Lang.EN, ThemeMode.DARK, content = picker)

    @Test fun pickerArDark() = shoot("channels", Lang.AR, ThemeMode.DARK, content = picker)

    @Test fun pickerArLight() = shoot("channels", Lang.AR, ThemeMode.LIGHT, content = picker)

    @Test fun pickerTabletArDark() = shoot("channels", Lang.AR, ThemeMode.DARK, Device.TABLET, picker)

    @Test fun dashboardEnDark() = shoot("dashboard", Lang.EN, ThemeMode.DARK, content = dashboard)

    @Test fun dashboardArLight() = shoot("dashboard", Lang.AR, ThemeMode.LIGHT, content = dashboard)

    @Test fun dashboardTabletEnLight() = shoot("dashboard", Lang.EN, ThemeMode.LIGHT, Device.TABLET, dashboard)
}
