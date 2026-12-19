package net.alummahnow.tv

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.DiscoveryExplore
import net.alummahnow.core.bridge.catalog.ExploreTrending
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.fanous.FanousThemeId
import net.alummahnow.feature.viewer.R as ViewerR
import net.alummahnow.viewer.DiscoveryFixture
import net.alummahnow.viewer.WithFixtureImages
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The TV app in each site theme an admin can pick, light and dark: the same themes the websites show. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class TvSiteThemeFramesTest(private val site: FanousThemeId, private val mode: ThemeMode) {
    @get:Rule val compose = createComposeRule()

    @Test
    fun explore() {
        RuntimeEnvironment.setQualifiers("${StoreLocale.EN.qualifier}-${StoreDevice.TV.qualifiers}")
        val app = RuntimeEnvironment.getApplication()
        compose.setContent { WithFixtureImages { TvApp(mode = mode, site = site, catalog = SiteThemeFixture) } }
        compose.onNodeWithText(app.getString(ViewerR.string.explore_title)).performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText(app.getString(ViewerR.string.explore_new_week))).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/tv_site_${site.wire}_${mode.name.lowercase()}.png")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_{1}")
        fun params(): List<Array<Any>> = FanousThemeId.entries.flatMap { site -> ThemeMode.entries.map { arrayOf<Any>(site, it) } }
    }
}

private object SiteThemeFixture : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
    override suspend fun exploreTrending(language: String?) = ExploreTrending(DiscoveryFixture.videos, "new_this_week")

    override suspend fun discoveryExplore(language: String?) = DiscoveryExplore(
        categories = DiscoveryFixture.categories,
        newChannels = DiscoveryFixture.channels
    )
}
