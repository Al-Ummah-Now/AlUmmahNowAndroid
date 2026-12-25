package net.alummahnow.widgets

/** How much a widget has room for. */
enum class WidgetSize { SMALL, MEDIUM, LARGE }

/** Everything a widget says, in the app's language. How it is drawn is [WidgetViews]'s. */
data class WidgetFace(
    /** The mark of the widget's kind, before its name. */
    val sign: Sign,
    val shape: Shape,
    val size: WidgetSize,
    val label: String,
    /** The period, where the widget has one and says it beside its name. */
    val context: String = "",
    /** The period and the channel, where there is room for both. */
    val longContext: String? = null,
    /** Whose numbers these are: only with several channels. */
    val owner: Owner? = null,
    val stamp: Stamp? = null,
    val loading: Boolean = false,
    val message: Message? = null,
    val onAir: String? = null,
    val headline: Headline? = null,
    val headlineNote: String? = null,
    val aside: Aside? = null,
    val chart: Chart? = null,
    val chartTitle: String? = null,
    val chartSpan: String? = null,
    val stats: List<Stat> = emptyList(),
    val groups: List<Group> = emptyList(),
    val clips: List<Clip> = emptyList(),
    val meter: Meter? = null,
    val lines: List<Line> = emptyList(),
    val linesTitle: String? = null,
    /** The lines stand side by side in this many columns. */
    val columns: Int = 1,
    /** Only for the room a taller small widget leaves under its figure; [line] is then under them. */
    val spare: List<Line> = emptyList(),
    val line: String? = null,
    val note: String? = null,
    /** Its figures come first: the chart is only for the room a taller cell leaves. */
    val spares: Boolean = false,
    val tap: Tap = Tap.App,
    /** What a screen reader says for the whole widget. */
    val spoken: String = ""
) {
    /** How its parts are laid out: a number with figures and a chart, one video, several, a stream, groups of shares, or lines. */
    enum class Shape { FIGURES, CLIP, CLIPS, LIVE, GROUPS, LINES }

    enum class Sign {
        NONE,
        UP,
        DOWN,
        LEVEL,
        CLOCK,
        OFFLINE,
        WARNING,
        KEY,
        CHANNEL,
        LOCK,
        FILM,
        RANK,
        GLOBE,
        AIR,
        EYE,
        PEOPLE,
        WATCH,
        GRID,
        BELL,
        PULSE,
        JOBS,
        WAVE,
        CARD,
        GAUGE,
        MAIL
    }

    enum class Tone { QUIET, GOOD, BAD }

    /** [line] is under the label; [name] and [picture] draw the channel's logo. */
    data class Owner(val line: String, val name: String, val picture: String?)

    /** When the numbers are from: "12:05 PM", and in words where there is room. */
    data class Stamp(val sign: Sign, val text: String, val long: String)

    data class Message(val sign: Sign, val title: String, val body: String, val button: String? = null)

    /** "15.6" and "K views". A word on its own («ألفان») is the number. */
    data class Headline(val number: String, val after: String = "", val alert: Boolean = false) {
        companion object {
            /** "15.6K views" is a number and what follows it; a word on its own («ألفان») is the number. */
            fun of(text: String): Headline {
                val plain = text.filterNot { it in '\u2066'..'\u2069' || it == '\u200F' }
                val end = plain.indexOfFirst { !it.isDigit() && it !in ".,\u066B\u066C" }.let { if (it < 0) plain.length else it }
                return if (end == 0) Headline(plain) else Headline(plain.substring(0, end), plain.substring(end))
            }
        }
    }

    /** What the headline is compared with. */
    data class Aside(
        val sign: Sign,
        val figure: String,
        val tone: Tone,
        val caption: String,
        /** The figure means nothing without its caption: a small widget shows both, smaller if need be, or neither. */
        val named: Boolean = false
    )

    data class Stat(
        val label: String,
        val value: String,
        val note: String? = null,
        val sign: Sign = Sign.NONE,
        val tone: Tone = Tone.QUIET
    )

    data class Chart(
        val values: List<Double>,
        /** A bar a day; a line where the days are too many for bars. */
        val bars: Boolean,
        val from: String,
        val to: String,
        /** The last value is of a day that is not over. */
        val unfinished: Boolean,
        val middle: String? = null,
        /** The busiest day's figure, at the top of the scale. */
        val top: String? = null,
        val average: Double? = null,
        val before: List<Double>? = null,
        /** Instead of [values], how each day went: 1 is a whole day, null one that was not measured. */
        val strip: List<Double?> = emptyList()
    )

    data class Group(val title: String, val rows: List<Row>)

    data class Row(val name: String, val value: String, val share: Double, val note: String)

    data class Clip(
        val title: String,
        val note: String?,
        val picture: String?,
        val hidden: Boolean = false,
        /** What it opens where the widget shows several. */
        val tap: Tap? = null
    )

    /** How much of something is used. */
    data class Meter(val share: Double, val alert: Boolean = false)

    /** One of several things: its name and value, and where there is room what is behind it, its change and its [share] of the whole. */
    data class Line(
        val name: String,
        val value: String,
        val detail: String? = null,
        val share: Double? = null,
        val change: Aside? = null,
        val alert: Boolean = false,
        val tap: Tap? = null,
        /** Somebody's own words, of any length: they may end in "…". Any other name is always whole. */
        val isTitle: Boolean = false,
        /** Where only one of the two is bad: [alert] still puts the sign before the name. */
        val valueAlert: Boolean = alert,
        val detailAlert: Boolean = alert,
        /** The neutral value where [value] does not fit in even the smallest words. */
        val brief: String? = null,
        /** The value for a screen reader, with what only a sign or a colour shows. */
        val spoken: String? = null
    )

    /** What a tap opens. An app adds its own pages. */
    interface Tap {
        data object App : Tap

        /** The widget's own settings. */
        data object Choose : Tap
        data object Refresh : Tap
    }
}

/** As many lines as there is room for, in their order: one with an alarm is never left out for one without. */
internal fun List<WidgetFace.Line>.kept(count: Int): List<WidgetFace.Line> {
    val kept = indices.sortedBy { !this[it].alert }.take(count).toSet()
    return filterIndexed { i, _ -> i in kept }
}
