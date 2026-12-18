package net.alummahnow.viewer

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.core.bridge.safety.ViewerBlockStore
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.feature.viewer.terms.ViewerTermsStore
import net.alummahnow.fixtures.BrandChannel
import net.alummahnow.fixtures.FakeViewerRepository
import net.alummahnow.fixtures.PausedPlayer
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
class ViewerShortsFramesTest(private val look: ViewerEngagementFramesTest.Look, private val device: DiscoveryFrameDevice) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun nextShort() {
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-${device.qualifiers}")
        val base = BrandCatalog(look.ar)
        val clips = BrandChannel.published.take(2)
        val catalog = object : CatalogRepository by base {
            override suspend fun publicShorts(after: String?) = VideoFeedPage(clips.drop(1).map { BrandChannel.summary(it, look.ar) })
            override suspend fun publicChannel(id: String, byHandle: Boolean) =
                net.alummahnow.core.bridge.catalog.PublicChannel(DiscoveryFixture.channels.first(), emptyList(), "home", emptyList())

            override suspend fun video(id: String) = base.video(id).let {
                it.copy(
                    summary = it.summary.copy(
                        thumbnailUrl = "${FIXTURE_THUMBS}kahf-portrait.jpg",
                        title = if (id == clips.first().id) {
                            LocalizedText("Reflection", mapOf("ar" to "تأمل قصير"))
                        } else {
                            LocalizedText("A second reflection", mapOf("ar" to "تأمل آخر"))
                        }
                    ),
                    playUrl = "https://example.test/video.m3u8",
                    isShort = true,
                    sharesCount = 24
                )
            }
        }
        compose.setContent {
            AunTheme(mode = look.mode) {
                WithFixtureImages {
                    ShortsReel(
                        catalog,
                        clips.first().id,
                        PausedPlayer(clips.first().id, 20_000),
                        {},
                        {},
                        blocked = { _, _ -> false },
                        viewer = FakeViewerRepository(look.ar),
                        community = CommunityHooks(ViewerTermsStore(), ViewerBlockStore()) {}
                    )
                }
            }
        }
        val title = if (look.ar) "تأمل قصير" else "Reflection"
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(title)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(if (look.ar) "٢٤" else "24").assertIsDisplayed()
        val size = device.name.lowercase()
        compose.onRoot().captureRoboImage("src/test/screenshots/viewer_shorts_${look.file}_$size.png")
        compose.onRoot().performTouchInput { swipeUp() }
        val next = if (look.ar) "تأمل آخر" else "A second reflection"
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(next)).fetchSemanticsNodes().isNotEmpty() }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_{1}")
        fun params(): List<Array<Any>> =
            ViewerEngagementFramesTest.Look.entries.flatMap { look -> DiscoveryFrameDevice.entries.map { arrayOf<Any>(look, it) } }
    }
}
