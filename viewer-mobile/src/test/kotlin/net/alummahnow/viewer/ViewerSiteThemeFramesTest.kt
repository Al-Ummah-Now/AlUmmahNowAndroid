package net.alummahnow.viewer

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.DiscoveryExplore
import net.alummahnow.core.bridge.catalog.ExploreTrending
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.fanous.FanousThemeId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The phone app in each site theme an admin can pick, light and dark: the same themes the websites show. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerSiteThemeFramesTest(private val site: FanousThemeId, private val mode: ThemeMode, private val ar: Boolean) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun explore() {
        RuntimeEnvironment.setQualifiers("${if (ar) "ar-ldrtl" else "en-ldltr"}-${DiscoveryFrameDevice.PHONE.qualifiers}")
        compose.setContent {
            AunTheme(mode = mode, site = site) {
                DiscoveryFrameShell(SiteThemeFixture, Routes.EXPLORE, ar)
            }
        }
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText(if (ar) "تلاوة سورة الكهف" else "Surat Al-Kahf recitation")).fetchSemanticsNodes().isNotEmpty()
        }
        val lang = if (ar) "ar" else "en"
        compose.onRoot().captureRoboImage("src/test/screenshots/viewer_site_${site.wire}_${lang}_${mode.name.lowercase()}.png")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_{1}_ar{2}")
        fun params(): List<Array<Any>> = FanousThemeId.entries.flatMap { site ->
            ThemeMode.entries.flatMap { mode ->
                // Every theme in English; the site default (prod) in Arabic too
                listOfNotNull(arrayOf<Any>(site, mode, false), if (site == FanousThemeId.FALLBACK) arrayOf<Any>(site, mode, true) else null)
            }
        }
    }
}

private object SiteThemeFixture : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
    override suspend fun exploreTrending(language: String?) = ExploreTrending(
        videos = DiscoveryFixture.videos,
        label = "new_this_week"
    )

    override suspend fun discoveryExplore(language: String?) = DiscoveryExplore(
        categories = DiscoveryFixture.categories,
        newChannels = DiscoveryFixture.channels
    )
}
