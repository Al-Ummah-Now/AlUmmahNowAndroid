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
    val line: String? = null,
    val note: String? = null,
    /** Its figures come first: the chart is only for the room a taller cell leaves. */
    val spares: Boolean = false,
    val tap: Tap = Tap.App,
    /** What a screen reader says for the whole widget. */
    val spoken: String = ""
) {
    /** How its parts are laid out: a number with figures and a chart, one video, several, a stream, or groups of shares. */
    enum class Shape { FIGURES, CLIP, CLIPS, LIVE, GROUPS }

    enum class Sign { NONE, UP, DOWN, LEVEL, CLOCK, OFFLINE, WARNING, KEY, CHANNEL, LOCK, FILM, RANK, GLOBE, AIR, EYE, PEOPLE, WATCH }

    enum class Tone { QUIET, GOOD, BAD }

    /** [line] is under the label; [name] and [picture] draw the channel's logo. */
    data class Owner(val line: String, val name: String, val picture: String?)

    /** When the numbers are from: "12:05 PM", and in words where there is room. */
    data class Stamp(val sign: Sign, val text: String, val long: String)

    data class Message(val sign: Sign, val title: String, val body: String, val button: String? = null)

    /** "15.6" and "K views". A word on its own («ألفان») is the number. */
    data class Headline(val number: String, val after: String = "")

    /** What the headline is compared with. */
    data class Aside(val sign: Sign, val figure: String, val tone: Tone, val caption: String)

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
        val before: List<Double>? = null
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

    /** What a tap opens. An app adds its own pages. */
    interface Tap {
        data object App : Tap

        /** The widget's own settings. */
        data object Choose : Tap
        data object Refresh : Tap
    }
}
