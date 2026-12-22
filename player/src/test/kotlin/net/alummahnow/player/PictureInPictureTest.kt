package net.alummahnow.player

import android.graphics.Rect
import android.util.Rational
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.media3.common.VideoSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.fixtures.PausedPlayer
import net.alummahnow.player.ui.AunVideoPlayer
import net.alummahnow.player.ui.PlayerPictureInPicture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "ar-ldrtl")
class PictureInPictureTest {
    @get:Rule val compose = createComposeRule()

    private val wide = VideoSize(1280, 720)

    @Test
    fun `the window has the video's own shape inside what Android allows`() {
        assertEquals(Rational(16, 9), PictureInPictureRules.aspectRatio(wide))
        assertEquals(Rational(9, 16), PictureInPictureRules.aspectRatio(VideoSize(1080, 1920)))
        assertEquals(Rational(1, 1), PictureInPictureRules.aspectRatio(VideoSize(720, 720)))
        // Android throws outside 1:2.39 to 2.39:1.
        assertEquals(Rational(239, 100), PictureInPictureRules.aspectRatio(VideoSize(3000, 1000)))
        assertEquals(Rational(100, 239), PictureInPictureRules.aspectRatio(VideoSize(1000, 3000)))
        // Pixels that are not square: 720×576 shown at 16:9.
        assertEquals(16f / 9f, PictureInPictureRules.aspectRatio(VideoSize(720, 576, 64f / 45f))!!.toFloat(), 0.001f)
        assertNull(PictureInPictureRules.aspectRatio(VideoSize.UNKNOWN))
    }

    @Test
    fun `the window grows out of the picture and not out of the bars around it`() {
        val box = Rect(0, 100, 1600, 1000)
        assertEquals(box, PictureInPictureRules.pictureBounds(box, wide))
        assertEquals(Rect(575, 100, 1025, 900), PictureInPictureRules.pictureBounds(Rect(0, 100, 1600, 900), VideoSize(900, 1600)))
        assertEquals(Rect(0, 350, 1600, 1250), PictureInPictureRules.pictureBounds(Rect(0, 0, 1600, 1600), wide))
        assertNull(PictureInPictureRules.pictureBounds(Rect(), wide))
    }

    @Test
    fun `the button is offered only with a picture, reads its name and is large enough`() {
        var pressed = 0
        var bounds: Rect? = null
        val pip = PlayerPictureInPicture({ pressed++ }, { bounds = it })
        var player by mutableStateOf(PausedPlayer("video", 100_000))
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                AunVideoPlayer(player, false, {}, Modifier.size(360.dp, 202.dp), showCast = false, pip = pip)
            }
        }
        compose.onNodeWithTag("player-pip").assertDoesNotExist()
        compose.runOnIdle { player = PausedPlayer("video", 100_000, videoSize = wide) }
        compose.onNodeWithContentDescription("صورة داخل صورة")
            .assertIsDisplayed()
            .assertHasClickAction()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        compose.runOnIdle {
            assertEquals(1, pressed)
            assertEquals(false, bounds?.isEmpty)
        }
    }

    @Test
    fun `no button while casting or when the app offers none`() {
        val pip = PlayerPictureInPicture({}, {})
        var offered by mutableStateOf<PlayerPictureInPicture?>(pip)
        var player by mutableStateOf(PausedPlayer("video", 100_000, videoSize = wide, casting = true))
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                AunVideoPlayer(player, false, {}, Modifier.size(360.dp, 202.dp), showCast = false, pip = offered)
            }
        }
        compose.onNodeWithTag("player-pip").assertDoesNotExist()
        compose.runOnIdle { player = PausedPlayer("video", 100_000, videoSize = wide) }
        compose.onNodeWithTag("player-pip").assertIsDisplayed()
        compose.runOnIdle { offered = null }
        compose.onNodeWithTag("player-pip").assertDoesNotExist()
    }

    @Test
    fun `the small window shows the video and its captions without the player's own controls`() {
        val player = PausedPlayer("video", 100_000, videoSize = wide)
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                AunVideoPlayer(player, false, {}, Modifier.size(240.dp, 135.dp), isInPictureInPicture = true)
            }
        }
        compose.runOnIdle { player.showCaption("A verse\nSource: Quran Foundation") }
        // The credit stays with the verse, as text: nothing in the window can be pressed.
        compose.onNodeWithText("A verse\nSource: Quran Foundation").assertIsDisplayed()
        compose.onNodeWithContentDescription("تشغيل").assertDoesNotExist()
        compose.onNodeWithContentDescription("ملء الشاشة").assertDoesNotExist()
    }
}
