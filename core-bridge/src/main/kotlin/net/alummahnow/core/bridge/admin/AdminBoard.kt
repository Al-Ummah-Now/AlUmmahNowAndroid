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

data class AdminCosts(
    val days: AdminDays,
    val projected: Double,
    val budget: Double,
    val vendors: List<AdminShare>
) {
    val monthToDate: Double get() = days.total
}

data class AdminTopVideo(val title: String, val views: Long, val change: Double?)

enum class AdminHealth { OPERATIONAL, MAINTENANCE, DEGRADED, PARTIAL, MAJOR }

data class AdminSitePart(val name: String, val health: AdminHealth)

/** [days] are the last 90 days' uptime, oldest first; null was not measured. */
data class AdminSite(val parts: List<AdminSitePart>, val uptime: Double, val days: List<Double?>)

data class AdminJobs(
    val running: Int,
    val queued: Int,
    val waiting: Int,
    val failed: Int,
    /** The last 24 hours, oldest first. */
    val doneByHour: List<Double>,
    val failedToday: Int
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
    val visits: AdminDays? = null,
    val sources: List<AdminShare> = emptyList(),
    val views: AdminDays? = null,
    val topVideos: List<AdminTopVideo> = emptyList(),
    val newUsers: AdminDays? = null,
    val totalUsers: Long = 0,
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
    val lastSeen: Instant
)

data class AdminJob(
    val id: String,
    val title: String,
    val state: State,
    val updatedAt: Instant,
    val reason: String? = null,
    /** 0–1 while it runs. */
    val progress: Double? = null
) {
    enum class State { FAILED, RUNNING, QUEUED, WAITING }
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
    val verified: Boolean = false,
    val suspended: Boolean = false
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
