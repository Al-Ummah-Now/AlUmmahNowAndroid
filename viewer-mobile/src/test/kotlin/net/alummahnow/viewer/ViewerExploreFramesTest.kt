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
class ViewerExploreFramesTest(private val look: ViewerEngagementFramesTest.Look, private val device: DiscoveryFrameDevice) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun sections() {
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-${device.qualifiers}")
        compose.setContent {
            AunTheme(mode = look.mode) {
                DiscoveryFrameShell(ExploreFixture, Routes.EXPLORE, look.ar)
            }
        }
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText(if (look.ar) "تلاوة سورة الكهف" else "Surat Al-Kahf recitation")).fetchSemanticsNodes().isNotEmpty()
        }
        val size = device.name.lowercase()
        compose.onRoot().captureRoboImage("src/test/screenshots/viewer_explore_${look.file}_$size.png")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_{1}")
        fun params(): List<Array<Any>> =
            ViewerEngagementFramesTest.Look.entries.flatMap { look -> DiscoveryFrameDevice.entries.map { arrayOf<Any>(look, it) } }
    }
}

private object ExploreFixture : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
    override suspend fun exploreTrending(language: String?) = ExploreTrending(
        videos = DiscoveryFixture.videos,
        label = "new_this_week"
    )

    override suspend fun discoveryExplore(language: String?) = DiscoveryExplore(
        categories = DiscoveryFixture.categories,
        newChannels = DiscoveryFixture.channels
    )
}
