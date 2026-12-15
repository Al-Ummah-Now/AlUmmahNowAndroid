package net.alummahnow.viewer

import android.content.Context
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.coroutines.flow.MutableSharedFlow
import net.alummahnow.core.bridge.viewer.ChatPermissions
import net.alummahnow.design.theme.AunTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Frames of the signed-in viewer's live chat: the composer with slow mode, and a moderator's menu. Roborazzi goldens
 * (recorded on Linux): dark and light, en and ar, phone and tablet, one activity per frame.
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerChatFramesTest(private val look: ViewerEngagementFramesTest.Look, private val tablet: Boolean) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val links = MutableSharedFlow<String>(extraBufferCapacity = 4)
    private val suffix get() = "${look.file}_${if (tablet) "tablet" else "phone"}"

    @Before
    fun qualifiers() {
        val device = if (tablet) "w1024dp-h640dp-land-xhdpi" else "w411dp-h891dp-port-xxhdpi"
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-$device")
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    private fun show(permissions: ChatPermissions) {
        val session = FakeAccountSession()
        session.sign(if (look.ar) FakeAccountSession.SALMA.copy(displayName = "سلمى حداد") else FakeAccountSession.SALMA)
        val container = SignInContainer(context, session, arabic = look.ar, live = ChatLive(look.ar))
        container.viewer!!.chatPermissions = permissions
        compose.setContent {
            AunTheme(mode = look.mode) {
                WithFixtureImages {
                    ViewerNavHost(
                        container,
                        inPip = false,
                        links = links,
                        onPipEligible = {},
                        onFullscreen = {},
                        openInBrowser = { true },
                        rememberPlayer = { null }
                    )
                }
            }
        }
        waitForTag("account-button")
        compose.waitForIdle()
        links.tryEmit(Routes.live(ChatLive.STREAM))
        waitForTag("live-chat-message-m3")
    }

    private fun waitForTag(tag: String) =
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    private fun capture(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("src/test/screenshots/${name}_$suffix.png")
    }

    @Test
    fun composer() {
        show(ChatPermissions(enabled = true, canPost = true, canModerate = false, slowModeSeconds = 10, subscribersOnly = false))
        waitForTag("chat-field")
        capture("viewer_chat")
    }

    @Test
    fun moderator() {
        show(ChatPermissions(enabled = true, canPost = true, canModerate = true, slowModeSeconds = 10, subscribersOnly = false))
        waitForTag("chat-field")
        compose.onNodeWithTag("live-chat-more-m2").performClick()
        waitForTag("live-mod-block")
        capture("viewer_chat_moderator")
    }

    companion object {
        private const val TIMEOUT_MS = 10_000L

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_tablet={1}")
        fun params(): List<Array<Any>> =
            ViewerEngagementFramesTest.Look.entries.flatMap { look -> listOf(false, true).map { arrayOf<Any>(look, it) } }
    }
}
