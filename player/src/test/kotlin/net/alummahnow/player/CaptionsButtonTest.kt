package net.alummahnow.player

import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.collect.ImmutableList
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.fixtures.PausedPlayer
import net.alummahnow.player.ui.AunVideoPlayer
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The captions button on the player: there only with captions, it turns them off and on and says which. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-ldltr")
class CaptionsButtonTest {
    @get:Rule val compose = createComposeRule()

    private val button get() = compose.onNodeWithTag("player-captions")

    private fun show(vararg languages: String) {
        val groups = languages.mapIndexed { i, language ->
            val format = Format.Builder().setId("caption:$i").setSampleMimeType(MimeTypes.TEXT_VTT).setLanguage(language).setLabel(language)
            Tracks.Group(TrackGroup(format.build()), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(i == 0))
        }
        val player = PausedPlayer("video", durationMs = 100_000, tracks = Tracks(ImmutableList.copyOf(groups)))
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) { AunVideoPlayer(player, false, {}, Modifier.size(360.dp, 202.dp), showCast = false) }
        }
    }

    private fun reads(name: String, on: String, off: String) {
        show("ar", "en")
        button.assertContentDescriptionEquals(name).assertTouchWidthIsEqualTo(48.dp).assertTouchHeightIsEqualTo(48.dp)
        button.assertIsOn().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, on))
        button.performClick()
        button.assertIsOff().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, off))
        button.performClick()
        button.assertIsOn()
    }

    @Test
    fun `turns the captions off and on`() = reads("Subtitles", "On", "Off")

    @Test
    @Config(qualifiers = "ar-ldrtl")
    fun `turns the captions off and on in Arabic`() = reads("الترجمة", "تشغيل", "إيقاف")

    @Test
    fun `absent when the video has no captions`() {
        show()
        button.assertDoesNotExist()
    }
}
