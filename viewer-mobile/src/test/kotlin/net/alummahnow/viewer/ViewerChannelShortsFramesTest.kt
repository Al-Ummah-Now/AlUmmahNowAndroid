package net.alummahnow.viewer

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.fixtures.PausedPlayer
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A channel's tall videos: its Shorts tab, the Shorts on its Home tab, and one among wide videos in the Videos tab. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerChannelShortsFramesTest(private val look: ViewerEngagementFramesTest.Look, private val device: DiscoveryFrameDevice) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun shoot(name: String) =
        compose.onRoot().captureRoboImage("src/test/screenshots/viewer_channel_${name}_${look.file}_${device.name.lowercase()}.png")

    private fun waitFor(text: String) =
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    /** Without a finger: a touch leaves a ripple that fades by the real clock, so two runs would draw two pictures. */
    private fun SemanticsNodeInteraction.press() = performSemanticsAction(SemanticsActions.OnClick)

    /** The bar has a Shorts button too. */
    private val inTheBar = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    @Test
    fun tallVideos() {
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-${device.qualifiers}")
        compose.setContent {
            AunTheme(mode = look.mode) { DiscoveryFrameShell(ChannelShortsFixture, Routes.channel("channel"), look.ar) }
        }
        val title = checkNotNull(ChannelShortsFixture.shorts.first().title)
        waitFor(title)
        shoot("home_shorts")
        compose.onNode(hasText(if (look.ar) "مرئيات" else "Videos") and hasClickAction()).press()
        waitFor(title)
        compose.waitForIdle()
        shoot("tall_video")
        if (device == DiscoveryFrameDevice.PHONE) compose.onNodeWithTag("channel-more-tabs").press()
        compose.onNode(hasText(if (look.ar) "المقاطع القصيرة" else "Shorts") and hasClickAction() and !inTheBar).press()
        waitFor(checkNotNull(ChannelShortsFixture.shorts[1].title))
        compose.waitForIdle()
        shoot("shorts")
    }

    /** A Short of the Shorts tab in its player, the next one after a swipe, and the tab again after Back. */
    @Test
    fun openSwipeAndBack() {
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-${device.qualifiers}")
        val shorts = ChannelShortsFixture.shorts
        val player = PausedPlayer("none", durationMs = 42_000, positionMs = 6_000, plays = true)
        val onShorts = object : CatalogRepository by ChannelShortsFixture {
            override suspend fun publicChannel(id: String, byHandle: Boolean) =
                ChannelShortsFixture.publicChannel(id, byHandle).copy(defaultTab = "shorts")
        }
        compose.setContent {
            AunTheme(mode = look.mode) { DiscoveryFrameShell(onShorts, Routes.channel("channel"), look.ar, player = player) }
        }
        val opened = checkNotNull(shorts[1].title)
        waitFor(opened)
        compose.onNode(hasText(opened) and hasClickAction()).press()
        fun inPlayer(title: String) {
            compose.waitUntil(10_000) {
                compose.onAllNodes(hasText(title) and hasTestTag("short-title")).fetchSemanticsNodes().isNotEmpty()
            }
            compose.waitForIdle()
        }
        inPlayer(opened)
        shoot("player")
        compose.onNodeWithTag("shorts-player").performTouchInput { swipeUp() }
        inPlayer(checkNotNull(shorts[2].title))
        shoot("player_next")
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("shorts-player")).fetchSemanticsNodes().isEmpty() }
        waitFor(opened)
        compose.waitForIdle()
        shoot("player_back")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_{1}")
        fun params(): List<Array<Any>> =
            ViewerEngagementFramesTest.Look.entries.flatMap { look -> DiscoveryFrameDevice.entries.map { arrayOf<Any>(look, it) } }
    }
}
