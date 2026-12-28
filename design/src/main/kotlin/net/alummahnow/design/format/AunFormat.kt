@file:Suppress("SpreadOperator") // vararg arguments are passed through to String.format

package net.alummahnow.design.format

import android.icu.text.RelativeDateTimeFormatter
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DecimalStyle
import java.time.format.FormatStyle
import java.util.Currency
import java.util.Locale

/**
 * The one display formatter of the Android apps. Every number, count, percentage, date, time, duration,
 * file size and amount of money that people see goes through here (a CI guard, `scripts/check-display-format.py`,
 * rejects display formatting anywhere else).
 *
 * Owner decisions (2026-11-15, 2026-11-21): in Arabic the apps show Eastern Arabic (Hindi) numerals ٠–٩ everywhere, never
 * grouped («٤٨٨٧», «١٢٣٤٫٥»): in most Arabic UI fonts a thousands mark «٬» looks like the decimal mark «٫», so «٫» is the
 * only comma-like mark. English keeps "4,887". The digits do
 * not depend on the device region or numbering settings: Arabic formatting always uses the `arab` numbering system
 * (`ar-u-nu-arab`) with explicit symbols, and English keeps Arabic numerals 0–9. Codes, ids, URLs, version numbers
 * and text people type stay as typed; [normalizeDigits] turns ٠–٩ typed into numeric fields into 0–9.
 *
 * Pure functions of their arguments, so they are unit-tested on the JVM.
 */
object AunFormat {
    private const val EASTERN_ZERO = '٠'
    private const val EXTENDED_ZERO = '۰'
    private const val ARABIC_DECIMAL = '٫'
    private const val ARABIC_PERCENT = '٪'

    /** Arabic UI → Eastern Arabic (Hindi) numerals. */
    fun isArabic(locale: Locale): Boolean = locale.language == "ar"

    /** The locale with an explicit numbering system: Arabic → `ar-u-nu-arab`, others unchanged. */
    fun numberingLocale(locale: Locale): Locale =
        if (isArabic(locale)) Locale.Builder().setLocale(locale).setUnicodeLocaleKeyword("nu", "arab").build() else locale

    /** Replaces Arabic numerals 0–9 in already-assembled numeric text with ٠–٩ (Arabic UI only). */
    fun digits(text: String, locale: Locale): String {
        if (!isArabic(locale)) return text
        return buildString(text.length) {
            text.forEach { c -> append(if (c in '0'..'9') EASTERN_ZERO + (c - '0') else c) }
        }
    }

    /**
     * Like [digits], and a decimal point between two digits becomes the Arabic decimal separator (٫): "1.5" → "١٫٥".
     * Dots elsewhere (the one in the «م.ب» abbreviation) stay.
     */
    fun decimal(text: String, locale: Locale): String =
        if (isArabic(locale)) digits(DECIMAL_POINT.replace(text, ARABIC_DECIMAL.toString()), locale) else text

    private val DECIMAL_POINT = Regex("(?<=[0-9\u0660-\u0669])\\.(?=[0-9\u0660-\u0669])")

    /**
     * The separator between values in a meta line ("Public · 1.2K views · Nov 6"). In Arabic a dot («·» or «•») reads as
     * the digit zero «٠» («عام • ١٢ ألف» looks like «١٢٠ ألف»), so Arabic uses the Arabic comma: «عام، ١٢ ألف مشاهدة».
     */
    fun separator(locale: Locale, bullet: Boolean = false): String = when {
        isArabic(locale) -> "\u060C "
        bullet -> " \u2022 "
        else -> " \u00B7 "
    }

    /**
     * A list of user-supplied words (tags, keywords) in a sentence: «سباحة، رياضة» in Arabic, "swimming, sport" in
     * English. Each item keeps its own direction ([isolate]), so a Latin tag in an Arabic list cannot reorder the commas.
     */
    fun joinList(items: List<String>, locale: Locale): String =
        items.filter { it.isNotBlank() }.joinToString(if (isArabic(locale)) "\u060C " else ", ") { isolate(it) }

    /**
     * Joins the non-blank [parts] of a meta line with [separator]. Each part is a direction [isolate], so an Arabic
     * channel name in an English line (or English in an Arabic one) keeps its own order and cannot pull a neighbouring
     * number into it ("1.5 · الأمة الآنK views"). A part that is a joined line itself is not isolated again: outside its
     * own isolates it has only commas, which would turn it left-to-right («، ب أ» for «أ، ب»).
     */
    fun joinMeta(parts: List<String?>, locale: Locale, bullet: Boolean = false): String =
        parts.filterNot { it.isNullOrBlank() }.joinToString(separator(locale, bullet)) { if (isJoined(it!!)) it else isolate(it) }

    /**
     * Keeps [text] in its own direction inside a line. Left-to-right text, or text with no letters (a time, «٨٢٪»), is
     * wrapped in LRI (U+2066) … PDI (U+2069). Arabic text without digits is wrapped in RLI (U+2067) … PDI, which keeps
     * an Arabic channel name from pulling the number after it in an English line. Arabic text holding digits is
     * bracketed by right-to-left marks (U+200F) instead: Android text layout reorders digits inside a right-to-left
     * isolate or embedding, so «عند ٠:٤٢» drew as «٠:٤٢عند» and «٧٣٤ م.ب» as «م.ب٧٣٤» (#53). Letters inside nested
     * isolates do not count.
     */
    fun isolate(text: String): String = when {
        !firstStrongIsRtl(text) -> LRI + text + PDI
        text.any(Char::isDigit) -> RLM + text + RLM
        else -> RLI + text + PDI
    }

    /** Every letter and digit of [text] is in an isolate already. */
    private fun isJoined(text: String): Boolean {
        var depth = 0
        return text.any { it == PDI } &&
            text.none { c ->
                if (c == LRI || c == RLI || c == FSI) depth++
                if (c == PDI && depth > 0) depth--
                depth == 0 && c.isLetterOrDigit()
            }
    }

    private fun firstStrongIsRtl(text: String): Boolean {
        var depth = 0
        for (c in text) {
            when (c) {
                LRI, RLI, FSI -> depth++
                PDI -> if (depth > 0) depth--
                else -> if (depth == 0) {
                    when (Character.getDirectionality(c)) {
                        Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
                        Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return true
                    }
                }
            }
        }
        return false
    }

    private const val LRI = '\u2066'
    private const val RLI = '\u2067'
    private const val FSI = '\u2068'
    private const val PDI = '\u2069'
    private const val RLM = '\u200F'

    /** ٠–٩ and ۰–۹ typed by people become 0–9, so numeric inputs and codes parse the same in every language. */
    fun normalizeDigits(text: String): String = buildString(text.length) {
        text.forEach { c ->
            append(
                when (c) {
                    in EASTERN_ZERO..EASTERN_ZERO + 9 -> '0' + (c - EASTERN_ZERO)
                    in EXTENDED_ZERO..EXTENDED_ZERO + 9 -> '0' + (c - EXTENDED_ZERO)
                    else -> c
                }
            )
        }
    }

    private fun symbols(locale: Locale): DecimalFormatSymbols =
        if (isArabic(locale)) {
            DecimalFormatSymbols.getInstance(Locale.ROOT).apply {
                zeroDigit = EASTERN_ZERO
                decimalSeparator = ARABIC_DECIMAL
                monetaryDecimalSeparator = ARABIC_DECIMAL
                percent = ARABIC_PERCENT
            }
        } else {
            DecimalFormatSymbols.getInstance(locale)
        }

    private fun decimalFormat(locale: Locale, pattern: String, minFraction: Int, maxFraction: Int): DecimalFormat =
        DecimalFormat(pattern, symbols(locale)).apply {
            minimumFractionDigits = minFraction
            maximumFractionDigits = maxFraction
            if (isArabic(locale)) isGroupingUsed = false
        }

    /** 1234 → "1,234" / "١٢٣٤". */
    fun number(value: Long, locale: Locale, grouping: Boolean = true): String =
        decimalFormat(locale, if (grouping) "#,##0" else "0", 0, 0).format(value)

    /** 1.5 → "1.5" / "١٫٥", with [maxFraction] digits at most. */
    fun number(value: Double, locale: Locale, maxFraction: Int = 1, minFraction: Int = 0): String =
        decimalFormat(locale, "#,##0.#", minFraction, maxFraction).format(value)

    /** 0.42 → "42%" / "٤٢٪". */
    fun percent(fraction: Double, locale: Locale, maxFraction: Int = 0): String =
        decimalFormat(locale, "#,##0%", 0, maxFraction).format(fraction)

    /** 75 → "1:15", 3725 → "1:02:05" (Arabic: "١:١٥"). Durations keep the clock order, as in the web player. */
    fun duration(totalSeconds: Long, locale: Locale): String {
        val s = totalSeconds.coerceAtLeast(0)
        val h = s / SECONDS_PER_HOUR
        val m = (s % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
        val sec = s % SECONDS_PER_MINUTE
        val two = { v: Long -> v.toString().padStart(2, '0') }
        val raw = if (h > 0) "$h:${two(m)}:${two(sec)}" else "$m:${two(sec)}"
        return digits(raw, locale)
    }

    /** A position in a video: 42_000 ms → "0:42" / "٠:٤٢". */
    fun timecode(ms: Long, locale: Locale): String = duration(ms / MS_PER_SECOND, locale)

    /**
     * Capped notification badge count (`null` when `<= 0`, `"1"`..`"9"` / `"١"`..`"٩"`, `"9+"` / `"٩+"` when `>= 10`).
     */
    fun badgeCap9(count: Int, locale: Locale): String? = when {
        count <= 0 -> null
        count > BADGE_CAP -> "${digits(BADGE_CAP.toString(), locale)}+"
        else -> digits(count.toString(), locale)
    }

    /** Clock minute from midnight (`0..1439`) as `"22:00"` / `"٢٢:٠٠"`. */
    fun minuteOfDay(minute: Int, locale: Locale): String {
        val clamped = ((minute % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
        val h = (clamped / MINUTES_PER_HOUR).toString().padStart(2, '0')
        val m = (clamped % MINUTES_PER_HOUR).toString().padStart(2, '0')
        return digits("$h:$m", locale)
    }

    enum class Scale { NONE, THOUSAND, MILLION, BILLION }

    /**
     * Which form of the scale word the shown number takes. Arabic never puts a digit before 1 or the dual: exactly 1 is
     * the word alone («ألف»), exactly 2 the dual alone («ألفان», «ألفا مشاهدة» before a noun), a whole 3–10 the plural
     * after the digit («٣ آلاف»). A whole number ending in 11–99 takes the accusative when it stands alone («١٢ ألفًا»,
     * «١٢٠ ألفًا») and the singular before a noun («١٢ ألف مشاهدة»): [TAMYIZ]. Anything else (100, any decimal) is the
     * singular after the number («١٠٠ ألف», «١٫٣ ألف»).
     */
    enum class ScaleForm { ONE, DUAL, PLURAL, TAMYIZ, SINGULAR }

    /** The number part of a compact count; the scale word comes from string resources (see [compactCount]). */
    data class Compact(val number: String, val scale: Scale, val form: ScaleForm = ScaleForm.SINGULAR)

    /** 950 → ("950", NONE), 1_250 → ("1.2", THOUSAND), 3_400_000 → ("3.4", MILLION). Truncates, never rounds up. */
    fun compact(n: Long, locale: Locale): Compact {
        val (value, scale) = when {
            n >= 1_000_000_000 -> n / 1_000_000_000.0 to Scale.BILLION
            n >= 1_000_000 -> n / 1_000_000.0 to Scale.MILLION
            n >= 1_000 -> n / 1_000.0 to Scale.THOUSAND
            else -> return Compact(number(n.coerceAtLeast(0), locale), Scale.NONE)
        }
        val truncated = kotlin.math.floor(value * 10) / 10
        val whole = truncated == kotlin.math.floor(truncated)
        val form = when {
            // Millions are always «{n} م» («١ م», «١٫٢ م»; owner 2026-11-21): no word forms to agree with.
            scale == Scale.MILLION -> ScaleForm.SINGULAR
            whole && truncated == ONE_SCALE -> ScaleForm.ONE
            whole && truncated == DUAL_SCALE -> ScaleForm.DUAL
            whole && truncated in PLURAL_SCALE_MIN..PLURAL_SCALE_MAX -> ScaleForm.PLURAL
            whole && (truncated.toLong() % HUNDRED) in TAMYIZ_MIN..TAMYIZ_MAX -> ScaleForm.TAMYIZ
            else -> ScaleForm.SINGULAR
        }
        return Compact(number(truncated, locale, maxFraction = 1), scale, form)
    }

    enum class SizeUnit { BYTE, KILO, MEGA, GIGA, TERA }

    /** The number part of a file size; the unit comes from string resources (see `fileSizeLabel`). */
    data class FileSize(val number: String, val unit: SizeUnit)

    /**
     * A file size in decimal units (1 kB = 1000 bytes, as Android and the web show sizes): 734_003_200 → ("734", MEGA),
     * 1_534_000 → ("1.5", MEGA), 512 → ("512", BYTE). One decimal below 10, none above; cut, never rounded up, like
     * counts. Arabic gets ٠–٩ and «٫», never grouped.
     */
    fun fileSize(bytes: Long, locale: Locale): FileSize {
        var value = bytes.coerceAtLeast(0).toDouble()
        var unit = SizeUnit.BYTE
        while (value >= SIZE_STEP && unit != SizeUnit.TERA) {
            value /= SIZE_STEP
            unit = SizeUnit.entries[unit.ordinal + 1]
        }
        val shown = if (unit != SizeUnit.BYTE && value < ONE_DECIMAL_BELOW) {
            kotlin.math.floor(value * 10) / 10
        } else {
            kotlin.math.floor(value)
        }
        return FileSize(number(shown, locale, maxFraction = 1), unit)
    }

    private fun dateFormatter(base: DateTimeFormatter, locale: Locale): DateTimeFormatter {
        val style = if (isArabic(locale)) DecimalStyle.STANDARD.withZeroDigit(EASTERN_ZERO) else DecimalStyle.STANDARD
        return base.withLocale(numberingLocale(locale)).withDecimalStyle(style)
    }

    /** A calendar date in the locale's [style] ("Nov 15, 2026" in English), with ٠–٩ in Arabic. */
    fun date(date: LocalDate, locale: Locale, style: FormatStyle = FormatStyle.MEDIUM): String =
        digits(date.format(dateFormatter(DateTimeFormatter.ofLocalizedDate(style), locale)), locale)

    /** A short day and month for chart axes ("6 Oct" / «٦ أكتوبر»), with ٠–٩ in Arabic. */
    fun dayMonth(date: LocalDate, locale: Locale): String =
        digits(date.format(dateFormatter(DateTimeFormatter.ofPattern("d MMM"), locale)), locale)

    /** A day of this year in a sentence ("December 30" / «٣٠ ديسمبر»), with ٠–٩ in Arabic. */
    fun monthDay(date: LocalDate, locale: Locale): String =
        digits(date.format(dateFormatter(DateTimeFormatter.ofPattern(if (isArabic(locale)) "d MMMM" else "MMMM d"), locale)), locale)

    /** The Hijri (Umm al-Qura) calendar date of [date], e.g. "5 Jumada II 1448" / «٥ جمادى الآخرة ١٤٤٨». */
    fun hijriDate(date: LocalDate, locale: Locale): String {
        val hijri = java.time.chrono.HijrahDate.from(date)
        val pattern = DateTimeFormatter.ofPattern("d MMMM y").withChronology(java.time.chrono.HijrahChronology.INSTANCE)
        return digits(hijri.format(dateFormatter(pattern, locale)), locale)
    }

    /** A date and time in the locale's styles, with ٠–٩ in Arabic. */
    fun dateTime(
        dateTime: ZonedDateTime,
        locale: Locale,
        dateStyle: FormatStyle = FormatStyle.MEDIUM,
        timeStyle: FormatStyle = FormatStyle.SHORT
    ): String = digits(dateTime.format(dateFormatter(DateTimeFormatter.ofLocalizedDateTime(dateStyle, timeStyle), locale)), locale)

    /** An ISO-8601 instant or date-time from the API ("2026-11-12T18:32:00Z", with an offset, or a bare date). */
    fun parseInstant(text: String?): Instant? {
        val value = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching { Instant.parse(value) }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(value).toInstant() }.getOrNull()
            ?: runCatching { LocalDateTime.parse(value).toInstant(ZoneOffset.UTC) }.getOrNull()
            ?: runCatching { LocalDate.parse(value).atStartOfDay().toInstant(ZoneOffset.UTC) }.getOrNull()
    }

    /**
     * "3 days ago" / «قبل ٣ أيام»: the largest whole unit of years (365 days), months (30), weeks, days, hours and
     * minutes, always numeric; under a minute "now" / «الآن». The website's `formatTimeAgo(…, { numeric: 'always' })`.
     */
    fun relativeTime(at: Instant, now: Instant, locale: Locale): String {
        val seconds = Duration.between(at, now).seconds
        val formatter = RelativeDateTimeFormatter.getInstance(numberingLocale(locale))
        val past = seconds >= 0
        val abs = kotlin.math.abs(seconds)
        if (abs < SECONDS_PER_MINUTE) {
            return formatter.format(RelativeDateTimeFormatter.Direction.PLAIN, RelativeDateTimeFormatter.AbsoluteUnit.NOW)
        }
        val (unit, size) = AGO_UNITS.first { abs >= it.second }
        val direction = if (past) RelativeDateTimeFormatter.Direction.LAST else RelativeDateTimeFormatter.Direction.NEXT
        return digits(formatter.format((abs / size).toDouble(), direction, unit), locale)
    }

    /** "November 12, 2026, 6:32 PM" / «١٢ نوفمبر ٢٠٢٦، ٦:٣٢ م»: the long date, then the hour without a leading zero. */
    fun exactDateTime(dateTime: ZonedDateTime, locale: Locale): String {
        val day = dateTime.format(dateFormatter(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG), locale))
        val time = dateTime.format(dateFormatter(DateTimeFormatter.ofPattern("h:mm a"), locale))
        return digits(day + (if (isArabic(locale)) "\u060C " else ", ") + time, locale)
    }

    /** "Dec 18" / «١٨ ديسمبر» for a list row; with its year ("Dec 18, 2025") when that is not [now]'s. */
    fun shortDate(at: ZonedDateTime, now: ZonedDateTime, locale: Locale): String {
        val isThisYear = at.year == now.year
        val pattern = when {
            isArabic(locale) -> if (isThisYear) "d MMMM" else "d MMMM y"
            else -> if (isThisYear) "MMM d" else "MMM d, y"
        }
        return digits(at.format(dateFormatter(DateTimeFormatter.ofPattern(pattern), locale)), locale)
    }

    /** [shortDate] and the time: "Dec 25, 1:00 PM" / «٢٥ ديسمبر، ١:٠٠ م». */
    fun shortDateTime(at: ZonedDateTime, now: ZonedDateTime, locale: Locale): String {
        val time = at.format(dateFormatter(DateTimeFormatter.ofPattern("h:mm a"), locale))
        return shortDate(at, now, locale) + (if (isArabic(locale)) "\u060C " else ", ") + digits(time, locale)
    }

    private val AGO_UNITS = listOf(
        RelativeDateTimeFormatter.RelativeUnit.YEARS to 365L * 24 * 3600,
        RelativeDateTimeFormatter.RelativeUnit.MONTHS to 30L * 24 * 3600,
        RelativeDateTimeFormatter.RelativeUnit.WEEKS to 7L * 24 * 3600,
        RelativeDateTimeFormatter.RelativeUnit.DAYS to 24L * 3600,
        RelativeDateTimeFormatter.RelativeUnit.HOURS to 3600L,
        RelativeDateTimeFormatter.RelativeUnit.MINUTES to 60L
    )

    /**
     * Money: "$12.69" in English; in Arabic the amount with ٠–٩ and the currency's Arabic name ("١٢٫٦٩ دولار أمريكي"). [whole]:
     * without cents.
     */
    fun money(amount: Double, currencyCode: String, locale: Locale, whole: Boolean = false): String {
        val currency = Currency.getInstance(currencyCode)
        val fraction = if (whole) 0 else currency.defaultFractionDigits.coerceAtLeast(0)
        if (isArabic(locale)) {
            val name = ARABIC_CURRENCY_NAMES[currency.currencyCode] ?: currency.getDisplayName(locale)
            return "${number(amount, locale, maxFraction = fraction, minFraction = fraction)} $name"
        }
        return (java.text.NumberFormat.getCurrencyInstance(locale) as DecimalFormat).apply {
            this.currency = currency
            minimumFractionDigits = fraction
            maximumFractionDigits = fraction
        }.format(amount)
    }

    /**
     * Formats a string resource pattern. Integer arguments (`%d`, `%1$d`) go through [number], so their digits
     * follow the rules above instead of the platform's `String.format` locale data; other arguments are unchanged.
     */
    fun format(pattern: String, locale: Locale, vararg args: Any?): String {
        val converted = args.map { arg ->
            when (arg) {
                is Int -> number(arg.toLong(), locale, grouping = false)
                is Long -> number(arg, locale, grouping = false)
                is Short -> number(arg.toLong(), locale, grouping = false)
                else -> arg
            }
        }
        return String.format(Locale.ROOT, INTEGER_PLACEHOLDER.replace(pattern, "%$1s"), *converted.toTypedArray())
    }

    private val INTEGER_PLACEHOLDER = Regex("%(\\d+\\$)?d")

    /** Names that read naturally in Arabic text; any other currency uses the platform's Arabic name. */
    private val ARABIC_CURRENCY_NAMES = mapOf(
        "USD" to "دولار أمريكي",
        "EUR" to "يورو",
        "GBP" to "جنيه إسترليني",
        "SAR" to "ريال سعودي",
        "AED" to "درهم إماراتي",
        "EGP" to "جنيه مصري"
    )

    private const val SIZE_STEP = 1000.0
    private const val ONE_DECIMAL_BELOW = 10.0
    private const val SECONDS_PER_MINUTE = 60L
    private const val SECONDS_PER_HOUR = 3600L
    private const val MS_PER_SECOND = 1000L
    private const val MINUTES_PER_HOUR = 60
    private const val MINUTES_PER_DAY = 1440
    private const val BADGE_CAP = 9
    private const val ONE_SCALE = 1.0
    private const val HUNDRED = 100L
    private const val TAMYIZ_MIN = 11L
    private const val TAMYIZ_MAX = 99L
    private const val DUAL_SCALE = 2.0
    private const val PLURAL_SCALE_MIN = 3.0
    private const val PLURAL_SCALE_MAX = 10.0
}
