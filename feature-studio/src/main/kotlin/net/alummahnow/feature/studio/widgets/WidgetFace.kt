package net.alummahnow.feature.studio.widgets

import net.alummahnow.core.bridge.studio.widgets.WidgetPeriod

/** Everything a widget says, in the app's language. How it is drawn is [WidgetViews]'s. */
data class WidgetFace(
    val kind: WidgetKind,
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
    val tap: Tap = Tap.App,
    /** What a screen reader says for the whole widget. */
    val spoken: String = ""
) {
    enum class Sign { NONE, UP, DOWN, LEVEL, CLOCK, OFFLINE, WARNING, KEY, CHANNEL, LOCK, FILM, RANK, GLOBE, AIR }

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
        val videoId: String,
        val title: String,
        val note: String?,
        val picture: String?,
        val hidden: Boolean = false
    )

    /** What a tap opens. */
    sealed interface Tap {
        data object App : Tap
        data class Analytics(val channelId: String, val period: WidgetPeriod) : Tap
        data class Video(val channelId: String, val videoId: String) : Tap
        data class Live(val channelId: String) : Tap

        /** The widget's own channel and period. */
        data object Choose : Tap
        data object Refresh : Tap
    }
}
