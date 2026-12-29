package net.alummahnow.core.bridge.studio.widgets

import java.time.LocalDate
import kotlinx.serialization.Serializable

/** The period of a widget's numbers: the choices of the Analytics page that a widget offers. */
enum class WidgetPeriod(val days: Int) {
    DAYS_7(7),
    DAYS_28(28),
    DAYS_90(90);

    companion object {
        val DEFAULT = DAYS_28

        fun ofDays(days: Int?): WidgetPeriod = entries.firstOrNull { it.days == days } ?: DEFAULT
    }
}

/** A channel the person helps run: what the widgets need of it, and nothing more. */
@Serializable
data class WidgetChannel(
    val id: String,
    val name: String,
    val nameLocalized: Map<String, String> = emptyMap(),
    val avatarUrl: String? = null,
    /** May see its analytics (`analytics.view`, or the owner). */
    val seesAnalytics: Boolean = true,
    /** May manage its live streams (`live.manage`, or the owner). */
    val seesLive: Boolean = true
) {
    fun localizedName(language: String): String = nameLocalized[language]?.takeIf { it.isNotBlank() } ?: name
}

/** One day of a channel or a video. */
@Serializable
data class WidgetDay(
    /** `YYYY-MM-DD`, in the zone the numbers were asked for. */
    val date: String,
    val views: Long = 0,
    val likes: Long = 0,
    val comments: Long = 0,
    val subscribers: Long = 0,
    val watchSeconds: Long = 0
) {
    val day: LocalDate? get() = runCatching { LocalDate.parse(date.take(DATE_CHARS)) }.getOrNull()

    private companion object {
        const val DATE_CHARS = 10
    }
}

/** What a period adds up to, summed from its days like the tiles of the Analytics page. */
data class WidgetSum(val views: Long, val likes: Long, val comments: Long, val subscribers: Long, val watchSeconds: Long) {
    /** Watch time over views (the web's `avgViewDuration`), 0 with no views. */
    val averageViewSeconds: Double get() = if (views > 0) watchSeconds.toDouble() / views else 0.0

    companion object {
        fun of(days: List<WidgetDay>) = WidgetSum(
            days.sumOf { it.views },
            days.sumOf { it.likes },
            days.sumOf { it.comments },
            days.sumOf { it.subscribers },
            days.sumOf { it.watchSeconds }
        )
    }
}

/**
 * A channel's days and totals. The days reach back twice the longest period asked for, so every period and the one before
 * it are in them.
 */
@Serializable
data class ChannelDays(
    val days: List<WidgetDay> = emptyList(),
    /** Since the channel began. */
    val totalViews: Long = 0,
    val totalSubscribers: Long = 0,
    val totalVideos: Long = 0,
    /** When the server last counted the views, where it says so (epoch ms). */
    val countedAt: Long? = null
) {
    /** The last [count] days. */
    fun last(count: Int): List<WidgetDay> = days.takeLast(count)

    /** The [count] days before the last [count]; null when they are not all here, so nothing is compared with half a period. */
    fun before(
        count: Int
    ): List<WidgetDay>? = days.takeIf { it.size >= 2 * count }?.let { it.subList(it.size - 2 * count, it.size - count) }

    /** These days with the days of [newer] in place of their own, no longer than [keep]. */
    fun mergedWith(newer: ChannelDays, keep: Int): ChannelDays {
        val byDate = (days + newer.days).associateBy { it.date }
        return newer.copy(days = byDate.values.sortedBy { it.date }.takeLast(keep), totalViews = maxOf(totalViews, newer.totalViews))
    }
}

/**
 * A video of a list. A private one has neither title nor picture here: the home screen is not the place for them. So is one
 * that nobody said is public.
 */
@Serializable
data class WidgetVideo(
    val id: String,
    val title: String = "",
    val titleLocalized: Map<String, String> = emptyMap(),
    val thumbnailUrl: String? = null,
    val isPublic: Boolean = false,
    val views: Long = 0,
    val averageViewSeconds: Double = 0.0
) {
    fun localizedTitle(language: String): String = titleLocalized[language]?.takeIf { it.isNotBlank() } ?: title
}

/** Views by where they came from. [total] is what the shares are of. */
@Serializable
data class WidgetAudience(
    val total: Long = 0,
    val sources: Map<String, Long> = emptyMap(),
    val countries: Map<String, Long> = emptyMap(),
    val devices: Map<String, Long> = emptyMap()
) {
    /** One line of a list: a server key, its views and its share of all views. */
    data class Row(val key: String, val views: Long, val share: Double)

    /** Sources by views, "unknown" ("Not shared") always last. */
    fun sourceRows(): List<Row> = rows(sources.entries.sortedWith(compareBy({ it.key == UNKNOWN }, { -it.value }, { it.key })))

    fun deviceRows(): List<Row> = folded(devices)

    /** The [limit] countries with the most views, the rest together as [OTHER]. */
    fun countryRows(limit: Int): List<Row> = folded(countries, limit)

    /** [counts] of the same views, most first; past [limit] together with the server's own [OTHER]. */
    fun folded(counts: Map<String, Long>, limit: Int = Int.MAX_VALUE): List<Row> {
        val named = counts.entries.filter { it.key != OTHER && it.value > 0 }.sortedWith(compareBy({ -it.value }, { it.key }))
        val rest = named.drop(limit).sumOf { it.value } + (counts[OTHER] ?: 0).coerceAtLeast(0)
        return rows(named.take(limit)) + if (rest > 0) listOfNotNull(row(OTHER, rest)) else emptyList()
    }

    private fun rows(entries: List<Map.Entry<String, Long>>): List<Row> = entries.filter {
        it.value > 0
    }.mapNotNull { row(it.key, it.value) }

    private fun row(key: String, views: Long): Row? = if (total > 0) Row(key, views, views.toDouble() / total) else null

    companion object {
        const val OTHER = "other"
        const val UNKNOWN = "unknown"
    }
}

/** The newest public video and how it does. [video] is null when the channel has none. */
@Serializable
data class WidgetLatest(
    val video: WidgetVideo? = null,
    /** ISO 8601. */
    val publishedAt: String? = null,
    /** Since it was published. */
    val views: Long = 0,
    val likes: Long = 0,
    val comments: Long = 0,
    /** Views a day, at most [DAYS] days, from the day it was published when that is one of them. */
    val days: List<WidgetDay> = emptyList(),
    /** Of [days]. */
    val watchSeconds: Long = 0,
    val averageViewSeconds: Double = 0.0
) {
    companion object {
        const val DAYS = 28
    }
}

/** A stream. A private one has no title here, nor one that nobody said is public. */
@Serializable
data class WidgetStream(
    val id: String,
    val title: String = "",
    val isPrivate: Boolean = true,
    /** ISO 8601. */
    val startsAt: String? = null,
    val startedAt: String? = null,
    /** Watching now; null when the server does not count them. */
    val viewers: Long? = null
)

/** What is on air, else what is next. Both null: nothing is. */
@Serializable
data class WidgetLive(val onAir: WidgetStream? = null, val next: WidgetStream? = null)

/** Why a part has no new numbers. */
@Serializable
enum class WidgetProblem {
    /** The device has no connection. */
    OFFLINE,

    /** The server could not answer. */
    FAILED,

    /** The person's role does not include it, or the channel does not have it. */
    NO_ACCESS
}

/** One part of a channel's snapshot: the last value read, when that was, and what went wrong since. */
@Serializable
data class WidgetPart<T>(
    val value: T? = null,
    /** When [value] was read, or refused (epoch ms). */
    val at: Long = 0,
    val problem: WidgetProblem? = null
) {
    /** The value stays with its time; a part the person may not see is emptied at once. */
    fun failed(why: WidgetProblem, now: Long): WidgetPart<T> =
        if (why == WidgetProblem.NO_ACCESS) WidgetPart(at = now, problem = why) else copy(problem = why)
}

/** Everything the widgets of one channel show. */
@Serializable
data class ChannelSnapshot(
    val numbers: WidgetPart<ChannelDays> = WidgetPart(),
    /** When [numbers] was last read whole, not only its last days. */
    val wholeAt: Long = 0,
    /** The zone the days of [numbers] are of. */
    val zone: String? = null,
    /** By [WidgetPeriod.days]. */
    val top: Map<Int, WidgetPart<List<WidgetVideo>>> = emptyMap(),
    val audience: Map<Int, WidgetPart<WidgetAudience>> = emptyMap(),
    val latest: WidgetPart<WidgetLatest> = WidgetPart(),
    val live: WidgetPart<WidgetLive> = WidgetPart(),
    /** Failed rounds in a row, and when the next one may be (epoch ms). */
    val failures: Int = 0,
    val notBefore: Long = 0
)

/** Whether there is anyone whose numbers can show. */
@Serializable
enum class WidgetSession {
    SIGNED_OUT,

    /** Signed in before, and has to sign in again. */
    EXPIRED,
    SIGNED_IN
}

/**
 * What the widgets draw from: numbers, channel names and public titles. It holds no token, no e-mail and no account id;
 * [owner] is a salted mark that only tells whether the saved numbers are of the account that is open now.
 */
@Serializable
data class WidgetSnapshot(
    val version: Int = VERSION,
    val session: WidgetSession = WidgetSession.SIGNED_OUT,
    val owner: String? = null,
    /** The channels of the account; null until they have been read. */
    val channels: List<WidgetChannel>? = null,
    val channelsAt: Long = 0,
    val channelsProblem: WidgetProblem? = null,
    /** The channel open in Studio. */
    val openChannelId: String? = null,
    val byChannel: Map<String, ChannelSnapshot> = emptyMap()
) {
    /** The channel a widget shows: its own, or the one open in Studio (the only one, when there is one). */
    fun channelFor(chosen: String?): WidgetChannel? {
        val all = channels ?: return null
        if (chosen != null) return all.firstOrNull { it.id == chosen }
        return all.firstOrNull { it.id == openChannelId } ?: all.firstOrNull()
    }

    companion object {
        const val VERSION = 1
    }
}
