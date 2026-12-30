package net.alummahnow.viewer

import android.content.Context
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import java.time.Instant
import kotlinx.coroutines.flow.MutableSharedFlow
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.viewer.ViewerRejected
import net.alummahnow.design.format.LocalNowMs
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.feature.viewer.R as ViewerR
import net.alummahnow.fixtures.BrandChannel
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalRoborazziApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerIdentityFramesTest(private val look: ViewerEngagementFramesTest.Look) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val links = MutableSharedFlow<String>(extraBufferCapacity = 4)
    private val suffix get() = "${look.file}_phone"
    private val channel =
        StudioChannel("ch-noor", if (look.ar) "نور للتلاوة" else "Noor Recitations", avatarUrl = "https://fixture.invalid/channel.png")
    private val second =
        StudioChannel("ch-bayan", if (look.ar) "البيان" else "Al-Bayan Media", avatarUrl = "https://fixture.invalid/channel2.png")

    @Before
    fun qualifiers() {
        val device = "w411dp-h891dp-port-xxhdpi"
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-$device")
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    private fun shell(channels: List<StudioChannel> = listOf(channel, second)): SignInContainer {
        val session = FakeAccountSession()
        session.sign(if (look.ar) FakeAccountSession.SALMA.copy(displayName = "سلمى حداد") else FakeAccountSession.SALMA)
        val container = SignInContainer(context, session, arabic = look.ar, channels = channels)
        container.viewer!!.apply {
            profileState = profileState.copy(avatarUrl = "https://fixture.invalid/profile.png")
            commentsList.clear()
        }
        container.viewerTerms.accept(FakeAccountSession.SALMA.userId)
        compose.setContent {
            AunTheme(mode = look.mode) {
                // A fixed clock: the posted comment is dated 14 December, so "4 days ago" must not age with the calendar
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
        compose.waitForIdle()
        return container
    }

    private fun waitForTag(tag: String) =
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    private fun capture(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("src/test/screenshots/${name}_$suffix.png")
    }

    @Test
    fun switchAndComment() {
        shell()
        capture("identity_profile")
        compose.onNodeWithTag("account-button").performClick()
        waitForTag("account-sheet")
        val row = compose.onNode(hasText(channel.name) and isSelectable())
        row.performScrollTo()
        compose.onNodeWithTag("identity-personal").assertIsSelected()
        compose.onNode(hasText(second.name) and isSelectable()).assertExists()
        capture("identity_switcher")
        row.performClick()
        row.assertIsSelected()
        capture("identity_selected")
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        links.tryEmit(Routes.watch(BrandChannel.kahf.id))
        waitForTag("comments-entry")
        compose.onNodeWithTag("comments-entry").performScrollTo().performClick()
        waitForTag("comment-field")
        val body = if (look.ar) "جزاكم الله خيرًا على هذه التلاوة." else "Thank you for sharing this recitation."
        compose.onNodeWithTag("comment-identity").assertExists()
        compose.onNodeWithTag("comment-field").performTextInput(body)
        capture("identity_comment_box")
        compose.onNodeWithTag("comment-send").performClick()
        compose.onNodeWithTag("comment-c1").assertExists()
        capture("identity_comment")
        compose.onNodeWithTag("comment-menu-c1").performClick()
        compose.onNodeWithTag("comment-edit").assertExists()
        compose.onNodeWithTag("comment-delete").assertExists()
        capture("identity_comment_menu")
    }

    /** Places to go, below who the person acts as: opening one changes neither the identity nor the app. */
    @Test
    fun yourChannelsOpenInTheApp() {
        shell(ChannelLiveFixture.channels(look.ar))
        compose.onNodeWithTag("account-button").performClick()
        waitForTag("your-channels")
        compose.onNodeWithTag("your-channel-ch-bayan").performScrollTo()
        capture("identity_your_channels")
        compose.onNodeWithTag("identity-personal").assertIsSelected()
        compose.onNodeWithTag("your-channel-ch-noor").performScrollTo().performClick()
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag("account-sheet")).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun createPostIsAvailableInStudio() {
        val container = shell()
        compose.onNodeWithTag("account-button").performClick()
        compose.onNode(hasText(channel.name) and isSelectable()).performScrollTo().performClick()
        val create = if (look.ar) "إنشاء منشور" else "Create post"
        compose.onNode(hasText(create)).assertDoesNotExist()
        compose.onNodeWithTag("account-studio").performScrollTo().performClick()
        waitForTag("studio-posts")
        compose.onNode(hasText(create)).assertExists()

        // Posted too often: the form keeps the text, says to wait, and asks nothing more until then
        val repo = container.viewer!!
        val text = if (look.ar) "درس الليلة بعد العشاء" else "Tonight's lesson is after Isha"
        compose.onNode(hasText(create)).performClick()
        waitForTag("post-field")
        compose.onNodeWithTag("post-field").performTextInput(text)
        repo.failNext = ViewerRejected(ViewerRejected.RATE_LIMITED, 429, 60_000)
        val send = compose.onNode(hasText(context.getString(ViewerR.string.viewer_save_edit)) and hasClickAction())
        send.performClick()
        waitForTag("post-error")
        compose.onNodeWithTag("post-error").assertTextEquals(
            if (look.ar) {
                "تكرّر هذا الإجراء كثيرًا. يُرجى الانتظار دقيقة ثم المحاولة مرة أخرى."
            } else {
                "You are doing that too often. Please wait a minute and try again."
            }
        )
        compose.onNodeWithTag("post-field").assertTextContains(text)
        send.performClick()
        compose.waitForIdle()
        assertEquals(1, repo.calls.count { it == "post_create:$text" })
        compose.onNodeWithTag("post-error").assertExists()
    }

    companion object {
        private const val TIMEOUT_MS = 10_000L

        /** The day the goldens were recorded, as in the other frame tests. */
        private val NOW = Instant.parse("2026-12-18T12:00:00Z").toEpochMilli()

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun params() = ViewerEngagementFramesTest.Look.entries.toList()
    }
}
