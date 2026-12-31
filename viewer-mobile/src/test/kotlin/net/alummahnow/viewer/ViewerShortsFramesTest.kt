package net.alummahnow.viewer

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.core.bridge.safety.ViewerBlockStore
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.feature.viewer.shorts.ShortsStart
import net.alummahnow.feature.viewer.terms.ViewerTermsStore
import net.alummahnow.fixtures.BrandChannel
import net.alummahnow.fixtures.FakeViewerRepository
import net.alummahnow.fixtures.PausedPlayer
import org.junit.Assume.assumeTrue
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

    private val size get() = device.name.lowercase()

    private fun show(userId: String? = null, isAway: Boolean = false, qualifiers: String = device.qualifiers) {
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-$qualifiers")
        val base = BrandCatalog(look.ar)
        val clips = BrandChannel.published.take(2)
        val catalog = object : CatalogRepository by base {
            override suspend fun publicShorts(after: String?) = VideoFeedPage(clips.drop(1).map { BrandChannel.summary(it, look.ar) })
            override suspend fun publicChannel(id: String, byHandle: Boolean) =
                net.alummahnow.core.bridge.catalog.PublicChannel(DiscoveryFixture.channels.first(), emptyList(), "home", emptyList())

            override suspend fun video(id: String) = base.video(id).let {
                if (isAway) throw CoreError.NotFound(id)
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
                    description = LocalizedText(
                        "A short reflection on patience.\nSource: https://example.org/patience",
                        mapOf("ar" to "تأمل قصير في الصبر.\nالمصدر: https://example.org/patience")
                    ),
                    downloadable = true,
                    isShort = true,
                    sharesCount = 24
                )
            }
        }
        compose.setContent {
            AunTheme(mode = look.mode) {
                WithFixtureImages {
                    BrowsingNavigation(BrowseTab.SHORTS, onTab = {}, onMore = {}) { modifier ->
                        Box(modifier) {
                            ShortsReel(
                                catalog,
                                ShortsStart(clips.first().id),
                                PausedPlayer(clips.first().id, 20_000),
                                {},
                                {},
                                blocked = { _, _ -> false },
                                viewer = FakeViewerRepository(look.ar),
                                userId = userId,
                                hooks = ShortsHooks(download = { true }, onReport = {}, onBlock = {}),
                                community = CommunityHooks(ViewerTermsStore(), ViewerBlockStore()) {}
                            )
                        }
                    }
                }
            }
        }
    }

    private fun waitForFirst() {
        val title = if (look.ar) "تأمل قصير" else "Reflection"
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(title)).fetchSemanticsNodes().isNotEmpty() }
    }

    /** The description, its source, Watch later and Download above the comments. */
    @Test
    fun about() {
        show(userId = "viewer")
        waitForFirst()
        compose.onNodeWithTag("short-comments").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("comments-list")).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        captureScreenRoboImage("src/test/screenshots/viewer_shorts_about_${look.file}_$size.png")
    }

    @Test
    fun onItsSide() {
        assumeTrue(device == DiscoveryFrameDevice.PHONE)
        show(userId = "viewer", qualifiers = "w800dp-h360dp-land-xhdpi")
        waitForFirst()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/viewer_shorts_on_its_side_${look.file}.png")
    }

    @Test
    fun notLoaded() {
        show(isAway = true)
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("shorts-notice")).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/viewer_shorts_not_loaded_${look.file}_$size.png")
    }

    /** More, the last button of the column. */
    @Test
    fun more() {
        show(userId = "viewer")
        waitForFirst()
        compose.onNodeWithTag("short-more").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("short-quality")).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        captureScreenRoboImage("src/test/screenshots/viewer_shorts_more_${look.file}_$size.png")
    }

    @Test
    fun nextShort() {
        show()
        waitForFirst()
        compose.onNodeWithText(if (look.ar) "٢٤" else "24").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/viewer_shorts_${look.file}_$size.png")
        compose.onNodeWithTag("shorts-player").performTouchInput { swipeUp() }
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
