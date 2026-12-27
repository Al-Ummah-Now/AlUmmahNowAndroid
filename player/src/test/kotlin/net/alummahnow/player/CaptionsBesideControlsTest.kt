package net.alummahnow.player

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.collect.ImmutableList
import java.util.Locale
import kotlinx.coroutines.runBlocking
import net.alummahnow.core.bridge.model.Chapter
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.fixtures.PausedPlayer
import net.alummahnow.fixtures.captionFile
import net.alummahnow.player.captions.VowelMarkFont
import net.alummahnow.player.ui.AunVideoPlayer
import net.alummahnow.player.ui.AutoplayToggle
import net.alummahnow.player.ui.CaptionStyle
import net.alummahnow.player.ui.CaptionStyleStore
import net.alummahnow.player.ui.PlayerExtras
import net.alummahnow.player.ui.PlayerPictureInPicture
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

    /** Phones held upright (the narrowest first), one on its side, and a tablet. */
    private val frames =
        listOf(320 to 180, 360 to 202, 411 to 231, 800 to 360, 800 to 450).map { (width, height) -> DpSize(width.dp, height.dp) }

    private val controls = hasClickAction() or SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)

    /** What is drawn of a control: less than the area it is pressed in, whose edge a caption may lie over. */
    private fun SemanticsNode.drawn(): Rect {
        val height = (if (SemanticsActions.SetProgress in config) THUMB else ICON) * DENSITY
        return boundsInRoot.let {
            val half = minOf(height, it.height) / 2
            Rect(it.left, it.center.y - half, it.right, it.center.y + half)
        }
    }

    /** With it the captions button is in the top row too: its fullest. */
    private val captionTrack = Format.Builder().setId("caption:0").setSampleMimeType(MimeTypes.TEXT_VTT).setLanguage("ar").build().let {
        Tracks(ImmutableList.of(Tracks.Group(TrackGroup(it), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true))))
    }

    private var frame by mutableStateOf(frames.first())

    private fun show(
        arabic: Boolean,
        resumed: Boolean = false,
        fontScale: Float = 1f,
        chapters: List<Chapter> = emptyList()
    ): PausedPlayer {
        val player = PausedPlayer("video", durationMs = 3_207_000, positionMs = 110_000, tracks = captionTrack)
        compose.setContent {
            val config = Configuration(LocalConfiguration.current).apply { setLocale(Locale.forLanguageTag(if (arabic) "ar" else "en")) }
            CompositionLocalProvider(
                LocalConfiguration provides config,
                LocalDensity provides Density(DENSITY.toFloat(), fontScale),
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
                            chapters = chapters,
                            resumedAtMs = 110_000L.takeIf { resumed },
                            autoplay = AutoplayToggle(on = true, onChange = {})
                        ),
                        pip = PlayerPictureInPicture(onEnter = {}, onPlayerBounds = {})
                    )
                }
            }
        }
        return player
    }

    private fun check(
        arabic: Boolean,
        captions: List<String>,
        resumed: Boolean = false,
        fontScale: Float = 1f,
        vowelMarks: Boolean = false
    ) {
        val player = show(arabic, resumed, fontScale)
        for (size in frames) {
            for (caption in captions) {
                compose.runOnIdle {
                    frame = size
                    if (vowelMarks) player.showCues(captionFile("ar", caption)) else player.showCaption(caption)
                }
                val text = caption.substringBefore("\nSource").substringBefore("\n\u200f")
                val shown = compose.onNodeWithText(text).assertIsDisplayed().fetchSemanticsNode()
                val player = compose.onNodeWithTag("player").fetchSemanticsNode().boundsInRoot
                val box = shown.boundsInRoot
                assertTrue("$size: the caption leaves the player", box.top >= player.top && box.bottom <= player.bottom)
                val nodes = compose.onAllNodes(controls).fetchSemanticsNodes()
                assertTrue("$size: the controls show", nodes.size >= 7)
                nodes.forEach {
                    val name = it.config.getOrNull(SemanticsProperties.ContentDescription)
                    assertFalse("$size: «$text» is on $name", box.overlaps(it.drawn()))
                    assertTrue("$size: $name is squeezed", it.size.width >= 40 * DENSITY && it.boundsInRoot.right <= player.right)
                }
                val layout = mutableListOf<TextLayoutResult>()
                shown.config[SemanticsActions.GetTextLayoutResult].action!!(layout)
                val drawnAs = layout.single()
                assertFalse("$size: «$text» is cut", drawnAs.hasVisualOverflow || drawnAs.isLineEllipsized(drawnAs.lineCount - 1))
                val letters = drawnAs.layoutInput.run { style.fontSize.value * density.fontScale }
                assertTrue("$size: «$text» is $letters dp small", letters >= SMALLEST)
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

    /** The font has marks above and below the letters: its lines are taller. */
    @Test
    fun `Arabic captions with vowel marks`() {
        val context: Context = RuntimeEnvironment.getApplication()
        assertNotNull(runBlocking { VowelMarkFont.load(context) })
        CaptionStyleStore(context).save(CaptionStyle(vowelMarks = true))
        check(arabic = true, arabic, vowelMarks = true)
        val layout = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(arabic[1]).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(layout)
        assertTrue("the caption is in the font", layout.single().layoutInput.text.spanStyles.isNotEmpty())
    }

    /** The longest there is: two lines on a phone, with the source under them, and the system's text large. */
    private fun largeText(isArabic: Boolean) {
        val source = if (isArabic) "\n\u200fالمصدر: مؤسسة القرآن" else "\nSource: Quran Foundation"
        check(isArabic, listOf((if (isArabic) arabic else english)[1] + source), fontScale = 1.3f)
    }

    @Test
    fun `a long English caption with its source and large system text`() = largeText(isArabic = false)

    @Test
    fun `a long Arabic caption with its source and large system text`() = largeText(isArabic = true)

    @Test
    fun `a long caption at the largest system text`() = check(arabic = true, listOf(arabic[1]), fontScale = 2f)

    /** The name of the chapter that starts is over the video's top corner for a few seconds. */
    private fun besideChapter(isArabic: Boolean) {
        compose.mainClock.autoAdvance = false
        val name = if (isArabic) "أصحاب الكهف" else "The people of the cave"
        val player = show(isArabic, fontScale = 1.3f, chapters = listOf(Chapter("c", 0.0, null, LocalizedText(name))))
        val text = (if (isArabic) arabic else english)[1]
        compose.runOnUiThread { player.showCaption(text) }
        for (size in frames.take(2)) {
            compose.runOnUiThread { frame = size }
            compose.mainClock.advanceTimeBy(100)
            val chapter = compose.onNodeWithTag("player-chapter-toast").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val caption = compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot
            assertTrue("$size: the caption at $caption is on the chapter at $chapter", chapter.bottom <= caption.top)
            compose.onAllNodes(controls).fetchSemanticsNodes().forEach {
                val control = it.config.getOrNull(SemanticsProperties.ContentDescription)
                assertFalse("$size: the chapter is on $control", chapter.overlaps(it.boundsInRoot))
            }
        }
    }

    @Test
    fun `an English caption under the name of the chapter`() = besideChapter(isArabic = false)

    @Test
    fun `an Arabic caption under the name of the chapter`() = besideChapter(isArabic = true)

    @Test
    fun `a button works to its very edge, where the caption lies over it`() {
        val player = show(arabic = false)
        compose.runOnIdle { player.showCaption(english[1]) }
        compose.onNodeWithContentDescription("Playback settings").performTouchInput { click(Offset(centerX, height - 1f)) }
        compose.onNodeWithTag("player-settings").assertExists()
    }

    private companion object {
        /** In dp: the letters of a caption, the icon in a button, and the thumb of the timeline. */
        const val SMALLEST = 12f
        const val ICON = 24f
        const val THUMB = 16f

        /** xhdpi */
        const val DENSITY = 2
    }
}
