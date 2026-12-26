package net.alummahnow.player

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.Locale
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.fixtures.PausedPlayer
import net.alummahnow.player.ui.AunVideoPlayer
import net.alummahnow.player.ui.AutoplayToggle
import net.alummahnow.player.ui.CaptionStyle
import net.alummahnow.player.ui.CaptionStyleStore
import net.alummahnow.player.ui.PlayerExtras
import net.alummahnow.player.ui.PlayerPictureInPicture
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** While the controls show, a caption is whole, readable and clear of every one of them. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w900dp-h900dp-xhdpi")
class CaptionsBesideControlsTest {
    @get:Rule val compose = createComposeRule()

    /** A phone held upright (narrow and wide), one on its side, and a tablet. */
    private val frames = listOf(DpSize(360.dp, 202.dp), DpSize(411.dp, 231.dp), DpSize(800.dp, 360.dp), DpSize(800.dp, 450.dp))

    private val controls = hasClickAction() or SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)

    private fun check(arabic: Boolean, captions: List<String>, resumed: Boolean = false) {
        val player = PausedPlayer("video", durationMs = 3_207_000, positionMs = 110_000)
        var frame by mutableStateOf(frames.first())
        compose.setContent {
            val config = Configuration(LocalConfiguration.current).apply { setLocale(Locale.forLanguageTag(if (arabic) "ar" else "en")) }
            CompositionLocalProvider(
                LocalConfiguration provides config,
                LocalLayoutDirection provides if (arabic) LayoutDirection.Rtl else LayoutDirection.Ltr
            ) {
                AunTheme(mode = ThemeMode.DARK) {
                    AunVideoPlayer(
                        player,
                        false,
                        {},
                        Modifier.size(frame).testTag("player"),
                        showCast = false,
                        extras = PlayerExtras(
                            onNext = {},
                            resumedAtMs = 110_000L.takeIf { resumed },
                            autoplay = AutoplayToggle(on = true, onChange = {})
                        ),
                        pip = PlayerPictureInPicture(onEnter = {}, onPlayerBounds = {})
                    )
                }
            }
        }
        for (size in frames) {
            for (caption in captions) {
                compose.runOnIdle {
                    frame = size
                    player.showCaption(caption)
                }
                val text = caption.substringBefore("\nSource").substringBefore("\n\u200f")
                val shown = compose.onNodeWithText(text).assertIsDisplayed().fetchSemanticsNode()
                val player = compose.onNodeWithTag("player").fetchSemanticsNode().boundsInRoot
                val box = shown.boundsInRoot
                assertTrue("$size: the caption leaves the player", box.top >= player.top && box.bottom <= player.bottom)
                val nodes = compose.onAllNodes(controls).fetchSemanticsNodes()
                assertTrue("$size: the controls show", nodes.size >= 6)
                nodes.forEach {
                    val name = it.config.getOrNull(SemanticsProperties.ContentDescription)
                    assertFalse("$size: «$text» is on $name", box.overlaps(it.boundsInRoot))
                    assertTrue("$size: $name is squeezed", it.size.width >= 40 * DENSITY && it.boundsInRoot.right <= player.right)
                }
                val layout = mutableListOf<TextLayoutResult>()
                shown.config[SemanticsActions.GetTextLayoutResult].action!!(layout)
                assertFalse("$size: «$text» is cut", layout.single().hasVisualOverflow)
            }
        }
    }

    private val english = listOf(
        "Welcome to this video",
        "A longer caption, of the length that takes two lines on a phone held upright in one hand"
    )
    private val arabic = listOf(
        "أهلًا بكم في هذا المرئي",
        "نص أطول من ذلك، بالطول الذي يأخذ سطرين على هاتف تمسكه بيد واحدة في وضعه القائم المعتاد"
    )

    @Test
    fun `English captions`() = check(arabic = false, english)

    @Test
    fun `Arabic captions`() = check(arabic = true, arabic)

    @Test
    fun `captions of a video that went on where it stopped`() = check(arabic = false, english, resumed = true)

    @Test
    fun `captions with their source`() =
        check(arabic = false, listOf("${english[0]}\nSource: Quran Foundation", "${arabic[0]}\n\u200fالمصدر: مؤسسة القرآن"))

    @Test
    fun `captions at the largest size a person can pick`() {
        CaptionStyleStore(RuntimeEnvironment.getApplication() as Context).save(CaptionStyle(scale = 2f))
        check(arabic = true, arabic)
    }

    private companion object {
        /** xhdpi */
        const val DENSITY = 2
    }
}
