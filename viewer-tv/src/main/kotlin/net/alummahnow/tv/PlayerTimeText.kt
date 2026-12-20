package net.alummahnow.tv

import android.content.Context
import android.content.res.Configuration
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Build
import android.text.method.TransformationMethod
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.media3.ui.PlayerView
import java.util.Locale
import kotlin.math.roundToInt
import net.alummahnow.design.format.AunFormat

/**
 * The stock Media3 controls of [PlayerView] write the position and duration with their own formatter
 * (`Util.getStringForTime`: "00:00", Latin digits whatever the UI language) and put a «·» between them, which in Arabic
 * reads as the digit zero «٠». The text views are set inside `PlayerControlView` on every progress tick, so the time is
 * re-rendered at display time instead: a [TransformationMethod] turns whatever Media3 writes into [AunFormat.duration]
 * ("0:42" / «٠:٤٢», never grouped), and the separator becomes the «/» the phone player shows.
 */
internal object PlayerTimeText {
    /**
     * Media3's "mm:ss" / "h:mm:ss" (with "-" for a negative time) as the app's clock text in [locale]; any other text
     * (a seek amount such as "15") keeps its shape and gets the UI language's digits.
     */
    fun render(stock: CharSequence, locale: Locale): String {
        val text = AunFormat.normalizeDigits(stock.toString().trim())
        val negative = text.startsWith("-")
        val parts = text.removePrefix("-").split(':')
        val numbers = parts.mapNotNull { part -> part.toLongOrNull()?.takeIf { it >= 0 } }
        if (parts.size !in 2..3 || numbers.size != parts.size) return AunFormat.digits(text, locale)
        val seconds = numbers.fold(0L) { total, part -> total * SECONDS_PER_UNIT + part }
        val clock = AunFormat.duration(seconds, locale)
        return if (negative) "-$clock" else clock
    }

    /**
     * Puts [render] on the position, duration and seek amounts of [view]'s controls, and «/» between position and
     * duration. The settings menu's speeds come from `exo_controls_playback_speeds`, overridden in `values-ar`.
     */
    fun localize(view: PlayerView, locale: Locale) {
        val position = view.findViewById<TextView>(androidx.media3.ui.R.id.exo_position) ?: return
        val duration = view.findViewById<TextView>(androidx.media3.ui.R.id.exo_duration) ?: return
        val method = Method(locale)
        // The rewind / fast-forward buttons write their seconds ("5", "15") with String.valueOf.
        val amounts = listOf(androidx.media3.ui.R.id.exo_rew_with_amount, androidx.media3.ui.R.id.exo_ffwd_with_amount)
            .mapNotNull { view.findViewById<TextView>(it) }
        (listOf(position, duration) + amounts).forEach { text ->
            text.transformationMethod = method
            if (AunFormat.isArabic(locale)) matchLatinDigits(text, locale)
        }
        separator(position, duration)?.text = SEPARATOR
    }

    /**
     * The context to build the [PlayerView] on: in Arabic its resources use [AunFormat.numberingLocale] (`ar-u-nu-arab`).
     * Media3 formats the rest of its numbers with `Resources.getString(id, args)` in the resources' locale (the audio
     * track names' bitrate, `exo_track_bitrate`, from a `DefaultTrackNameProvider` that `PlayerControlView` builds itself
     * and offers no setter for), so they come out in ٠–٩ with «٫», like [AunFormat.number].
     */
    fun numberingContext(context: Context, locale: Locale): Context {
        if (!AunFormat.isArabic(locale)) return context
        val config = Configuration(context.resources.configuration).apply { setLocale(AunFormat.numberingLocale(locale)) }
        return ContextThemeWrapper(context, context.theme).apply { applyOverrideConfiguration(config) }
    }

    /**
     * Stock Media3 asks for bold with `textStyle`, which did not reach the Arabic glyphs (they drew at weight 400), and
     * ٠–٩ are shorter than 0–9 at one text size: «٥:٠٠» drew about half the size of "05:00", and thin. The view gets bold
     * the way Compose asks for it (a numeric weight on the default family, as the phone player's text does), and its text
     * size is raised until its ٠–٩ look as tall as 0–9 do at the stock size ([digitHeight]), at the same height ([glyphCenter]).
     */
    private fun matchLatinDigits(view: TextView, locale: Locale) {
        val latinCenter = glyphCenter(view.paint, LATIN_DIGITS, view.includeFontPadding)
        // Every one of these is bold in Media3's styles (ExoStyledControls.TimeText, …Button.Center.*WithAmount).
        view.typeface = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Typeface.create(Typeface.DEFAULT, BOLD_WEIGHT, false)
        } else {
            Typeface.DEFAULT_BOLD
        }
        val latin = digitHeight(view.paint, LATIN_DIGITS)
        val arabic = digitHeight(view.paint, AunFormat.digits(LATIN_DIGITS, locale))
        if (latin <= 0 || arabic <= 0) return
        val scale = (latin.toFloat() / arabic).coerceIn(1f, MAX_SCALE)
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, view.textSize * scale)
        // The Arabic font's line box is taller than Roboto's and centres its digits higher («١٥» sat on the rewind ring):
        // move them down (or up) to where the stock 0–9 sit. Centring padding moves text by half of it.
        val shift = (latinCenter - glyphCenter(view.paint, AunFormat.digits(LATIN_DIGITS, locale), view.includeFontPadding)).roundToInt()
        view.setPadding(
            view.paddingLeft,
            view.paddingTop + (2 * shift).coerceAtLeast(0),
            view.paddingRight,
            view.paddingBottom + (-2 * shift).coerceAtLeast(0)
        )
    }

    /**
     * Where the middle of [text]'s ink sits, from the middle of the line box [paint] gives it (+ = lower). With font
     * padding (the stock views keep it) the box runs from the font's top to its bottom, else from ascent to descent.
     */
    private fun glyphCenter(paint: Paint, text: String, fontPadding: Boolean): Float {
        val bounds = Rect().also { paint.getTextBounds(text, 0, text.length, it) }
        val metrics = paint.fontMetrics
        val box = if (fontPadding) metrics.top + metrics.bottom else metrics.ascent + metrics.descent
        return (bounds.top + bounds.bottom) / 2f - box / 2f
    }

    /**
     * How tall the digits in [digits] look: the median height of each one alone. The bounds of the whole run would follow
     * its tallest stroke, and «٥:٠٠» is mostly short digits.
     */
    internal fun digitHeight(paint: Paint, digits: String): Int {
        val bounds = Rect()
        val heights = digits.map { digit ->
            paint.getTextBounds(digit.toString(), 0, 1, bounds)
            bounds.height()
        }.sorted()
        return heights[heights.size / 2]
    }

    /** The id-less «·» text view Media3 puts between the position and the duration (layout `exo_player_control_view`). */
    private fun separator(position: TextView, duration: TextView): TextView? {
        val row = position.parent as? ViewGroup ?: return null
        if (duration.parent !== row) return null
        val from = row.indexOfChild(position)
        val to = row.indexOfChild(duration)
        return (minOf(from, to) + 1 until maxOf(from, to)).map(row::getChildAt).filterIsInstance<TextView>().singleOrNull()
    }

    private class Method(private val locale: Locale) : TransformationMethod {
        override fun getTransformation(source: CharSequence?, view: View?): CharSequence = render(source ?: "", locale)

        override fun onFocusChanged(
            view: View?,
            sourceText: CharSequence?,
            focused: Boolean,
            direction: Int,
            previouslyFocusedRect: Rect?
        ) = Unit
    }

    internal const val LATIN_DIGITS = "0123456789"
    private const val BOLD_WEIGHT = 700
    private const val MAX_SCALE = 1.6f
    private const val SECONDS_PER_UNIT = 60L
    private const val SEPARATOR = "/"
}
