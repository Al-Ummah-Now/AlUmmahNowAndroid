package net.alummahnow.viewer

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.DiscoveryEntity
import net.alummahnow.core.bridge.catalog.DiscoveryHit
import net.alummahnow.core.bridge.catalog.DiscoveryPage
import net.alummahnow.core.bridge.catalog.DiscoveryQuery
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.feature.viewer.search.ViewerSearchScreen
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
class ViewerSearchFramesTest(private val look: ViewerEngagementFramesTest.Look, private val tablet: Boolean) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun results() {
        val device = if (tablet) "w1024dp-h640dp-land-xhdpi" else "w360dp-h800dp-port-xhdpi"
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-$device")
        compose.setContent {
            AunTheme(mode = look.mode) {
                ViewerSearchScreen(SearchFixture, onBack = {}, onOpen = { _, _ -> })
            }
        }
        val input = compose.onNodeWithText(if (look.ar) "بحث" else "Search")
        input.performTextInput(if (look.ar) "القرآن" else "Quran")
        input.performImeAction()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText(if (look.ar) "تلاوة القرآن" else "Quran recitation")).fetchSemanticsNodes().isNotEmpty()
        }
        val size = if (tablet) "tablet" else "phone"
        compose.onRoot().captureRoboImage("src/test/screenshots/viewer_search_${look.file}_$size.png")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_tablet={1}")
        fun params(): List<Array<Any>> =
            ViewerEngagementFramesTest.Look.entries.flatMap { look -> listOf(false, true).map { arrayOf<Any>(look, it) } }
    }
}

private object SearchFixture : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
    override suspend fun discoverySuggestions(query: String) = emptyList<net.alummahnow.core.bridge.catalog.DiscoverySuggestion>()

    override suspend fun discoverySearch(query: DiscoveryQuery, cursor: String?): DiscoveryPage = DiscoveryPage(
        listOf(
            DiscoveryHit(
                type = "video",
                id = "recitation",
                video = DiscoveryEntity(
                    id = "recitation",
                    title = "Quran recitation",
                    titleLocalized = mapOf("ar" to "تلاوة القرآن"),
                    views = 1200
                )
            ),
            DiscoveryHit(
                type = "channel",
                id = "channel",
                channel = DiscoveryEntity("channel", name = "Quran channel", nameLocalized = mapOf("ar" to "قناة القرآن"))
            ),
            DiscoveryHit(
                type = "playlist",
                id = "playlist",
                playlist = DiscoveryEntity("playlist", name = "Quran recitations", nameLocalized = mapOf("ar" to "تلاوات القرآن"))
            ),
            DiscoveryHit(
                type = "video",
                id = "short",
                video = DiscoveryEntity("short", title = "A reflection", titleLocalized = mapOf("ar" to "تأمل"), isShort = true)
            )
        )
    )
}
