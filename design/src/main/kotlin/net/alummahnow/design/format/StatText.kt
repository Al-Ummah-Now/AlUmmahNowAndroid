package net.alummahnow.design.format

import android.content.res.Resources
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DecimalStyle
import java.util.Locale
import net.alummahnow.design.R

// The counts, times and measures of [AunFormat] as text, for composables and for what is drawn outside them (the home
// screen widgets): one source, so a number reads the same in both.

private fun Resources.say(locale: Locale, @StringRes id: Int, number: String): String = AunFormat.format(getString(id), locale, number)

/** [net.alummahnow.design.format.compactCount] outside composition. */
fun Resources.compactCount(n: Long, beforeNoun: Boolean = false, locale: Locale = displayLocale()): String {
    val c = AunFormat.compact(n, locale)
    return when (c.scale) {
        AunFormat.Scale.NONE -> c.number
        // Arabic: «ألف», «ألفان», «٣ آلاف», «١١ ألفًا», «١٫٣ ألف» (see [AunFormat.ScaleForm]); no digit before 1 or the dual.
        AunFormat.Scale.THOUSAND -> say(
            locale,
            c.form.pick(
                beforeNoun,
                R.string.aun_count_thousand_one,
                R.string.aun_count_thousand_dual,
                R.string.aun_count_thousand_plural,
                R.string.aun_count_thousand_tamyiz,
                R.string.aun_count_thousand
            ),
            c.number
        )
        AunFormat.Scale.MILLION -> say(
            locale,
            c.form.pick(
                beforeNoun,
                R.string.aun_count_million_one,
                R.string.aun_count_million_dual,
                R.string.aun_count_million_plural,
                R.string.aun_count_million,
                R.string.aun_count_million
            ),
            c.number
        )
        AunFormat.Scale.BILLION -> say(
            locale,
            c.form.pick(
                beforeNoun,
                R.string.aun_count_billion_one,
                R.string.aun_count_billion_dual,
                R.string.aun_count_billion_plural,
                R.string.aun_count_billion_tamyiz,
                R.string.aun_count_billion
            ),
            c.number
        )
    }
}

private fun AunFormat.ScaleForm.pick(beforeNoun: Boolean, one: Int, dual: Int, plural: Int, tamyiz: Int, singular: Int): Int =
    when (this) {
        AunFormat.ScaleForm.ONE -> one
        AunFormat.ScaleForm.DUAL -> if (beforeNoun) dualConstruct(dual) else dual
        AunFormat.ScaleForm.PLURAL -> plural
        AunFormat.ScaleForm.TAMYIZ -> if (beforeNoun) singular else tamyiz
        AunFormat.ScaleForm.SINGULAR -> singular
    }

private fun dualConstruct(dual: Int): Int = when (dual) {
    R.string.aun_count_thousand_dual -> R.string.aun_count_thousand_dual_construct
    R.string.aun_count_billion_dual -> R.string.aun_count_billion_dual_construct
    else -> dual
}

/** "1.2K views" / «١٫٢ ألف مشاهدة» outside composition; see [net.alummahnow.design.format.viewsLabel]. */
fun Resources.viewsLabel(views: Long, locale: Locale = displayLocale()): String = nounCount(views, VIEWS, locale)

internal class NounRes(
    @PluralsRes val plurals: Int,
    @StringRes val none: Int,
    @StringRes val compact: Int,
    @StringRes val thousandDual: Int,
    @StringRes val millionDual: Int,
    @StringRes val billionDual: Int
)

private val VIEWS = NounRes(
    R.plurals.aun_views,
    R.string.aun_views_none,
    R.string.aun_views_compact,
    R.string.aun_views_thousand_dual,
    R.string.aun_views_million_dual,
    R.string.aun_views_billion_dual
)

internal val SUBSCRIBERS = NounRes(
    R.plurals.aun_subscribers,
    R.string.aun_subscribers_none,
    R.string.aun_subscribers_compact,
    R.string.aun_subscribers_thousand_dual,
    R.string.aun_subscribers_million_dual,
    R.string.aun_subscribers_billion_dual
)

internal fun Resources.nounCount(count: Long, res: NounRes, locale: Locale): String {
    if (count <= 0) return getString(res.none)
    val c = AunFormat.compact(count, locale)
    if (c.scale == AunFormat.Scale.NONE) {
        val quantity = count.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
        return AunFormat.format(getQuantityString(res.plurals, quantity), locale, c.number)
    }
    if (c.form == AunFormat.ScaleForm.DUAL) {
        val id = when (c.scale) {
            AunFormat.Scale.MILLION -> res.millionDual
            AunFormat.Scale.BILLION -> res.billionDual
            else -> res.thousandDual
        }
        return say(locale, id, c.number)
    }
    return say(locale, res.compact, compactCount(count, beforeNoun = true, locale = locale))
}

/** Watch time is said in hours from two hours on, in minutes below, as the web Studio's `watchTimeUnit`. */
fun watchTimeInHours(largestSeconds: Double): Boolean = largestSeconds >= HOURS_FROM

/**
 * "12.3 hr" / «١٢٫٣ س», "48 min" / «٤٨ د», with a no-break space. [hours] keeps one unit for figures that belong
 * together (the days of a chart).
 */
fun Resources.watchTimeLabel(seconds: Double, hours: Boolean = watchTimeInHours(seconds)): String {
    val value = seconds.coerceAtLeast(0.0) / if (hours) SECONDS_IN_HOUR else SECONDS_IN_MINUTE
    val number = AunFormat.number(value, displayLocale(), maxFraction = 1)
    return aunString(if (hours) R.string.aun_unit_hours else R.string.aun_unit_minutes, number).replace(' ', NO_BREAK)
}

/** How long something has lasted, in whole units: "42 min", "1 hr 5 min" / «١ س ٥ د»; never less than a minute. */
fun Resources.lastedLabel(seconds: Long): String {
    val minutes = (seconds / SECONDS_IN_MINUTE.toLong()).coerceAtLeast(1)
    val hours = minutes / MINUTES_IN_HOUR
    val rest = minutes % MINUTES_IN_HOUR
    val inHours = if (hours > 0) aunString(R.string.aun_unit_hours, AunFormat.number(hours, displayLocale())) else null
    val inMinutes = if (hours == 0L || rest > 0) aunString(R.string.aun_unit_minutes, AunFormat.number(rest, displayLocale())) else null
    return listOfNotNull(inHours, inMinutes).joinToString(" ") { it.replace(' ', NO_BREAK) }
}

/** The time of day: "12:05 PM" / «١٢:٠٥ م», as in [AunFormat.exactDateTime]. */
fun Resources.clockLabel(at: ZonedDateTime): String {
    val locale = displayLocale()
    val style = if (AunFormat.isArabic(locale)) DecimalStyle.STANDARD.withZeroDigit('٠') else DecimalStyle.STANDARD
    val format = DateTimeFormatter.ofPattern("h:mm a").withLocale(AunFormat.numberingLocale(locale)).withDecimalStyle(style)
    return AunFormat.digits(at.format(format), locale).replace(' ', NO_BREAK)
}

private const val NO_BREAK = '\u00A0'
private const val HOURS_FROM = 7200.0
private const val SECONDS_IN_HOUR = 3600.0
private const val SECONDS_IN_MINUTE = 60.0
private const val MINUTES_IN_HOUR = 60L

/** [net.alummahnow.design.format.fileSizeLabel] outside composition. */
fun Resources.fileSizeLabel(bytes: Long): String {
    val size = AunFormat.fileSize(bytes, displayLocale())
    val unit = when (size.unit) {
        AunFormat.SizeUnit.BYTE -> R.string.aun_size_bytes
        AunFormat.SizeUnit.KILO -> R.string.aun_size_kb
        AunFormat.SizeUnit.MEGA -> R.string.aun_size_mb
        AunFormat.SizeUnit.GIGA -> R.string.aun_size_gb
        AunFormat.SizeUnit.TERA -> R.string.aun_size_tb
    }
    return isolate(aunString(unit, size.number))
}
