package net.alummahnow.viewer

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.media3.common.VideoSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.watch.WatchScreen
import net.alummahnow.feature.watch.WatchUiState
import net.alummahnow.fixtures.PausedPlayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "en-ldltr-w411dp-h600dp-port")
class WatchPictureInPictureTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `back from the small window the page is where it was`() {
        var inPip by mutableStateOf(false)
        val videos = listOf("v-1", "v-2", "v-3", "v-4", "v-5", "v-6").map { sampleSafetyVideo(it, "ch", "Example Channel", "Video $it") }
        val video = sampleSafetyDetail(playUrl = "https://x.test/v.m3u8").copy(summary = videos.first())
        val player = PausedPlayer(video.id, 100_000, 40_000, videoSize = VideoSize(1280, 720))
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                WatchScreen(
                    WatchUiState.Content(video, videos.drop(1)),
                    player,
                    isFullscreen = false,
                    isInPictureInPicture = inPip,
                    onToggleFullscreen = {},
                    onVideoClick = {},
                    onRetry = {}
                )
            }
        }
        compose.onNodeWithTag("watch-list").performTouchInput { swipeUp() }
        val before = scrolled()
        assertTrue(before > 0f)
        compose.runOnIdle { inPip = true }
        compose.onNodeWithTag("watch-list").assertDoesNotExist()
        compose.runOnIdle { inPip = false }
        assertEquals(before, scrolled())
        assertEquals(null, player.lastSeekMs)
        assertEquals(40_000L, player.currentPosition)
    }

    private fun scrolled(): Float {
        compose.waitForIdle()
        val range = compose.onNodeWithTag("watch-list").fetchSemanticsNode().config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
        return checkNotNull(range).value()
    }
}
