package net.alummahnow.core.bridge.admin

import java.time.Instant

// Everything the Admin app shows besides the video review: figures from admin-api `GET /api/widgets/summary`, the queues
// a person decides, what failed, people and channels. The Apple Admin app has the same shapes
// (AlUmmahNowApple `AUNCoreBridge/Admin/AdminBoard.swift`).

/** A count each day, oldest first; the last day has only begun. */
data class AdminDays(val counts: List<Double>) {
    val today: Double get() = counts.lastOrNull() ?: 0.0

    fun last(days: Int) = AdminDays(counts.takeLast(days))

    val total: Double get() = counts.sum()

    /** The whole days of a period against as many before it, 0.12 for 12% more; null without days to compare with. */
    fun change(days: Int): Double? {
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
    val projected: Double,
    val budget: Double,
    val vendors: List<AdminShare>,
    val meters: List<AdminMeter> = emptyList()
) {
    val monthToDate: Double get() = days.total
}

data class AdminUsers(val total: Long, val joined: AdminDays, val creators: Long, val withoutTier: Long)

/** [sources], [landing] and [devices] are of the last 30 days. */
data class AdminVisits(
    val visits: AdminDays,
    val sources: List<AdminShare>,
    val landing: List<AdminShare> = emptyList(),
    val devices: List<AdminShare> = emptyList()
)

data class AdminTopVideo(val title: String, val views: Long, val change: Double?)

data class AdminViews(val views: AdminDays, val top: List<AdminTopVideo>)

data class AdminPlayback(
    val plays: AdminDays,
    val errors: AdminDays,
    val watchSeconds: Double,
    val startSeconds: Double,
    val startSecondsBefore: Double,
    /** Of the time watched, 0–1. */
    val buffering: Double,
    val neverStarted: Long
)

data class AdminContent(
    val videos: Long,
    val shorts: Long,
    val channels: Long,
    val added: AdminDays,
    val storageBytes: Long
)

data class AdminNewsletter(
    val total: Long,
    val english: Long,
    val arabic: Long,
    val joined: AdminDays,
    val lastSentAt: Instant?
)

enum class AdminHealth { OPERATIONAL, MAINTENANCE, DEGRADED, PARTIAL, MAJOR }

data class AdminSitePart(val name: String, val health: AdminHealth, val milliseconds: Long? = null)

data class AdminIncident(val title: String, val state: State, val startedAt: Instant) {
    enum class State { INVESTIGATING, IDENTIFIED, MONITORING, RESOLVED }
}

/** [days] are the last 90 days' uptime, oldest first; null was not measured. */
data class AdminSite(
    val parts: List<AdminSitePart>,
    val uptime: Double,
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
    val viewers: Long = 0,
    val peak: Long = 0,
    val endedAt: Instant? = null
)

data class AdminLive(val onAir: List<AdminStream>, val next: List<AdminStream>, val finished: List<AdminStream>) {
    val watching: Long get() = onAir.sumOf { it.viewers }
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
    val failedToday: Int,
    val pipelines: List<AdminPipeline> = emptyList()
)

/** What waits for a person, by kind. */
enum class AdminWaitingKind { APPEALS, KIDS, REPORTS, SIGNALS, ACCESS, APPROVALS, CONTACT, CATEGORIES, ERRORS, JOBS }

data class AdminWaiting(val kind: AdminWaitingKind, val count: Int, val oldest: Instant?, val overdue: Int = 0)

/** A section is null where the account may not see it or the server has nothing. */
data class AdminFigures(
    val asOf: Instant,
    val waiting: List<AdminWaiting>,
    val site: AdminSite? = null,
    val costs: AdminCosts? = null,
    val visits: AdminVisits? = null,
    val views: AdminViews? = null,
    val users: AdminUsers? = null,
    val playback: AdminPlayback? = null,
    val content: AdminContent? = null,
    val newsletter: AdminNewsletter? = null,
    val live: AdminLive? = null,
    val jobs: AdminJobs? = null
)

/** One thing a person decides, whichever queue of admin-api it is in. */
data class AdminDecision(
    val id: String,
    val kind: Kind,
    val title: String,
    /** The channel, the author or the person asking. */
    val by: String,
    val since: Instant,
    val reasons: List<Reason> = emptyList(),
    val evidence: List<Evidence> = emptyList(),
    val due: Instant? = null,
    val reports: Int = 0,
    /** How sure the check was, 0–1. */
    val score: Double? = null,
    /** What the decision would change: the tier asked for, the category suggested, the channel concerned. */
    val proposal: String? = null
) {
    enum class Kind { VIDEOS, APPEALS, KIDS, REPORTS, TEXT, ACCESS, APPROVALS, MESSAGES, CATEGORIES }

    enum class Reason { SCAM, SPAM, COPYRIGHT, IMPERSONATION, HARASSMENT, KIDS_SCARY, KIDS_UNSURE, KIDS_ADVERT, ACCOUNT, GENERAL }

    data class Evidence(val text: String, val by: String? = null, val seconds: Long? = null)
}

/** An automatic check and how it is set; [RECORDING][State.RECORDING] keeps results without acting on them. */
data class AdminCheck(val kind: Kind, val state: State) {
    enum class Kind { VIDEOS, KIDS, TEXT }

    enum class State { OFF, RECORDING, ON }
}

/** A reason things fail, with everything it stopped. */
data class AdminCause(
    val id: String,
    val title: String,
    val reason: String,
    val items: List<String>,
    val count: Int,
    val retryable: Int,
    val lastSeen: Instant,
    /** Where on the server it happened. */
    val part: String,
    val times: Int,
    val firstSeen: Instant
) {
    /** Some of it can be tried again, not all. */
    val isPartlyRetryable: Boolean get() = retryable in 1..<count
}

data class AdminJob(
    val id: String,
    val title: String,
    val state: State,
    val updatedAt: Instant,
    val pipeline: String,
    val channel: String? = null,
    val reason: String? = null,
    /** 0–1 while it runs. */
    val progress: Double? = null,
    val attempt: Int = 1,
    val attempts: Int = 3,
    val lines: List<Line> = emptyList()
) {
    enum class State { FAILED, RUNNING, QUEUED, WAITING }

    data class Line(val at: Instant, val text: String)
}

data class AdminPerson(
    val id: String,
    val name: String,
    val handle: String,
    val email: String,
    val joined: Instant,
    val tier: String,
    val banned: Boolean = false,
    val warnings: Int = 0,
    val videos: Int = 0,
    val comments: Int = 0,
    val channels: List<String> = emptyList()
)

data class AdminChannel(
    val id: String,
    val name: String,
    val handle: String,
    val subscribers: Long,
    val videos: Int,
    val ownerId: String,
    val views: Long,
    val created: Instant,
    val verified: Boolean = false,
    val suspended: Boolean = false,
    val openReports: Int = 0
)

class AdminBoard(
    val figures: AdminFigures,
    val decisions: List<AdminDecision>,
    val checks: List<AdminCheck>,
    val causes: List<AdminCause>,
    val jobs: List<AdminJob>,
    val people: List<AdminPerson>,
    val channels: List<AdminChannel>
)
