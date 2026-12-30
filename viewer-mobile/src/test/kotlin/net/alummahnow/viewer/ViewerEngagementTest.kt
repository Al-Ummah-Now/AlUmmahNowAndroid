package net.alummahnow.viewer

import android.content.Context
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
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
        open(Routes.watch(BrandChannel.kahf.id), "watch-actions")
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
        open(Routes.watch(BrandChannel.kahf.id), "watch-actions")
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

    @Test
    fun aFirstCommentAsksForTheTermsThenPosts() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port")
        val container = signedIn()
        val repo = container.viewer!!
        show(container)
        waitForTag("account-button")
        open(Routes.watch(BrandChannel.kahf.id), "comments-entry")
        compose.onNodeWithTag("comments-entry").performScrollTo().performClick()
        waitForTag("comment-c2")
        compose.onNodeWithTag("comment-field").performTextInput("Salam")
        compose.onNodeWithTag("comment-send").performClick()
        waitForTag("terms-dialog")
        assertTrue(repo.calls.isEmpty())
        compose.onNodeWithTag("terms-accept").performClick()
        compose.waitUntil(TIMEOUT_MS) { "comment::Salam" in repo.calls }

        // The second comment goes straight out.
        compose.onNodeWithTag("comment-field").performTextInput("Again")
        compose.onNodeWithTag("comment-send").performClick()
        compose.waitUntil(TIMEOUT_MS) { "comment::Again" in repo.calls }
        assertTrue(compose.onAllNodes(hasTestTag("terms-dialog")).fetchSemanticsNodes().isEmpty())
    }

    /** A tap beside the comments asks before it closes them over a comment that is not posted. */
    @Test
    fun aMissedTapKeepsAComment() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port")
        show(signedIn())
        waitForTag("account-button")
        open(Routes.watch(BrandChannel.kahf.id), "comments-entry")
        compose.onNodeWithTag("comments-entry").performScrollTo().performClick()
        waitForTag("comment-field")
        compose.onNodeWithTag("comment-field").performTextInput("Salam")
        compose.onAllNodes(isRoot()).onLast().performTouchInput { click(Offset(centerX, 10f)) }
        waitForTag("confirm-dialog")
        compose.onNodeWithTag("confirm-cancel").performClick()
        compose.onNodeWithTag("comment-field").assertTextContains("Salam")
    }

    @Test
    fun commentsAreRepliedToLikedReportedAndBlocked() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port")
        val container = signedIn()
        container.viewerTerms.accept(FakeAccountSession.SALMA.userId)
        val repo = container.viewer!!
        show(container)
        waitForTag("account-button")
        open(Routes.watch(BrandChannel.kahf.id), "comments-entry")
        compose.onNodeWithTag("comments-entry").performScrollTo().performClick()
        waitForTag("comment-c2")

        compose.onNodeWithTag("comment-replies-c2").performClick()
        waitForTag("comment-r2")
        compose.onNodeWithTag("comment-like-c2").performClick()
        compose.onNodeWithTag("comment-reply-c2").performClick()
        compose.onNodeWithTag("comment-field").performTextInput("Ameen")
        compose.onNodeWithTag("comment-send").performClick()
        compose.waitUntil(TIMEOUT_MS) { "comment:c2:Ameen" in repo.calls }

        compose.onNodeWithTag("comments-list").performScrollToNode(hasTestTag("comment-menu-c4"))
        compose.onNodeWithTag("comment-menu-c4").performClick()
        compose.onNodeWithTag("comment-report").performClick()
        waitForTag("report-dialog")
        compose.onNodeWithTag("report-spam").performClick()
        compose.onNodeWithTag("report-send").performClick()
        compose.waitUntil(TIMEOUT_MS) { "report:comment:c4" in repo.calls }

        compose.onNodeWithTag("comments-list").performScrollToNode(hasTestTag("comment-menu-c4"))
        compose.onNodeWithTag("comment-menu-c4").performClick()
        compose.onNodeWithTag("comment-block").performClick()
        compose.onNodeWithTag("confirm-ok").performClick()
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag("comment-c4")).fetchSemanticsNodes().isEmpty() }
        assertTrue(container.blockStore.isChatUserBlocked("u-maryam", "Maryam"))
        assertEquals(listOf("comment_like:c2:true", "comment:c2:Ameen", "report:comment:c4"), repo.calls)
    }

    @Test
    fun ownCommentsAreEditedAndDeleted() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port")
        val container = signedIn()
        val repo = container.viewer!!
        show(container)
        waitForTag("account-button")
        open(Routes.watch(BrandChannel.kahf.id), "comments-entry")
        compose.onNodeWithTag("comments-entry").performScrollTo().performClick()
        waitForTag("comment-c3")
        compose.onNodeWithTag("comment-menu-c3").performClick()
        compose.onNodeWithTag("comment-edit").performClick()
        compose.onNodeWithTag("comment-edit-field").performTextReplacement("Where is the text?")
        compose.onNodeWithTag("comment-edit-save").performClick()
        compose.waitUntil(TIMEOUT_MS) { "comment_edit:c3:Where is the text?" in repo.calls }
        compose.onNodeWithTag("comment-menu-c3").performClick()
        compose.onNodeWithTag("comment-delete").performClick()
        compose.onNodeWithTag("confirm-ok").performClick()
        compose.waitUntil(TIMEOUT_MS) { "comment_delete:c3" in repo.calls }
    }

    @Test
    fun aGuestReadsCommentsAndIsOfferedSignIn() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port")
        val container = SignInContainer(context, FakeAccountSession())
        show(container)
        waitForTag("signin-button")
        open(Routes.watch(BrandChannel.kahf.id), "comments-entry")
        compose.onNodeWithTag("comments-entry").performScrollTo().performClick()
        waitForTag("comment-c1")
        assertTrue(compose.onAllNodes(hasTestTag("comment-field")).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithTag("comments-sign-in").performClick()
        assertEquals(listOf(FakeAccountSession.AUTHORIZE_URL), opened)
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
