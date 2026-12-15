package net.alummahnow.viewer

import android.content.Context
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.MutableSharedFlow
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.fixtures.BrandChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The signed-in viewer's watch-page actions and library in the app's shell ([ViewerNavHost]) over fakes. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerEngagementTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val opened = mutableListOf<String>()
    private val links = MutableSharedFlow<String>(extraBufferCapacity = 4)

    private fun show(container: ViewerContainer) {
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                WithFixtureImages {
                    ViewerNavHost(
                        container,
                        inPip = false,
                        links = links,
                        onPipEligible = {},
                        onFullscreen = {},
                        openInBrowser = { true },
                        rememberPlayer = { null },
                        openSignIn = {
                            opened += it
                            true
                        }
                    )
                }
            }
        }
    }

    private fun waitForTag(tag: String) =
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    private fun waitForText(text: String) =
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    private fun open(route: String, tag: String) {
        compose.waitForIdle()
        links.tryEmit(route)
        waitForTag(tag)
    }

    private fun signedIn(): SignInContainer {
        val session = FakeAccountSession()
        session.sign(FakeAccountSession.SALMA)
        return SignInContainer(context, session)
    }

    @Test
    fun aSignedInViewerLikesSubscribesAndSaves() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port")
        val container = signedIn()
        val repo = container.viewer!!
        show(container)
        waitForTag("account-button")
        open(Routes.watch(BrandChannel.kahf.id), "engagement-bar")
        compose.onNodeWithTag("engage-like").performClick()
        compose.onNodeWithTag("engage-subscribe").performClick()
        waitForTag("engage-bell")
        compose.onNodeWithTag("engage-watch-later").performScrollTo().performClick()
        compose.waitUntil(TIMEOUT_MS) { repo.calls.size == 3 }
        assertEquals(listOf("like:true", "subscribe:true", "watch_later:true"), repo.calls)

        compose.onNodeWithTag("engage-save").performScrollTo().performClick()
        waitForTag("save-playlist-p1")
        // p1 already holds the video: the tick takes it out.
        compose.onNodeWithTag("save-playlist-p1").performClick()
        compose.waitUntil(TIMEOUT_MS) { "playlist:p1:false" in repo.calls }
    }

    @Test
    fun aGuestIsOfferedSignInFromTheButtons() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port")
        val container = SignInContainer(context, FakeAccountSession())
        show(container)
        waitForTag("signin-button")
        open(Routes.watch(BrandChannel.kahf.id), "engagement-bar")
        compose.onNodeWithTag("engage-like").performClick()
        waitForTag("confirm-dialog")
        compose.onNodeWithTag("confirm-ok").performClick()
        assertEquals(listOf(FakeAccountSession.AUTHORIZE_URL), opened)
        assertTrue(container.viewer!!.calls.isEmpty())
    }

    @Test
    fun historyRemovesPausesAndClears() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port")
        val container = signedIn()
        val repo = container.viewer!!
        show(container)
        waitForTag("account-button")
        open(Routes.YOU, "library-hub")
        compose.onNodeWithTag("library-history").performClick()
        waitForTag("library-list-history")
        waitForTag("library-video")
        compose.onAllNodes(hasTestTag("library-remove"))[0].performClick()
        compose.onNodeWithTag("history-menu").performClick()
        compose.onNodeWithTag("history-pause").performClick()
        waitForTag("history-paused")
        compose.onNodeWithTag("history-menu").performClick()
        compose.onNodeWithTag("history-clear").performClick()
        compose.onNodeWithTag("confirm-ok").performClick()
        waitForTag("library-empty")
        assertEquals(listOf("history_remove:${BrandChannel.kahf.id}", "history_paused:true", "history_clear"), repo.calls)
    }

    @Test
    fun theLibraryIsOnlyForSignedInViewers() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port")
        show(SignInContainer(context, FakeAccountSession()))
        waitForTag("signin-button")
        links.tryEmit(Routes.YOU)
        compose.waitForIdle()
        assertTrue(compose.onAllNodes(hasTestTag("library-hub")).fetchSemanticsNodes().isEmpty())
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
