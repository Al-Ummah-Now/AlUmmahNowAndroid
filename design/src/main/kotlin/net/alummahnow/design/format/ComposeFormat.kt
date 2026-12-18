@file:Suppress("SpreadOperator") // vararg arguments are passed through to String.format

package net.alummahnow.design.format

import android.content.res.Resources
import android.icu.text.RelativeDateTimeFormatter
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import net.alummahnow.design.R

// Compose and Android-resource entry points of [AunFormat]: the app language comes from the configuration.

@Composable
fun currentLocale(): Locale = LocalConfiguration.current.locales[0]

/** The locale of [res] (for code outside composition: notifications, snackbars). */
fun Resources.displayLocale(): Locale = configuration.locales[0]

/** A string resource with arguments; integer arguments get the app's digits (٠–٩ in Arabic). Use instead of `stringResource(id, …)`. */
@Composable
fun aunString(@StringRes id: Int, vararg args: Any?): String =
    AunFormat.format(LocalResources.current.getString(id), currentLocale(), *args)

/** A plural resource with arguments, digits as in [aunString]. Use instead of `pluralStringResource(id, n, …)`. */
@Composable
fun aunPlural(@PluralsRes id: Int, count: Int, vararg args: Any?): String =
    AunFormat.format(LocalResources.current.getQuantityString(id, count), currentLocale(), *args)

/** [aunString] outside composition. */
fun Resources.aunString(@StringRes id: Int, vararg args: Any?): String = AunFormat.format(getString(id), displayLocale(), *args)

/** [aunPlural] outside composition. */
fun Resources.aunPlural(@PluralsRes id: Int, count: Int, vararg args: Any?): String =
    AunFormat.format(getQuantityString(id, count), displayLocale(), *args)

/** A meta line ("Public · 1.2K views"); Arabic uses «،» because a dot reads as «٠» (see [AunFormat.separator]). */
@Composable
fun joinMeta(vararg parts: String?): String = AunFormat.joinMeta(parts.toList(), currentLocale())

@Composable
fun joinMeta(parts: List<String?>): String = AunFormat.joinMeta(parts, currentLocale())

@Composable
fun numberLabel(value: Long): String = AunFormat.number(value, currentLocale())

@Composable
fun percentLabel(fraction: Double): String = AunFormat.percent(fraction, currentLocale())

@Composable
fun dateLabel(date: LocalDate, style: FormatStyle = FormatStyle.MEDIUM): String = AunFormat.date(date, currentLocale(), style)

@Composable
fun publicationAgeLabel(date: String?): String? {
    val published = date?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: return null
    val days = ChronoUnit.DAYS.between(published, Instant.now()).coerceAtLeast(0)
    val formatter = RelativeDateTimeFormatter.getInstance(AunFormat.numberingLocale(currentLocale()))
    val direction = RelativeDateTimeFormatter.Direction.LAST
    val unit = when {
        days >= 365 -> RelativeDateTimeFormatter.RelativeUnit.YEARS
        days >= 30 -> RelativeDateTimeFormatter.RelativeUnit.MONTHS
        else -> RelativeDateTimeFormatter.RelativeUnit.DAYS
    }
    val quantity = when (unit) {
        RelativeDateTimeFormatter.RelativeUnit.YEARS -> days / 365
        RelativeDateTimeFormatter.RelativeUnit.MONTHS -> days / 30
        else -> days
    }
    return if (quantity == 0L) {
        formatter.format(RelativeDateTimeFormatter.Direction.THIS, RelativeDateTimeFormatter.AbsoluteUnit.DAY)
    } else {
        formatter.format(quantity.toDouble(), direction, unit)
    }
}

@Composable
fun dateTimeLabel(dateTime: ZonedDateTime): String = AunFormat.dateTime(dateTime, currentLocale())

/**
 * A file size ("734 MB" / «٧٣٤ ميغابايت»): the number, a no-break space, then the unit, kept in its own direction
 * ([isolate]), so in an Arabic line the unit stays after the number and in a mixed line the size cannot pull its
 * neighbours into it.
 */
@Composable
fun fileSizeLabel(bytes: Long): String {
    val size = AunFormat.fileSize(bytes, currentLocale())
    val unit = when (size.unit) {
        AunFormat.SizeUnit.BYTE -> R.string.aun_size_bytes
        AunFormat.SizeUnit.KILO -> R.string.aun_size_kb
        AunFormat.SizeUnit.MEGA -> R.string.aun_size_mb
        AunFormat.SizeUnit.GIGA -> R.string.aun_size_gb
        AunFormat.SizeUnit.TERA -> R.string.aun_size_tb
    }
    return isolate(aunString(unit, size.number))
}

/**
 * A compact count on its own ("12K" / «١٢ ألفًا»). [beforeNoun] is for a count that a noun follows («١٢ ألف مشاهدة»):
 * a whole 11–99 then takes the singular instead of the standalone accusative, and exactly 2 the dual's construct form
 * («ألفا مرئي», not «ألفان»). Below 1,000 the count is exact; from 1,000 it is cut to one decimal, never rounded up.
 */
@Composable
fun compactCount(n: Long, beforeNoun: Boolean = false): String {
    val c = AunFormat.compact(n, currentLocale())
    return when (c.scale) {
        AunFormat.Scale.NONE -> c.number
        // Arabic: «ألف», «ألفان», «٣ آلاف», «١١ ألفًا», «١٫٣ ألف» (see [AunFormat.ScaleForm]); no digit before 1 or the dual.
        AunFormat.Scale.THOUSAND -> aunString(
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
        AunFormat.Scale.MILLION -> aunString(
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
        AunFormat.Scale.BILLION -> aunString(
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

/**
 * A count with its noun from a plurals resource whose items take the number as `%1$s` ("12 comments" / «١٢ تعليقًا»).
 * Below 1,000 the noun follows the full count's plural form; from 1,000 the count is compact and counted by its scale
 * word, so the noun takes the form that follows «ألف» («٣٫٤ ألف تعليق», «ألفا تعليق», "3.4K comments"): the plurals'
 * `other` item. The platform rule: counts of 1,000 and up are compact everywhere except where the exact value matters
 * (a selection, a limit, a confirmation of what an action will change).
 */
@Composable
fun countLabel(@PluralsRes id: Int, count: Long): String {
    if (count < COMPACT_FROM) {
        val quantity = count.coerceAtLeast(0).toInt()
        return aunPlural(id, quantity, AunFormat.number(count.coerceAtLeast(0), currentLocale(), grouping = false))
    }
    return aunPlural(id, OTHER_QUANTITY, compactCount(count, beforeNoun = true))
}

private const val COMPACT_FROM = 1_000L

// Picks the plurals' `other` item in English and Arabic alike (Arabic: 100–102 → other), the form a noun takes after a
// scale word.
private const val OTHER_QUANTITY = 100

/**
 * "1.2K views" / «١٫٢ ألف مشاهدة». Small counts take the Arabic plural form of the full count («٥ مشاهدات»); a compact
 * count is counted by its scale word, so the noun stays singular («ألف مشاهدة», «٨ آلاف مشاهدة», «١٫٣ ألف مشاهدة»),
 * and exactly 2 takes the dual's construct form before the noun («ألفا مشاهدة»). Millions are «١٫٢ مليون مشاهدة».
 */
@Composable
fun viewsLabel(views: Long): String {
    val c = AunFormat.compact(views, currentLocale())
    if (c.scale == AunFormat.Scale.NONE) {
        val quantity = views.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
        return aunPlural(R.plurals.aun_views, quantity, c.number)
    }
    if (c.form == AunFormat.ScaleForm.DUAL) {
        val id = when (c.scale) {
            AunFormat.Scale.MILLION -> R.string.aun_views_million_dual
            AunFormat.Scale.BILLION -> R.string.aun_views_billion_dual
            else -> R.string.aun_views_thousand_dual
        }
        return aunString(id, c.number)
    }
    return aunString(R.string.aun_views_compact, compactCount(views, beforeNoun = true))
}

@Composable
fun durationLabel(seconds: Long): String = AunFormat.duration(seconds, currentLocale())

@Composable
fun badgeCap9Label(count: Int): String? = AunFormat.badgeCap9(count, currentLocale())

@Composable
fun minuteOfDayLabel(minute: Int): String = AunFormat.minuteOfDay(minute, currentLocale())

/** Numeric text assembled elsewhere (already in Arabic numerals 0–9) shown with the app's digits. */
@Composable
fun localizedDigits(text: String): String = AunFormat.digits(text, currentLocale())

/** Like [localizedDigits] but also uses the Arabic decimal separator (٫) for numbers such as "1.5". */
@Composable
fun localizedDecimal(text: String): String = AunFormat.decimal(text, currentLocale())

/** A list of user-supplied words (tags) joined with the app language's comma; see [AunFormat.joinList]. */
@Composable
fun listLabel(items: List<String>): String = AunFormat.joinList(items, currentLocale())

/**
 * Isolates user-supplied text (names, e-mails, titles, times) inside a localised sentence (LRI or RLI … PDI, or
 * right-to-left marks around Arabic with digits, see [AunFormat.isolate]), so Latin text in an Arabic sentence (and
 * the reverse) does not reorder the punctuation around it.
 */
fun isolate(text: String): String = AunFormat.isolate(text)
