package net.alummahnow.viewer

import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.media3.common.VideoSize
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.fixtures.BrandChannel
import net.alummahnow.fixtures.PausedPlayer
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * What the app draws inside the small window, at the size a phone and a tablet give it: a video or a Short with its caption.
 * Paused on purpose: that is when the player's own controls used to cover it. The button itself is in the watch
 * player's and the live page's frames.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerPictureInPictureFramesTest(private val ar: Boolean, private val tablet: Boolean) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val suffix get() = "${if (ar) "ar" else "en"}_dark_${if (tablet) "tablet" else "phone"}"

    @Before
    fun motion() {
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    private fun window(width: Int, height: Int, shape: String = "land") =
        RuntimeEnvironment.setQualifiers("${if (ar) "ar-ldrtl" else "en-ldltr"}-w${width}dp-h${height}dp-$shape-xxhdpi")

    @Test
    fun video() {
        if (tablet) window(384, 216) else window(240, 135)
        val player = PausedPlayer(WatchChannelCatalog.MAIN_ID, 2_710_000, 300_000, videoSize = VideoSize(1280, 720))
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                DiscoveryFrameShell(WatchChannelCatalog, Routes.watch(WatchChannelCatalog.MAIN_ID), ar, player = player, inPip = true)
            }
        }
        val caption = if (ar) "أهلًا بكم في هذا المرئي" else "Welcome to this video"
        compose.waitForIdle()
        compose.runOnIdle { player.showCaption(caption) }
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasText(caption)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(caption).assertIsDisplayed()
        assertTrue(compose.onAllNodes(hasTestTag("watch-list")).fetchSemanticsNodes().isEmpty())
        compose.onRoot().captureRoboImage("src/test/screenshots/pip_window_video_$suffix.png")
    }

    /** Upright, and the picture alone: no title, no buttons, no bar. */
    @Test
    fun short() {
        if (tablet) window(216, 384, "port") else window(135, 240, "port")
        val clip = BrandChannel.published.first()
        val base = BrandCatalog(ar)
        val catalog = object : CatalogRepository by base {
            override suspend fun publicShorts(after: String?) = VideoFeedPage(emptyList())
            override suspend fun video(id: String) = base.video(id).let {
                it.copy(
                    summary = it.summary.copy(thumbnailUrl = "${FIXTURE_THUMBS}kahf-portrait.jpg"),
                    playUrl = "https://example.test/video.m3u8",
                    isShort = true
                )
            }
        }
        val player = PausedPlayer(clip.id, 20_000, videoSize = VideoSize(1080, 1920))
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) { DiscoveryFrameShell(catalog, Routes.shorts(clip.id), ar, player = player, inPip = true) }
        }
        val caption = if (ar) "أهلًا بكم في هذا المرئي" else "Welcome to this video"
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag("short-video")).fetchSemanticsNodes().isNotEmpty() }
        compose.runOnIdle { player.showCaption(caption) }
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasText(caption)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(caption).assertIsDisplayed()
        for (tag in listOf("short-title", "short-actions")) {
            assertTrue(tag, compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isEmpty())
        }
        assertTrue("no bar", compose.onAllNodes(isSelectable()).fetchSemanticsNodes().isEmpty())
        compose.onRoot().captureRoboImage("src/test/screenshots/pip_window_short_$suffix.png")
    }

    companion object {
        private const val TIMEOUT_MS = 10_000L

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "ar={0}_tablet={1}")
        fun params(): List<Array<Any>> = listOf(false, true).flatMap { ar -> listOf(false, true).map { arrayOf<Any>(ar, it) } }
    }
}
