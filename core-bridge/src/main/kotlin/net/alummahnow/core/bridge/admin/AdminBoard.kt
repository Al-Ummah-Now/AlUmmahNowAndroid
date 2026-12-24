package net.alummahnow.core.bridge.admin

import java.time.Instant

// The figures of the Admin app: admin-api `GET /api/widgets/summary`, one state a section. The Apple Admin app has the same
// shapes (AlUmmahNowApple `AUNCoreBridge/Admin/AdminBoard.swift`).

/** A part of the figures: what the server gave, or why there is nothing. */
sealed interface AdminPart<out T> {
    data class Ok<T>(val it: T) : AdminPart<T>

    /** This account may not see it. */
    data object Forbidden : AdminPart<Nothing>

    /** The server has nothing yet, could not read it, or sent what this version cannot. */
    data object Unavailable : AdminPart<Nothing>

    val value: T? get() = (this as? Ok)?.it
}

/** A count each day, oldest first; the last day has only begun. */
data class AdminDays(
    val counts: List<Double>,
    /** The server's own comparisons by period, where it sends fewer days than one needs. */
    val changes: Map<Int, Double> = emptyMap()
) {
    val today: Double get() = counts.lastOrNull() ?: 0.0

    fun last(days: Int) = AdminDays(counts.takeLast(days), changes)

    val total: Double get() = counts.sum()

    /** The whole days of a period against as many before it, 0.12 for 12% more; null without days to compare with. */
    fun change(days: Int): Double? {
        changes[days]?.let { return it }
        val whole = counts.dropLast(1)
        if (whole.size < days * 2) return null
        val before = whole.dropLast(days).takeLast(days).sum()
        return if (before > 0) whole.takeLast(days).sum() / before - 1 else null
    }
}

/** A named share of a total: a source, a page, a vendor. */
data class AdminShare(val id: String, val amount: Double)

/** A line of the Cloudflare plan: `workers_requests`, `kv_writes`, as the server names it. */
data class AdminMeter(val id: String, val used: Double, val included: Double)

data class AdminCosts(
    val days: AdminDays,
    val monthToDate: Double,
    val projected: Double,
    /** Null while none is set. */
    val budget: Double?,
    val vendors: List<AdminShare>,
    val meters: List<AdminMeter> = emptyList()
) {
    val isOver: Boolean get() = budget != null && projected > budget
}

data class AdminUsers(val total: Long, val joined: AdminDays, val creators: Long?, val withoutTier: Long?)

/** [sources], [landing] and [devices] are of the period asked for. */
data class AdminVisits(
    val visits: AdminDays,
    val sources: List<AdminShare>,
    val landing: List<AdminShare> = emptyList(),
    val devices: List<AdminShare> = emptyList()
)

data class AdminTopVideo(val id: String, val title: String, val views: Long, val change: Double?)

data class AdminViews(val views: AdminDays, val top: List<AdminTopVideo>)

data class AdminPlayback(
    val plays: AdminDays,
    val errors: AdminDays,
    val watchSeconds: Double,
    /** From the press to the picture; null without plays. */
    val startSeconds: Double?,
    val startSecondsBefore: Double?,
    /** Of the time watched, 0–1. */
    val buffering: Double?,
    val neverStarted: Long
)

data class AdminContent(
    val videos: Long,
    val shorts: Long,
    val channels: Long,
    val added: AdminDays,
    /** Null for those who may not see it. */
    val storageBytes: Long?
)

data class AdminNewsletter(
    val total: Long,
    val english: Long,
    val arabic: Long,
    val joined: AdminDays,
    val lastSentAt: Instant?
)

enum class AdminHealth { OPERATIONAL, MAINTENANCE, DEGRADED, PARTIAL, MAJOR }

data class AdminSitePart(val id: String, val name: String, val health: AdminHealth, val milliseconds: Long? = null)

/** [status] is the server's: `investigating`, `identified`, `monitoring`. */
data class AdminIncident(val title: String, val status: String, val startedAt: Instant)

/** [days] are the last 90 days' uptime, oldest first; null was not measured. */
data class AdminSite(
    val parts: List<AdminSitePart>,
    val uptime: Double?,
    val days: List<Double?>,
    val incidents: List<AdminIncident> = emptyList()
) {
    val troubled: List<AdminSitePart> get() = parts.filter { it.health != AdminHealth.OPERATIONAL }
}

/** [title] is null for a stream that is not public. */
data class AdminStream(
    val id: String,
    val title: String?,
    val startedAt: Instant,
    /** Null where the server does not say. */
    val viewers: Long? = null,
    val peak: Long = 0,
    val endedAt: Instant? = null
)

/** [total] counts every stream on air; the server names only the first ones. */
data class AdminLive(
    val onAir: List<AdminStream>,
    val next: List<AdminStream>,
    val finished: List<AdminStream>,
    val total: Int = onAir.size
) {
    val watching: Long get() = onAir.sumOf { it.viewers ?: 0 }
}

/** A kind of work on the server: `media`, `captions`. */
data class AdminPipeline(val id: String, val running: Int, val queued: Int, val failed: Int)

data class AdminJobs(
    val running: Int,
    val queued: Int,
    val waiting: Int,
    val failed: Int,
    /** The last 24 hours, oldest first. */
    val doneByHour: List<Double>,
    val failedByHour: List<Double>,
    val pipelines: List<AdminPipeline> = emptyList()
)

/** What waits for a person, by kind. */
enum class AdminWaitingKind { REVIEWS, APPEALS, KIDS, REPORTS, SIGNALS, ACCESS, APPROVALS, CONTACT, CATEGORIES, ERRORS, JOBS }

data class AdminWaiting(
    val kind: AdminWaitingKind,
    val count: Int,
    val oldest: Instant?,
    val overdue: Int = 0,
    val hasMore: Boolean = false
)

/** Which figures a page or a widget is about; [wire] is the server's name for the section. */
enum class AdminFigure(val wire: String) {
    COSTS("costs"),
    VISITS("visits"),
    VIEWS("videos"),
    USERS("users"),
    PLAYBACK("playback"),
    CONTENT("content"),
    NEWSLETTER("newsletter")
}

data class AdminFigures(
    val asOf: Instant,
    val waiting: AdminPart<List<AdminWaiting>> = AdminPart.Unavailable,
    val site: AdminPart<AdminSite> = AdminPart.Unavailable,
    val costs: AdminPart<AdminCosts> = AdminPart.Unavailable,
    val visits: AdminPart<AdminVisits> = AdminPart.Unavailable,
    val views: AdminPart<AdminViews> = AdminPart.Unavailable,
    val users: AdminPart<AdminUsers> = AdminPart.Unavailable,
    val playback: AdminPart<AdminPlayback> = AdminPart.Unavailable,
    val content: AdminPart<AdminContent> = AdminPart.Unavailable,
    val newsletter: AdminPart<AdminNewsletter> = AdminPart.Unavailable,
    val live: AdminPart<AdminLive> = AdminPart.Unavailable,
    val jobs: AdminPart<AdminJobs> = AdminPart.Unavailable
)

/** The figures of the app and its widgets. [language] is `en` or `ar`: the server names parts and incidents in both. */
interface AdminFigureReading {
    /** What the first page shows: what waits, the site, costs, the last 30 days, live streams and jobs. */
    suspend fun overview(language: String): AdminFigures

    /** One kind of figures for 7, 30 or 90 days, with the days before to compare with; every other part is unavailable. */
    suspend fun figures(figure: AdminFigure, days: Int, language: String): AdminFigures
}
