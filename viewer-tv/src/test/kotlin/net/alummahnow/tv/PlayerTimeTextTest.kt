package net.alummahnow.tv

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Looper
import android.widget.TextView
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.DefaultTrackNameProvider
import androidx.media3.ui.PlayerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.Locale
import net.alummahnow.design.format.AunFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class PlayerTimeTextTest {
    private val ar = Locale.forLanguageTag("ar")

    @Test fun rendersMedia3TimeInArabicDigits() {
        assertEquals("٠:٠٠", PlayerTimeText.render("00:00", ar))
        assertEquals("٤٥:١٠", PlayerTimeText.render("45:10", ar))
        assertEquals("١:٠٢:٠٥", PlayerTimeText.render("1:02:05", ar))
        assertEquals("١٢٣:٠٠:٠٠", PlayerTimeText.render("123:00:00", ar))
        assertEquals("-٠:٣٠", PlayerTimeText.render("-00:30", ar))
    }

    @Test fun englishKeepsLatinDigitsInTheAppClockShape() {
        assertEquals("0:00", PlayerTimeText.render("00:00", Locale.ENGLISH))
        assertEquals("5:00", PlayerTimeText.render("05:00", Locale.ENGLISH))
        assertEquals("1:02:05", PlayerTimeText.render("1:02:05", Locale.ENGLISH))
        // A device formatter that already wrote ٠–٩ still ends up in the UI language's digits.
        assertEquals("45:10", PlayerTimeText.render("٤٥:١٠", Locale.ENGLISH))
    }

    @Test fun unexpectedTextOnlyHasItsDigitsChanged() {
        assertEquals("--:٠٠", PlayerTimeText.render("--:00", ar))
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    @Test
    fun tvPlayerControlsShowArabicDigitsAndNoDotSeparator() {
        RuntimeEnvironment.setQualifiers("ar-ldrtl-w960dp-h540dp-land-television-xhdpi")
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val view = tvPlayerView(activity, FixedPlayer(positionMs = 300_000, durationMs = 2_710_000), ar)
        // The controls fill in the time once they are attached to a window.
        activity.setContentView(view)
        view.showController()
        shadowOf(Looper.getMainLooper()).idle()
        val position = view.findViewById<TextView>(androidx.media3.ui.R.id.exo_position)
        val duration = view.findViewById<TextView>(androidx.media3.ui.R.id.exo_duration)
        assertEquals("position", "٥:٠٠", shown(position))
        assertEquals("duration", "٤٥:١٠", shown(duration))
        val row = position.parent as android.view.ViewGroup
        val texts = (0 until row.childCount).map { row.getChildAt(it) }.filterIsInstance<TextView>().map(::shown)
        assertEquals(listOf("٥:٠٠", "/", "٤٥:١٠"), texts)
        assertEquals("٥", shown(view.findViewById(androidx.media3.ui.R.id.exo_rew_with_amount)))
        assertEquals("١٥", shown(view.findViewById(androidx.media3.ui.R.id.exo_ffwd_with_amount)))
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    @Test
    fun arabicTimeIsAsTallAndAsBoldAsTheEnglish() {
        val english = attached("en-ldltr", Locale.ENGLISH)
        val arabic = attached("ar-ldrtl", ar)
        listOf(androidx.media3.ui.R.id.exo_position, androidx.media3.ui.R.id.exo_duration, androidx.media3.ui.R.id.exo_ffwd_with_amount)
            .forEach { id ->
                val en = english.findViewById<TextView>(id)
                val arView = arabic.findViewById<TextView>(id)
                val latin = PlayerTimeText.digitHeight(en.paint, PlayerTimeText.LATIN_DIGITS)
                val eastern = PlayerTimeText.digitHeight(arView.paint, AunFormat.digits(PlayerTimeText.LATIN_DIGITS, ar))
                assertTrue("٠–٩ $eastern px vs 0–9 $latin px", eastern >= latin * 0.9)
                // Bold must actually reach the Arabic glyphs: they leave more ink than the same text at weight 400.
                val text = AunFormat.digits(PlayerTimeText.LATIN_DIGITS, ar)
                val regular = Paint(arView.paint).apply {
                    typeface = Typeface.create(Typeface.DEFAULT, 400, false)
                    isFakeBoldText = false
                }
                val boldInk = ink(arView.paint, text)
                val regularInk = ink(regular, text)
                assertTrue(
                    "weight ${arView.typeface.weight}, fake ${arView.paint.isFakeBoldText}: ink $boldInk vs regular $regularInk",
                    boldInk > regularInk * 1.1
                )
                assertEquals(en.currentTextColor, arView.currentTextColor)
                // ٠–٩ sit at the height 0–9 do: the middle of their ink, from the view's middle, within 2 px.
                val enMiddle = inkMiddle(en, PlayerTimeText.LATIN_DIGITS)
                val arMiddle = inkMiddle(arView, text)
                assertTrue("${resourceName(arView)}: middle $arMiddle vs $enMiddle", kotlin.math.abs(arMiddle - enMiddle) <= 2f)
            }
        assertTrue(
            "the duration stays dimmer than the position",
            arabic.findViewById<TextView>(androidx.media3.ui.R.id.exo_duration).currentTextColor !=
                arabic.findViewById<TextView>(androidx.media3.ui.R.id.exo_position).currentTextColor
        )
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    @Test
    fun audioTrackBitrateUsesArabicDigits() {
        val view = attached("ar-ldrtl", ar)
        val audio = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).setChannelCount(2).setAverageBitrate(128_000).build()
        // PlayerControlView builds exactly this provider from its own resources.
        val name = DefaultTrackNameProvider(view.resources).getTrackName(audio)
        assertTrue(name, name.contains("٠٫١٣"))
        assertFalse(name, name.any { it in '0'..'9' })
    }

    /** Where the middle of [text]'s ink would sit in [view], from the view's middle (+ = lower). */
    private fun inkMiddle(view: TextView, text: String): Float {
        val bounds = Rect().also { view.paint.getTextBounds(text, 0, text.length, it) }
        return view.totalPaddingTop + view.layout.getLineBaseline(0) + (bounds.top + bounds.bottom) / 2f - view.height / 2f
    }

    private fun resourceName(view: TextView) = view.resources.getResourceEntryName(view.id)

    /** Pixels [paint] covers drawing [text]. */
    private fun ink(paint: Paint, text: String): Int {
        val bounds = Rect().also { paint.getTextBounds(text, 0, text.length, it) }
        val bitmap = Bitmap.createBitmap(bounds.width() + 8, bounds.height() + 8, Bitmap.Config.ARGB_8888)
        val black = Paint(paint).apply { color = Color.BLACK }
        Canvas(bitmap).drawText(text, 4f - bounds.left, 4f - bounds.top, black)
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return pixels.count { Color.alpha(it) > 128 }
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun attached(qualifier: String, locale: Locale): PlayerView {
        RuntimeEnvironment.setQualifiers("$qualifier-w960dp-h540dp-land-television-xhdpi")
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val view = tvPlayerView(activity, FixedPlayer(positionMs = 300_000, durationMs = 2_710_000), locale)
        activity.setContentView(view)
        view.showController()
        shadowOf(Looper.getMainLooper()).idle()
        return view
    }

    @Test fun speedMenuUsesTheAppNumbers() {
        RuntimeEnvironment.setQualifiers("ar-ldrtl")
        assertEquals(speeds(ar, "عادية"), speedMenu())
        RuntimeEnvironment.setQualifiers("en-ldltr")
        assertEquals(speeds(Locale.ENGLISH, "Normal"), speedMenu())
    }

    private fun speedMenu(): List<String> =
        RuntimeEnvironment.getApplication().resources.getStringArray(androidx.media3.ui.R.array.exo_controls_playback_speeds).toList()

    /** Media3's PlayerControlView.PLAYBACK_SPEEDS, labelled the way the phone player labels them. */
    private fun speeds(locale: Locale, normal: String): List<String> =
        listOf(0.25, 0.5, 0.75, 1.0, 1.25, 1.5, 2.0).map { if (it == 1.0) normal else AunFormat.number(it, locale, maxFraction = 2) + "×" }

    private fun shown(view: TextView): String =
        (view.transformationMethod?.getTransformation(view.text, view) ?: view.text).toString()
}
