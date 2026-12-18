package net.alummahnow.tv

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.DiscoveryEntity
import net.alummahnow.core.bridge.catalog.PublicChannel
import net.alummahnow.core.bridge.catalog.PublicChannelSection
import net.alummahnow.core.bridge.catalog.PublicChannelSectionContent
import net.alummahnow.core.bridge.catalog.PublicChannelTab
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.viewer.R as ViewerR
import net.alummahnow.feature.viewer.discovery.PublicChannelScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class TvChannelFramesTest {
    @get:Rule val compose = createComposeRule()

    @Test fun englishLight() = shoot(StoreLocale.EN, ThemeMode.LIGHT)

    @Test fun englishDark() = shoot(StoreLocale.EN, ThemeMode.DARK)

    @Test fun arabicLight() = shoot(StoreLocale.AR, ThemeMode.LIGHT)

    @Test fun arabicDark() = shoot(StoreLocale.AR, ThemeMode.DARK)

    private fun shoot(locale: StoreLocale, mode: ThemeMode) {
        RuntimeEnvironment.setQualifiers("${locale.qualifier}-${StoreDevice.TV.qualifiers}")
        val app = RuntimeEnvironment.getApplication()
        compose.setContent {
            AunTheme(mode = mode) { PublicChannelScreen(ChannelFixture, "channel", byHandle = false, onOpen = { _, _ -> }) }
        }
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText(app.getString(ViewerR.string.collection_uploads))).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/tv_channel_${locale.name.lowercase()}_${mode.name.lowercase()}.png")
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
