package net.alummahnow.viewer

import android.content.Context
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.MutableSharedFlow
import net.alummahnow.core.bridge.auth.AuthState
import net.alummahnow.core.bridge.viewer.ChatPermissions
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Sending in a live chat, with the website's rules, in the app's shell ([ViewerNavHost]) over fakes. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerChatTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val opened = mutableListOf<String>()
    private val links = MutableSharedFlow<String>(extraBufferCapacity = 4)

    @Before
    fun setUp() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port")
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    private fun container(signedIn: Boolean = true): SignInContainer {
        val session = FakeAccountSession()
        if (signedIn) session.sign(FakeAccountSession.SALMA)
        return SignInContainer(context, session, live = ChatLive())
    }

    private fun show(container: ViewerContainer) {
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                WithFixtureImages {
                    ViewerNavHost(
                        container,
                        inPip = false,
                        links = links,
                        onPipEligible = {},
                        onFullscreen = {},
                        openInBrowser = {
                            opened += it
                            true
                        },
                        rememberPlayer = { null },
                        openSignIn = {
                            opened += it
                            true
                        }
                    )
                }
            }
        }
        waitForTag(if (container.authState.value is AuthState.SignedIn) "account-button" else "signin-button")
        compose.waitForIdle()
        links.tryEmit(Routes.live(ChatLive.STREAM))
        waitForTag("chat-composer")
    }

    private fun waitForTag(tag: String) =
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun theFirstMessageAsksForTheTermsThenSendsAndWaits() {
        val container = container()
        val repo = container.viewer!!
        show(container)
        waitForTag("chat-field")
        compose.onNodeWithTag("chat-field").performScrollTo().performTextInput("Salam")
        compose.onNodeWithTag("chat-send").performClick()
        waitForTag("terms-dialog")
        assertTrue(repo.calls.isEmpty())
        compose.onNodeWithTag("terms-accept").performClick()
        compose.waitUntil(TIMEOUT_MS) { "chat:Salam" in repo.calls }
        // The 2 s the server keeps between one person's messages.
        waitForTag("chat-wait")
    }

    @Test
    fun slowModeIsNamed() {
        val container = container()
        container.viewer!!.chatPermissions =
            ChatPermissions(enabled = true, canPost = true, canModerate = false, slowModeSeconds = 30, subscribersOnly = false)
        show(container)
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodes(hasText("Slow mode: one message every 30 seconds.")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun aViewerWhoCannotPostIsToldWhy() {
        val container = container()
        container.viewer!!.chatPermissions =
            ChatPermissions(enabled = true, canPost = false, canModerate = false, slowModeSeconds = 0, subscribersOnly = true)
        show(container)
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodes(hasText("Only subscribers can chat in this stream.")).fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(compose.onAllNodes(hasTestTag("chat-field")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aGuestIsOfferedSignIn() {
        val container = container(signedIn = false)
        show(container)
        compose.onNodeWithTag("chat-sign-in").performScrollTo().performClick()
        assertEquals(listOf(FakeAccountSession.AUTHORIZE_URL), opened)
    }

    @Test
    fun aModeratorRemovesPinsAndBlocks() {
        val container = container()
        val repo = container.viewer!!
        repo.chatPermissions =
            ChatPermissions(enabled = true, canPost = true, canModerate = true, slowModeSeconds = 0, subscribersOnly = false)
        show(container)
        waitForTag("live-chat-more-m1")
        compose.onNodeWithTag("live-chat-more-m1").performClick()
        compose.onNodeWithTag("live-mod-pin").performClick()
        compose.waitUntil(TIMEOUT_MS) { "moderate:m1:pin" in repo.calls }
        compose.onNodeWithTag("live-chat-more-m2").performClick()
        compose.onNodeWithTag("live-mod-block").performClick()
        compose.waitUntil(TIMEOUT_MS) { "moderate:m2:block_author" in repo.calls }
        // The host's own message cannot be blocked.
        waitForTag("live-chat-more-m3")
        compose.onNodeWithTag("live-chat-more-m3").performClick()
        assertTrue(compose.onAllNodes(hasTestTag("live-mod-block")).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithTag("live-mod-remove").performClick()
        compose.waitUntil(TIMEOUT_MS) { "moderate:m3:remove" in repo.calls }
    }

    @Test
    fun aSignedInViewerReportsAMessageInTheApp() {
        val container = container()
        val repo = container.viewer!!
        show(container)
        waitForTag("live-chat-more-m2")
        compose.onNodeWithTag("live-chat-more-m2").performClick()
        compose.onNodeWithText("Report message").performClick()
        waitForTag("report-dialog")
        compose.onNodeWithTag("report-harassment").performClick()
        compose.onNodeWithTag("report-send").performClick()
        compose.waitUntil(TIMEOUT_MS) { "report:live_chat:m2" in repo.calls }
        assertTrue(opened.isEmpty())
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
