package net.alummahnow.widgets

import android.content.res.Resources
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.clockLabel
import net.alummahnow.design.format.compactCount
import net.alummahnow.design.format.displayLocale
import net.alummahnow.design.format.isolate
import net.alummahnow.widgets.WidgetFace.Aside
import net.alummahnow.widgets.WidgetFace.Chart
import net.alummahnow.widgets.WidgetFace.Message
import net.alummahnow.widgets.WidgetFace.Sign
import net.alummahnow.widgets.WidgetFace.Stamp
import net.alummahnow.widgets.WidgetFace.Tap
import net.alummahnow.widgets.WidgetFace.Tone

/** What every app's widgets say in the same words: when the numbers are from, how they compare, and what is the matter. */
class WidgetWords(private val res: Resources, private val now: Instant, private val zone: ZoneId) {
    val locale: Locale = res.displayLocale()
    val comma = if (AunFormat.isArabic(locale)) "\u060C " else ", "

    /** When the numbers are from; [sign] is what came of the last update. */
    fun stamp(from: Instant, sign: Sign): Stamp {
        val at = from.atZone(zone)
        val time = res.clockLabel(at)
        val today = at.toLocalDate() == now.atZone(zone).toLocalDate()
        val day = AunFormat.dayMonth(at.toLocalDate(), locale)
        val full = if (today) isolate(time) else isolate(day) + comma + isolate(time)
        return Stamp(sign, if (today) time else day, res.aunString(R.string.widget_updated, full))
    }

    /** While an update the person asked for is on its way. */
    fun updating(face: WidgetFace): WidgetFace {
        val word = res.getString(R.string.widget_updating)
        return face.copy(
            stamp = face.stamp?.copy(text = word, long = word),
            message = face.message?.let { if (face.tap == Tap.Refresh) it.copy(button = word) else it }
        )
    }

    /** Days as a chart, the first and last one called by their dates; [today] is whose number is not whole yet. */
    fun chart(values: List<Double>, first: String, last: LocalDate?, lastSaid: String, today: LocalDate, say: (Double) -> String): Chart {
        // Numbers saved yesterday end on yesterday: that day is over, and is called by its date.
        val unfinished = last == today
        return Chart(
            values,
            bars = values.size <= MOST_BARS,
            from = first,
            to = if (unfinished) {
                res.aunString(R.string.widget_today, say(values.last()))
            } else {
                readout(isolate(lastSaid), say(values.last()))
            },
            unfinished = unfinished
        )
    }

    fun readout(name: String, value: String): String = res.aunString(R.string.widget_day_value, name, value)

    /** [change] is 0.12 for 12% more; [than] says what it is compared with, by default the period before. */
    fun change(change: Double, than: String = res.getString(R.string.widget_than_before)): Aside =
        (change * PERCENT).roundToInt().let { Aside(arrow(it), percent(it), mood(it), than) }

    fun percent(change: Int): String = AunFormat.percent(abs(change) / PERCENT, locale)

    fun arrow(change: Int): Sign = if (change > 0) {
        Sign.UP
    } else if (change < 0) {
        Sign.DOWN
    } else {
        Sign.LEVEL
    }

    fun mood(change: Int): Tone = if (change > 0) {
        Tone.GOOD
    } else if (change < 0) {
        Tone.BAD
    } else {
        Tone.QUIET
    }

    fun offline() =
        Message(Sign.OFFLINE, res.getString(R.string.widget_offline_title), res.getString(R.string.widget_offline_body), retry())

    fun failed() = Message(Sign.WARNING, res.getString(R.string.widget_failed_title), res.getString(R.string.widget_failed_body), retry())

    private fun retry() = res.getString(R.string.widget_retry)

    /** Everything [face] shows, for a screen reader. */
    fun spoken(face: WidgetFace): String {
        val parts = buildList {
            add(face.label)
            add(face.owner?.line?.let(::isolate))
            add(face.longContext ?: face.context)
            add(face.onAir)
            if (face.loading) add(res.getString(R.string.widget_loading))
            face.message?.let {
                add(it.title)
                add(it.body)
            }
            face.headline?.let { add(listOfNotNull(it.number + it.after, face.headlineNote).joinToString(" ")) }
            add(face.line?.let(::isolate))
            add(face.note)
            face.aside?.let { add(listOf(changed(it.sign, it.figure), it.caption).filter(String::isNotEmpty).joinToString(" ")) }
            face.stats.forEach { add(spoken(it)) }
            face.groups.forEach { g ->
                add(g.title)
                g.rows.forEach { add(readout(it.name, it.value)) }
            }
            face.clips.forEach { c -> add(c.note?.let { readout(isolate(c.title), it) } ?: isolate(c.title)) }
            (face.lines + face.spare).forEach { l ->
                add(listOfNotNull(readout(isolate(l.name), l.spoken ?: l.value), l.detail).joinToString(" "))
            }
            add(face.chart?.to)
            add(face.stamp?.long)
        }
        return parts.filterNot { it.isNullOrBlank() }.distinct().joinToString(comma)
    }

    private fun spoken(stat: WidgetFace.Stat) = readout(stat.label, stat.value) + (stat.note?.let { " " + changed(stat.sign, it) } ?: "")

    private fun changed(sign: Sign, figure: String): String = when (sign) {
        Sign.UP -> res.aunString(R.string.widget_spoken_up, figure)
        Sign.DOWN -> res.aunString(R.string.widget_spoken_down, figure)
        else -> figure
    }

    fun count(value: Long): String = res.compactCount(value)

    private companion object {
        const val PERCENT = 100.0
        const val MOST_BARS = 31
    }
}
