package net.alummahnow.tv

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.core.bridge.model.Rail
import net.alummahnow.core.bridge.model.RailKind
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.home.R as HomeR
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class TvHomeFeedFramesTest {
    @get:Rule val compose = createComposeRule()

    @Test fun englishLight() = shoot(StoreLocale.EN, ThemeMode.LIGHT)

    @Test fun englishDark() = shoot(StoreLocale.EN, ThemeMode.DARK)

    @Test fun arabicLight() = shoot(StoreLocale.AR, ThemeMode.LIGHT)

    @Test fun arabicDark() = shoot(StoreLocale.AR, ThemeMode.DARK)

    private fun shoot(locale: StoreLocale, mode: ThemeMode) {
        RuntimeEnvironment.setQualifiers("${locale.qualifier}-${StoreDevice.TV.qualifiers}")
        val app = RuntimeEnvironment.getApplication()
        compose.setContent { AunTheme(mode = mode) { TvHomeFeed(HomeFeedFixture, onVideo = {}) } }
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText(app.getString(HomeR.string.feed_new_week))).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/tv_home_feed_${locale.name.lowercase()}_${mode.name.lowercase()}.png")
    }
}

private object HomeFeedFixture : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
    private val recitation = VideoSummary(
        "recitation", LocalizedText("Quran recitation", mapOf("ar" to "تلاوة القرآن")),
        null, 250, 1200, "channel", "Quran channel", null, null
    )

    override suspend fun rankedHomeRails(language: String) =
        listOf(Rail(RailKind.TRENDING, listOf(recitation), rankingLabel = "new_this_week"))

    override suspend fun newestVideos(cursor: String?) = VideoFeedPage(listOf(recitation))
}
