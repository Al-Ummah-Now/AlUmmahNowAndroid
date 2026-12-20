package net.alummahnow.tv

import android.graphics.Rect
import android.text.method.TransformationMethod
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.media3.ui.PlayerView
import java.util.Locale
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
        position.transformationMethod = method
        duration.transformationMethod = method
        // The rewind / fast-forward buttons write their seconds ("5", "15") with String.valueOf.
        listOf(androidx.media3.ui.R.id.exo_rew_with_amount, androidx.media3.ui.R.id.exo_ffwd_with_amount).forEach { id ->
            view.findViewById<TextView>(id)?.transformationMethod = method
        }
        separator(position, duration)?.text = SEPARATOR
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

    private const val SECONDS_PER_UNIT = 60L
    private const val SEPARATOR = "/"
}
