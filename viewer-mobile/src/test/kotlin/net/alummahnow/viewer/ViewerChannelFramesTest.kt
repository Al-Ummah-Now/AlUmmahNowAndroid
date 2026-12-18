package net.alummahnow.viewer

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.DiscoveryEntity
import net.alummahnow.core.bridge.catalog.PublicChannel
import net.alummahnow.core.bridge.catalog.PublicChannelSection
import net.alummahnow.core.bridge.catalog.PublicChannelSectionContent
import net.alummahnow.core.bridge.catalog.PublicChannelTab
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.feature.viewer.discovery.PublicChannelScreen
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
class ViewerChannelFramesTest(private val look: ViewerEngagementFramesTest.Look, private val tablet: Boolean) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun publicChannel() {
        val device = if (tablet) "w1024dp-h640dp-land-xhdpi" else "w360dp-h800dp-port-xhdpi"
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-$device")
        compose.setContent {
            AunTheme(mode = look.mode) {
                PublicChannelScreen(ChannelFixture, "channel", byHandle = false, onOpen = { _, _ -> })
            }
        }
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText(if (look.ar) "تلاوة القرآن" else "Quran recitation")).fetchSemanticsNodes().isNotEmpty()
        }
        val size = if (tablet) "tablet" else "phone"
        compose.onRoot().captureRoboImage("src/test/screenshots/viewer_channel_${look.file}_$size.png")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_tablet={1}")
        fun params(): List<Array<Any>> =
            ViewerEngagementFramesTest.Look.entries.flatMap { look -> listOf(false, true).map { arrayOf<Any>(look, it) } }
    }
}

private object ChannelFixture : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
    override suspend fun publicChannel(id: String, byHandle: Boolean) = PublicChannel(
        channel = DiscoveryEntity(id, name = "Quran channel", nameLocalized = mapOf("ar" to "قناة القرآن")),
        tabs = listOf(
            PublicChannelTab("home", "Home", mapOf("ar" to "الرئيسية")),
            PublicChannelTab("videos", "Videos", mapOf("ar" to "مرئيات")),
            PublicChannelTab("shorts", "Shorts", mapOf("ar" to "المقاطع القصيرة")),
            PublicChannelTab("playlists", "Playlists", mapOf("ar" to "قوائم التشغيل")),
            PublicChannelTab("about", "About", mapOf("ar" to "عن القناة"))
        ),
        defaultTab = "home",
        sections = listOf(
            PublicChannelSection(
                "recent",
                "recent_uploads",
                populatedContent = PublicChannelSectionContent(
                    videos = listOf(
                        DiscoveryEntity(
                            "recitation",
                            title = "Quran recitation",
                            titleLocalized = mapOf("ar" to "تلاوة القرآن"),
                            views = 1400
                        )
                    )
                )
            ),
            PublicChannelSection(
                "playlists",
                "multiple_playlists",
                populatedContent = PublicChannelSectionContent(
                    playlists = listOf(
                        DiscoveryEntity("playlist", title = "Recitations", titleLocalized = mapOf("ar" to "تلاوات"))
                    )
                )
            )
        )
    )
}
