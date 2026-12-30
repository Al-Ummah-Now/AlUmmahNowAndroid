package net.alummahnow.viewer

import android.content.Context
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import java.time.Instant
import kotlinx.coroutines.flow.MutableSharedFlow
import net.alummahnow.core.bridge.viewer.BellLevel
import net.alummahnow.core.bridge.viewer.CommentSettings
import net.alummahnow.core.bridge.viewer.ViewerRejected
import net.alummahnow.design.format.LocalNowMs
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.viewer.library.LibraryList
import net.alummahnow.fixtures.BrandChannel
import net.alummahnow.fixtures.FakeViewerRepository
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Frames of the signed-in viewer's watch-page actions, save sheet and library, in the app's shell ([ViewerNavHost]).
 * Roborazzi goldens (recorded on Linux): dark and light, en and ar, phone and tablet. One activity per frame: a shell
 * that navigated cannot be composed again in the same activity.
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerEngagementFramesTest(private val look: Look, private val tablet: Boolean) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val links = MutableSharedFlow<String>(extraBufferCapacity = 4)
    private val suffix get() = "${look.file}_${if (tablet) "tablet" else "phone"}"

    enum class Look(val ar: Boolean, val mode: ThemeMode, val file: String) {
        EN_DARK(false, ThemeMode.DARK, "en_dark"),
        EN_LIGHT(false, ThemeMode.LIGHT, "en_light"),
        AR_DARK(true, ThemeMode.DARK, "ar_dark"),
        AR_LIGHT(true, ThemeMode.LIGHT, "ar_light")
    }

    @Before
    fun qualifiers() {
        val device = if (tablet) "w1024dp-h640dp-land-xhdpi" else "w411dp-h891dp-port-xxhdpi"
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-$device")
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    private fun show(ownsVideos: Boolean = false, prepare: (FakeViewerRepository) -> Unit = {}) {
        val session = FakeAccountSession()
        session.sign(if (look.ar) FakeAccountSession.SALMA.copy(displayName = "سلمى حداد") else FakeAccountSession.SALMA)
        val container = SignInContainer(context, session, arabic = look.ar)
        if (ownsVideos) container.ownerUserId = FakeAccountSession.SALMA.userId
        prepare(container.viewer!!)
        compose.setContent {
            AunTheme(mode = look.mode) {
                // A fixed clock: the fixture's comments are dated, so "6 days ago" must not age with the calendar
                CompositionLocalProvider(LocalNowMs provides { NOW }) {
                    WithFixtureImages {
                        ViewerNavHost(
                            container,
                            inPip = false,
                            links = links,
                            onFullscreen = {},
                            openInBrowser = { true },
                            rememberPlayer = { null }
                        )
                    }
                }
            }
        }
        waitForTag("account-button")
    }

    private fun waitForTag(tag: String) =
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    private fun open(route: String, tag: String) {
        compose.waitForIdle()
        links.tryEmit(route)
        waitForTag(tag)
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("src/test/screenshots/${name}_$suffix.png")
    }

    @Test
    fun watchActions() {
        show {
            it.subscribed = true
            it.bellLevel = BellLevel.HIGHLIGHTS
            it.likedIds += BrandChannel.kahf.id
        }
        open(Routes.watch(BrandChannel.kahf.id), "engage-subscribed")
        capture("viewer_watch_actions")
    }

    @Test
    fun saveSheet() {
        show()
        open(Routes.watch(BrandChannel.kahf.id), "watch-actions")
        compose.onNodeWithTag("engage-save").performScrollTo().performClick()
        waitForTag("save-playlist-p2")
        capture("viewer_save_sheet")
    }

    @Test
    fun library() {
        show()
        open(Routes.YOU, "library-hub")
        capture("viewer_library")
    }

    @Test
    fun history() {
        show()
        open(Routes.youList(LibraryList.HISTORY), "library-list-history")
        waitForTag("library-video")
        capture("viewer_history")
    }

    @Test
    fun comments() {
        show()
        open(Routes.watch(BrandChannel.kahf.id), "comments-entry")
        compose.onNodeWithTag("comments-entry").performScrollTo().performClick()
        waitForTag("comment-replies-c2")
        compose.onNodeWithTag("comment-replies-c2").performClick()
        waitForTag("comment-r2")
        capture("viewer_comments")
    }

    @Test
    fun terms() {
        show()
        open(Routes.watch(BrandChannel.kahf.id), "comments-entry")
        compose.onNodeWithTag("comments-entry").performScrollTo().performClick()
        waitForTag("comment-field")
        compose.onNodeWithTag("comment-field").performTextInput(if (look.ar) "السلام عليكم" else "Salam")
        compose.onNodeWithTag("comment-send").performClick()
        waitForTag("terms-dialog")
        capture("viewer_terms")
    }

    /** The server says that this was too often: the box keeps the text and says to wait. */
    @Test
    fun commentTooOften() {
        lateinit var repo: FakeViewerRepository
        show { repo = it }
        open(Routes.watch(BrandChannel.kahf.id), "comments-entry")
        compose.onNodeWithTag("comments-entry").performScrollTo().performClick()
        waitForTag("comment-field")
        val body = if (look.ar) "السلام عليكم" else "Salam"
        compose.onNodeWithTag("comment-field").performTextInput(body)
        compose.onNodeWithTag("comment-send").performClick()
        waitForTag("terms-dialog")
        repo.failNext = ViewerRejected(ViewerRejected.RATE_LIMITED, 429, 60_000)
        compose.onNodeWithTag("terms-accept").performClick()
        waitForTag("comment-too-often")
        compose.onNodeWithTag("comment-too-often").assertTextEquals(
            if (look.ar) {
                "تكرّر هذا الإجراء كثيرًا. يُرجى الانتظار دقيقة ثم المحاولة مرة أخرى."
            } else {
                "You are doing that too often. Please wait a minute and try again."
            }
        )
        compose.onNodeWithTag("comment-field").assertTextContains(body)
        capture("viewer_comment_too_often")
    }

    @Test
    fun report() {
        show()
        open(Routes.watch(BrandChannel.kahf.id), "comments-entry")
        compose.onNodeWithTag("comments-entry").performScrollTo().performClick()
        waitForTag("comments-list")
        compose.onNodeWithTag("comments-list").performScrollToNode(hasTestTag("comment-menu-c4"))
        compose.onNodeWithTag("comment-menu-c4").performClick()
        compose.onNodeWithTag("comment-report").performClick()
        waitForTag("report-dialog")
        capture("viewer_report")
    }

    /** Salma's own comment: Edit and Delete, never Report or Block. The channel she manages replies with no menu. */
    @Test
    fun ownCommentMenu() {
        show { it.ownChannels = setOf(BrandChannel.CHANNEL_ID) }
        open(Routes.watch(BrandChannel.kahf.id), "comments-entry")
        compose.onNodeWithTag("comments-entry").performScrollTo().performClick()
        waitForTag("comment-replies-c2")
        compose.onNodeWithTag("comment-replies-c2").performClick()
        // The channel Salma manages wrote r3: no menu at all
        compose.onNodeWithTag("comments-list").performScrollToNode(hasTestTag("comment-r3"))
        compose.onNodeWithTag("comment-menu-r3").assertDoesNotExist()
        // Replies closed again, so Salma's menu opens under her own comment
        compose.onNodeWithTag("comments-list").performScrollToNode(hasTestTag("comment-replies-c2"))
        compose.onNodeWithTag("comment-replies-c2").performClick()
        // The list's end, so her comment sits high enough for the menu to open beneath it
        compose.onNodeWithTag("comments-list").performScrollToNode(hasTestTag("comment-c4"))
        compose.onNodeWithTag("comment-menu-c3").performClick()
        waitForTag("comment-edit")
        capture("viewer_comment_menu_own")
    }

    /** Salma changes her comment on a channel that reads comments first: only she sees the new text. */
    @Test
    fun commentEditHeld() {
        show { it.commentSettings = CommentSettings.HELD }
        open(Routes.watch(BrandChannel.kahf.id), "comments-entry")
        compose.onNodeWithTag("comments-entry").performScrollTo().performClick()
        waitForTag("comments-list")
        compose.onNodeWithTag("comments-list").performScrollToNode(hasTestTag("comment-c4"))
        compose.onNodeWithTag("comment-menu-c3").performClick()
        compose.onNodeWithTag("comment-edit").performClick()
        val new = if (look.ar) "هل من رابط للنص المكتوب والترجمة؟" else "Is there a link to the text and its translation?"
        compose.onNodeWithTag("comment-edit-field").performTextReplacement(new)
        compose.onNodeWithTag("comment-edit-save").performClick()
        waitForTag("comment-edit-held-c3")
        compose.onNodeWithTag("comments-list").performScrollToNode(hasTestTag("comment-c4"))
        capture("viewer_comment_edit_held")
    }

    /** Salma owns the video and approves a comment its writer has just changed: the new text, still held. */
    @Test
    fun commentTextChanged() {
        lateinit var repo: FakeViewerRepository
        show(ownsVideos = true) {
            repo = it
            it.commentsList[1] = it.commentsList[1].copy(isHeld = true, textVersion = "1")
        }
        open(Routes.watch(BrandChannel.kahf.id), "comments-entry")
        compose.onNodeWithTag("comments-entry").performScrollTo().performClick()
        waitForTag("comment-approve-c2")
        val new = if (look.ar) "تلاوة جميلة، بارك الله فيكم ونفع بكم." else "A beautiful recitation. May Allah bless you and your work."
        repo.commentsList[1] = repo.commentsList[1].copy(text = new, textVersion = "2")
        compose.onNodeWithTag("comment-approve-c2").performClick()
        waitForTag("comment-text-changed-c2")
        capture("viewer_comment_text_changed")
    }

    /** Someone else's comment: Report and Block. */
    @Test
    fun otherCommentMenu() {
        show()
        open(Routes.watch(BrandChannel.kahf.id), "comments-entry")
        compose.onNodeWithTag("comments-entry").performScrollTo().performClick()
        waitForTag("comments-list")
        compose.onNodeWithTag("comments-list").performScrollToNode(hasTestTag("comment-menu-c4"))
        compose.onNodeWithTag("comment-menu-c4").performClick()
        waitForTag("comment-report")
        capture("viewer_comment_menu_other")
    }

    companion object {
        private const val TIMEOUT_MS = 10_000L

        /** The day the goldens were recorded, as in the other watch-page frame tests. */
        private val NOW = Instant.parse("2026-12-18T12:00:00Z").toEpochMilli()

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_tablet={1}")
        fun params(): List<Array<Any>> = Look.entries.flatMap { look -> listOf(false, true).map { arrayOf<Any>(look, it) } }
    }
}
