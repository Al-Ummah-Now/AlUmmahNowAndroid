package net.alummahnow.viewer

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.PublicChannelPage
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.design.theme.AunTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerChannelFramesTest(private val look: ViewerEngagementFramesTest.Look, private val device: DiscoveryFrameDevice) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun publicChannel() {
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-${device.qualifiers}")
        compose.setContent {
            AunTheme(mode = look.mode) {
                DiscoveryFrameShell(ChannelFixture, Routes.channel("channel"), look.ar)
            }
        }
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText(if (look.ar) "تلاوة سورة الكهف" else "Surat Al-Kahf recitation")).fetchSemanticsNodes().isNotEmpty()
        }
        val size = device.name.lowercase()
        compose.onRoot().captureRoboImage("src/test/screenshots/viewer_channel_${look.file}_$size.png")
        val playlists = if (look.ar) "قوائم التشغيل" else "Playlists"
        if (device == DiscoveryFrameDevice.PHONE) {
            compose.onNodeWithTag("channel-more-tabs").performClick()
        }
        compose.onNode(hasText(playlists) and hasClickAction()).performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText(DiscoveryFixture.playlists.first().label(if (look.ar) "ar" else "en")))
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/viewer_channel_playlists_${look.file}_$size.png")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_{1}")
        fun params(): List<Array<Any>> =
            ViewerEngagementFramesTest.Look.entries.flatMap { look -> DiscoveryFrameDevice.entries.map { arrayOf<Any>(look, it) } }
    }
}

private object ChannelFixture : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
    override suspend fun publicChannel(id: String, byHandle: Boolean) = DiscoveryFixture.channel(id)

    override suspend fun publicChannelContent(channelId: String, tab: String, cursor: String?) =
        PublicChannelPage(if (tab == "playlists") DiscoveryFixture.playlists else DiscoveryFixture.videos)
}
