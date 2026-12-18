package net.alummahnow.viewer

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.DiscoveryCategory
import net.alummahnow.core.bridge.catalog.DiscoveryEntity
import net.alummahnow.core.bridge.catalog.DiscoveryExplore
import net.alummahnow.core.bridge.catalog.ExploreTrending
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.feature.viewer.explore.ExploreScreen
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
class ViewerExploreFramesTest(private val look: ViewerEngagementFramesTest.Look, private val tablet: Boolean) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun sections() {
        val device = if (tablet) "w1024dp-h640dp-land-xhdpi" else "w360dp-h800dp-port-xhdpi"
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-$device")
        compose.setContent {
            AunTheme(mode = look.mode) {
                ExploreScreen(ExploreFixture, null, onCategory = {}, onVideo = {}, onChannel = {}, onLive = {})
            }
        }
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText(if (look.ar) "تلاوة القرآن" else "Quran recitation")).fetchSemanticsNodes().isNotEmpty()
        }
        val size = if (tablet) "tablet" else "phone"
        compose.onRoot().captureRoboImage("src/test/screenshots/viewer_explore_${look.file}_$size.png")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_tablet={1}")
        fun params(): List<Array<Any>> =
            ViewerEngagementFramesTest.Look.entries.flatMap { look -> listOf(false, true).map { arrayOf<Any>(look, it) } }
    }
}

private object ExploreFixture : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
    override suspend fun exploreTrending(language: String?) = ExploreTrending(
        videos = listOf(
            DiscoveryEntity("recitation", title = "Quran recitation", titleLocalized = mapOf("ar" to "تلاوة القرآن"), views = 1200),
            DiscoveryEntity("history", title = "Islamic history", titleLocalized = mapOf("ar" to "التاريخ الإسلامي"), views = 15000)
        ),
        label = "new_this_week"
    )

    override suspend fun discoveryExplore(language: String?) = DiscoveryExplore(
        categories = listOf(
            DiscoveryCategory("recitation", mapOf("en" to "Quran recitation", "ar" to "تلاوة القرآن"), count = 2100),
            DiscoveryCategory("history", mapOf("en" to "Islamic history", "ar" to "التاريخ الإسلامي"), count = 12)
        ),
        newChannels = listOf(
            DiscoveryEntity("channel", name = "Quran channel", nameLocalized = mapOf("ar" to "قناة القرآن"))
        )
    )
}
