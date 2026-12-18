package net.alummahnow.tv

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.DiscoveryCategory
import net.alummahnow.core.bridge.catalog.DiscoveryEntity
import net.alummahnow.core.bridge.catalog.DiscoveryExplore
import net.alummahnow.core.bridge.catalog.ExploreTrending
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.viewer.R as ViewerR
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class TvExploreFramesTest {
    @get:Rule val compose = createComposeRule()

    @Test fun englishLight() = shoot(StoreLocale.EN, ThemeMode.LIGHT)

    @Test fun englishDark() = shoot(StoreLocale.EN, ThemeMode.DARK)

    @Test fun arabicLight() = shoot(StoreLocale.AR, ThemeMode.LIGHT)

    @Test fun arabicDark() = shoot(StoreLocale.AR, ThemeMode.DARK)

    private fun shoot(locale: StoreLocale, mode: ThemeMode) {
        RuntimeEnvironment.setQualifiers("${locale.qualifier}-${StoreDevice.TV.qualifiers}")
        val app = RuntimeEnvironment.getApplication()
        compose.setContent { TvApp(mode = mode, catalog = ExploreFixture) }
        compose.onNodeWithText(app.getString(ViewerR.string.explore_title)).performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText(app.getString(ViewerR.string.explore_new_week))).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/tv_explore_${locale.name.lowercase()}_${mode.name.lowercase()}.png")
    }
}

private object ExploreFixture : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
    override suspend fun exploreTrending(language: String?) = ExploreTrending(
        listOf(
            DiscoveryEntity("recitation", title = "Quran recitation", titleLocalized = mapOf("ar" to "تلاوة القرآن"), views = 1200),
            DiscoveryEntity("history", title = "Islamic history", titleLocalized = mapOf("ar" to "التاريخ الإسلامي"), views = 15000)
        ),
        "new_this_week"
    )

    override suspend fun discoveryExplore(language: String?) = DiscoveryExplore(
        categories = listOf(
            DiscoveryCategory("recitation", mapOf("en" to "Quran recitation", "ar" to "تلاوة القرآن"), count = 2100)
        )
    )
}
