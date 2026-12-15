package net.alummahnow.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.math.abs
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.player.ui.BufferedSeekTrack
import net.alummahnow.player.ui.InactiveSeekTrack
import net.alummahnow.player.ui.SeekBar
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The timeline is one unbroken track in both directions: played, buffered and remaining meet with no gap, and the
 * thumb sits on the played edge (time runs left to right in Arabic too).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h200dp-mdpi")
class SeekBarTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `Arabic track is continuous and runs left to right`() = checkTrack(LayoutDirection.Rtl)

    @Test fun `English track is continuous and runs left to right`() = checkTrack(LayoutDirection.Ltr)

    private fun checkTrack(direction: LayoutDirection) {
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    Box(Modifier.fillMaxSize().background(Color.Black)) {
                        SeekBar(
                            positionMs = 20_000,
                            bufferedMs = 50_000,
                            durationMs = 100_000,
                            onSeek = {},
                            contentDescription = "seek",
                            modifier = Modifier.width(300.dp)
                        )
                    }
                }
            }
        }
        val pixels = compose.onNodeWithTag("aun-seek-bar").captureToImage().toPixelMap()
        val y = pixels.height / 2
        val row = (0 until pixels.width).filter { painted(pixels[it, y]) }
        val start = row.first()
        val end = row.last()
        val gaps = (start..end).filterNot { painted(pixels[it, y]) }
        assertTrue("gap in the track at x=$gaps", gaps.isEmpty())
        val span = end - start
        assertTrue(near(pixels[start + span / 10, y], FanousTokens.Lantern))
        assertTrue(near(pixels[start + span * 35 / 100, y], BufferedSeekTrack))
        assertTrue(near(pixels[start + span * 80 / 100, y], InactiveSeekTrack))
        // The thumb's disc rises above the track, centred on the played edge (20 % from the left in both languages).
        val above = y - THUMB_PROBE
        val thumb = (0 until pixels.width).filter { near(pixels[it, above], FanousTokens.Lantern) }
        val thumbCentre = (thumb.first() + thumb.last()) / 2f
        val playedEdge = start + span * 0.2f
        assertTrue("thumb at $thumbCentre, played edge at $playedEdge", abs(thumbCentre - playedEdge) <= THUMB_SLACK)
    }

    /** Track paint, not the black page behind it nor the transparent touch margin around the bar. */
    private fun painted(c: Color) = c.alpha > HALF && !near(c, Color.Black)

    private fun near(a: Color, b: Color) =
        abs(a.red - b.red) < TOLERANCE && abs(a.green - b.green) < TOLERANCE && abs(a.blue - b.blue) < TOLERANCE

    private companion object {
        const val TOLERANCE = 0.08f
        const val THUMB_PROBE = 5
        const val HALF = 0.5f
        const val THUMB_SLACK = 3f
    }
}
