package net.alummahnow.viewer

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.feature.viewer.discovery.PublicChannelScreen
import net.alummahnow.viewer.ChannelLiveFixture.Scene
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What is live on a channel's page: on air, coming, none, and in the channel's own Home sections. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerChannelLiveFramesTest(private val look: ViewerEngagementFramesTest.Look) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val opened = mutableListOf<Pair<String, String>>()

    private fun show(scene: Scene): ChannelLiveFixture {
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-${DiscoveryFrameDevice.PHONE.qualifiers}")
        val fixture = ChannelLiveFixture(look.ar, scene)
        compose.setContent {
            AunTheme(mode = look.mode) {
                WithFixtureImages {
                    PublicChannelScreen(
                        fixture.catalog,
                        "channel",
                        byHandle = false,
                        onOpen = { type, id -> opened += type to id },
                        live = fixture.live
                    )
                }
            }
        }
        return fixture
    }

    private fun waitFor(text: String) =
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun capture(name: String) {
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/viewer_channel_${name}_${look.file}_phone.png")
    }

    private val liveTab get() = if (look.ar) "البث المباشر" else "Live"

    @Test fun liveNow() {
        val title = show(Scene.LIVE).onAir.title
        waitFor(title)
        waitFor(liveTab)
        waitFor(if (look.ar) "مباشر الآن" else "Live now")
        capture("live")
        compose.onNodeWithTag("channel-live-now").performClick()
        assertEquals(listOf("live" to "on-air"), opened)
    }

    @Test fun liveTab() {
        waitFor(show(Scene.LIVE_TAB).onAir.title)
        compose.onAllNodes(hasTestTag("channel-live-now")).assertCountEquals(0)
        capture("live_tab")
    }

    @Test fun upcoming() {
        show(Scene.UPCOMING)
        waitFor(if (look.ar) "خطبة الجمعة" else "Friday sermon")
        capture("upcoming")
    }

    @Test fun noLive() {
        show(Scene.NO_LIVE)
        waitFor(if (look.ar) "تلاوة سورة الكهف" else "Surat Al-Kahf recitation")
        compose.onAllNodes(hasTestTag("channel-live-now")).assertCountEquals(0)
        compose.onAllNodes(hasText(liveTab)).assertCountEquals(0)
        capture("no_live")
    }

    /** The creator's own section shows the stream: it is not at the top of the page as well. */
    @Test fun homeWithLiveSection() {
        val title = show(Scene.HOME).onAir.title
        waitFor(title)
        compose.waitForIdle()
        compose.onAllNodes(hasTestTag("channel-live-now")).assertCountEquals(0)
        compose.onAllNodes(hasText(title)).assertCountEquals(1)
        capture("home_live")
        compose.onNode(hasText(title)).performClick()
        assertEquals(listOf("live" to "on-air"), opened)
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun params() = ViewerEngagementFramesTest.Look.entries.toList()
    }
}
