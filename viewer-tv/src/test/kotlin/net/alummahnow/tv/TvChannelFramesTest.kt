package net.alummahnow.tv

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.viewer.R as ViewerR
import net.alummahnow.feature.viewer.discovery.PublicChannelScreen
import net.alummahnow.viewer.ChannelShortsFixture
import net.alummahnow.viewer.DiscoveryFixture
import net.alummahnow.viewer.WithFixtureImages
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

    @Test fun shortsEnglish() = shootShorts(StoreLocale.EN, ThemeMode.LIGHT)

    @Test fun shortsArabic() = shootShorts(StoreLocale.AR, ThemeMode.DARK)

    /** The channel's Shorts tab on the big screen. */
    private fun shootShorts(locale: StoreLocale, mode: ThemeMode) {
        RuntimeEnvironment.setQualifiers("${locale.qualifier}-${StoreDevice.TV.qualifiers}")
        compose.setContent {
            AunTheme(mode = mode) {
                WithFixtureImages { PublicChannelScreen(ChannelShortsFixture, "channel", byHandle = false, onOpen = { _, _ -> }) }
            }
        }
        val tab = hasText(if (locale == StoreLocale.AR) "المقاطع القصيرة" else "Shorts") and hasClickAction()
        compose.waitUntil(10_000) { compose.onAllNodes(tab).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(tab).performClick()
        val second = checkNotNull(ChannelShortsFixture.shorts[1].title)
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(second)).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(
            "src/test/screenshots/tv_channel_shorts_${locale.name.lowercase()}_${mode.name.lowercase()}.png"
        )
    }

    private fun shoot(locale: StoreLocale, mode: ThemeMode) {
        RuntimeEnvironment.setQualifiers("${locale.qualifier}-${StoreDevice.TV.qualifiers}")
        val app = RuntimeEnvironment.getApplication()
        compose.setContent {
            AunTheme(mode = mode) {
                WithFixtureImages { PublicChannelScreen(ChannelFixture, "channel", byHandle = false, onOpen = { _, _ -> }) }
            }
        }
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText(app.getString(ViewerR.string.collection_uploads))).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/tv_channel_${locale.name.lowercase()}_${mode.name.lowercase()}.png")
    }
}

private object ChannelFixture : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
    override suspend fun publicChannel(id: String, byHandle: Boolean) = DiscoveryFixture.channel(id)
}
