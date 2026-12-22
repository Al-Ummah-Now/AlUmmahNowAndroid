package net.alummahnow.viewer

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.DiscoveryHit
import net.alummahnow.core.bridge.catalog.DiscoveryPage
import net.alummahnow.core.bridge.catalog.DiscoveryQuery
import net.alummahnow.core.bridge.catalog.DiscoverySuggestion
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
class ViewerSearchFramesTest(private val look: ViewerEngagementFramesTest.Look, private val device: DiscoveryFrameDevice) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun results() {
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-${device.qualifiers}")
        compose.setContent {
            AunTheme(mode = look.mode) {
                DiscoveryFrameShell(SearchFixture, Routes.search(), look.ar)
            }
        }
        val input = compose.onNode(hasText(if (look.ar) "بحث" else "Search") and androidx.compose.ui.test.hasSetTextAction())
        input.performTextInput(if (look.ar) "القرآن" else "Quran")
        input.performImeAction()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText(if (look.ar) "تلاوة سورة الكهف" else "Surat Al-Kahf recitation")).fetchSemanticsNodes().isNotEmpty()
        }
        val size = device.name.lowercase()
        compose.onRoot().captureRoboImage("src/test/screenshots/viewer_search_${look.file}_$size.png")
    }

    @Test
    fun channelFilter() {
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-${device.qualifiers}")
        compose.setContent {
            AunTheme(mode = look.mode) {
                DiscoveryFrameShell(SearchFixture, Routes.search(), look.ar)
            }
        }
        compose.onNodeWithText(if (look.ar) "المرشحات" else "Filters").performClick()
        compose.onNodeWithText(if (look.ar) "القناة" else "Channel").performScrollTo().performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText(if (look.ar) "قناة القرآن" else "Quran channel")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(if (look.ar) "قناة القرآن" else "Quran channel").performScrollTo().performClick()
        val size = device.name.lowercase()
        compose.onRoot().captureRoboImage("src/test/screenshots/viewer_search_filters_${look.file}_$size.png")
    }

    /** Nothing found with a filter on: the title, the hint, Clear filters, then Explore's channels and topics. */
    @Test
    fun nothingFound() {
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-${device.qualifiers}")
        compose.setContent {
            AunTheme(mode = look.mode) {
                DiscoveryFrameShell(EmptySearchFixture(), Routes.search(), look.ar)
            }
        }
        val input = compose.onNode(hasText(if (look.ar) "بحث" else "Search") and androidx.compose.ui.test.hasSetTextAction())
        input.performTextInput(if (look.ar) "زخرفة نحاسية" else "zzqqxx")
        input.performImeAction()
        compose.onNodeWithText(if (look.ar) "مرئيات" else "Videos").performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText(if (look.ar) "قنوات جديدة" else "New channels")).fetchSemanticsNodes().isNotEmpty()
        }
        val size = device.name.lowercase()
        compose.onRoot().captureRoboImage("src/test/screenshots/viewer_search_empty_${look.file}_$size.png")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_{1}")
        fun params(): List<Array<Any>> =
            ViewerEngagementFramesTest.Look.entries.flatMap { look -> DiscoveryFrameDevice.entries.map { arrayOf<Any>(look, it) } }
    }
}

private object SearchFixture : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
    override suspend fun discoverySuggestions(query: String) = emptyList<DiscoverySuggestion>()

    override suspend fun discoveryChannelSuggestions(query: String) = listOf(
        DiscoverySuggestion("channel", "Quran channel", id = "channel", titleLocalized = mapOf("ar" to "قناة القرآن"))
    )

    override suspend fun discoverySearch(query: DiscoveryQuery, cursor: String?): DiscoveryPage = DiscoveryPage(
        DiscoveryFixture.videos.flatMapIndexed { index, video ->
            listOfNotNull(
                DiscoveryHit(type = "video", id = video.id, video = video),
                DiscoveryFixture.channels.getOrNull(index)?.let { DiscoveryHit("channel", it.id, channel = it) },
                DiscoveryFixture.playlists.getOrNull(index)?.let { DiscoveryHit("playlist", it.id, playlist = it) }
            )
        }
    )
}
