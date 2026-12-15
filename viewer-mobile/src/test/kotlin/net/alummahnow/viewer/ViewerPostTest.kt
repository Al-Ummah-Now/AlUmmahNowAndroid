package net.alummahnow.viewer

import android.content.Context
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.MutableSharedFlow
import net.alummahnow.core.bridge.auth.AuthState
import net.alummahnow.core.bridge.links.AppLink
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

/** A community post from a link, in the app's shell ([ViewerNavHost]) over fakes. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerPostTest {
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
        return SignInContainer(context, session)
    }

    private fun open(container: ViewerContainer, postId: String) {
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
        links.tryEmit(Routes.post(postId))
        waitForTag("post-screen")
    }

    private fun waitForTag(tag: String) =
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun aPostLinkOpensInTheApp() {
        assertEquals(Routes.post("abc"), linkRoute(AppLink.Post("abc")))
    }

    @Test
    fun aViewerLikesVotesAndComments() {
        val container = container()
        container.viewerTerms.accept(FakeAccountSession.SALMA.userId)
        val repo = container.viewer!!
        open(container, "post-poll")
        waitForTag("post-poll")
        compose.onNodeWithTag("post-like").performClick()
        compose.onNodeWithTag("poll-option-3").performClick()
        compose.waitUntil(TIMEOUT_MS) { "vote:post-poll:3" in repo.calls }
        compose.onNodeWithTag("post-body").performScrollToNode(hasTestTag("comments-entry"))
        compose.onNodeWithTag("comments-entry").performClick()
        waitForTag("comment-field")
        compose.onNodeWithTag("comment-field").performTextInput("Recitation please")
        compose.onNodeWithTag("comment-send").performClick()
        compose.waitUntil(TIMEOUT_MS) { "comment::Recitation please" in repo.calls }
        assertEquals(listOf("post_like:post-poll:true", "vote:post-poll:3", "comment::Recitation please"), repo.calls)
    }

    @Test
    fun aPostIsReportedAndItsVideoOpens() {
        val container = container()
        val repo = container.viewer!!
        open(container, "post-image")
        compose.onNodeWithTag("post-menu").performClick()
        compose.onNodeWithTag("post-report").performClick()
        waitForTag("report-dialog")
        compose.onNodeWithTag("report-spam").performClick()
        compose.onNodeWithTag("report-send").performClick()
        compose.waitUntil(TIMEOUT_MS) { "report:post:post-image" in repo.calls }
        compose.onNodeWithTag("post-body").performScrollToNode(hasTestTag("post-video"))
        compose.onNodeWithTag("post-video").performClick()
        waitForTag("engagement-bar")
        assertTrue(opened.isEmpty())
    }

    @Test
    fun aGuestReadsAndIsOfferedSignIn() {
        val container = container(signedIn = false)
        open(container, "post-poll")
        waitForTag("post-poll")
        compose.onNodeWithTag("poll-option-1").performClick()
        waitForTag("confirm-dialog")
        compose.onNodeWithTag("confirm-ok").performClick()
        assertEquals(listOf(FakeAccountSession.AUTHORIZE_URL), opened)
        assertTrue(container.viewer!!.calls.isEmpty())
    }

    @Test
    fun aMissingPostSaysSo() {
        open(container(), "gone")
        waitForTag("post-missing")
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
