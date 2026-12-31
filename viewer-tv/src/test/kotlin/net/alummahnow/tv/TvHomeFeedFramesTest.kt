package net.alummahnow.tv

import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.requestFocus
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.model.Rail
import net.alummahnow.core.bridge.model.RailKind
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.home.R as HomeR
import net.alummahnow.fixtures.BrandChannel
import net.alummahnow.viewer.ChannelShortsFixture
import net.alummahnow.viewer.WithFixtureImages
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class TvHomeFeedFramesTest {
    /** A TV is never in touch mode, where a card cannot have the focus. */
    @get:Rule(order = 0)
    val remote = object : ExternalResource() {
        override fun before() = InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    }

    @get:Rule(order = 1)
    val compose = createComposeRule()

    @Test fun englishLight() = shoot(StoreLocale.EN, ThemeMode.LIGHT)

    @Test fun englishDark() = shoot(StoreLocale.EN, ThemeMode.DARK)

    @Test fun arabicLight() = shoot(StoreLocale.AR, ThemeMode.LIGHT)

    @Test fun arabicDark() = shoot(StoreLocale.AR, ThemeMode.DARK)

    private fun shoot(locale: StoreLocale, mode: ThemeMode) {
        RuntimeEnvironment.setQualifiers("${locale.qualifier}-${StoreDevice.TV.qualifiers}")
        val app = RuntimeEnvironment.getApplication()
        compose.setContent {
            AunTheme(mode = mode) { WithFixtureImages { TvHomeFeed(HomeFeedFixture(locale == StoreLocale.AR), onVideo = {}) } }
        }
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText(app.getString(HomeR.string.feed_new_week))).fetchSemanticsNodes().isNotEmpty()
        }
        val looks = "${locale.name.lowercase()}_${mode.name.lowercase()}"
        compose.onRoot().captureRoboImage("src/test/screenshots/tv_home_feed_$looks.png")
        // The row of Shorts after the first row, with a card in focus
        compose.onNode(hasScrollToNodeAction() and hasAnyDescendant(hasTestTag("home-shorts")))
            .performScrollToNode(hasTestTag("home-shorts"))
        compose.onNodeWithTag("home-shorts-row").onChildren().onFirst().requestFocus()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/tv_home_shorts_$looks.png")
    }
}

private class HomeFeedFixture(arabic: Boolean) : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
    private val videos = (BrandChannel.published + listOf(BrandChannel.draft, BrandChannel.scheduled)).map {
        BrandChannel.summary(it, arabic)
    }

    override suspend fun rankedHomeRails(language: String) =
        listOf(Rail(RailKind.TRENDING, videos, rankingLabel = "new_this_week"))

    override suspend fun newestVideos(cursor: String?) = VideoFeedPage(videos)

    override suspend fun publicShorts(after: String?) = VideoFeedPage(ChannelShortsFixture.summaries)
}
