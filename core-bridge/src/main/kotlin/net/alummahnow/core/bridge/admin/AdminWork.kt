package net.alummahnow.core.bridge.admin

import java.time.Instant

// What failed, the site's jobs, its users and channels, and what a member of staff is emailed about.

/** A reason things fail, with everything it stopped. */
data class AdminCause(
    val group: String,
    /** Null for items the site has not sorted yet. */
    val cause: String?,
    /** As the part that failed wrote them, in English; the strings know the usual ones. */
    val title: String,
    val reason: String?,
    /** Where on the server it happened: `web`, `processor`. */
    val app: String,
    /** What kind of work failed: `queue`, `email`. */
    val source: String,
    val items: List<Item>,
    val count: Int,
    val retryable: Int,
    val times: Int,
    val firstSeen: Instant,
    val lastSeen: Instant,
    /** Being tried again now. */
    val retrying: Int = 0
) {
    /** Something that stopped: its name, or what the server calls it; [kind] says what the name is of. */
    data class Item(val name: String, val kind: String? = null)

    /** Safe in a link. */
    val id: String get() = "$group-${cause ?: "none"}"

    /** Items with a Retry that are not being tried already. */
    val canRetry: Int get() = maxOf(0, retryable - retrying)

    /** Some of it can be tried again, not all. */
    val isPartlyRetryable: Boolean get() = canRetry in 1..<count
}

/** [total]: how many there are, listed or not. */
data class AdminCauseList(val causes: List<AdminCause>, val total: Int)

/** A job of the site's own machinery. */
data class AdminJob(
    val id: String,
    /** `media`, `captions`. */
    val pipeline: String,
    /** `transcode`, `channel.purge`. */
    val kind: String,
    /** What it works on; null when that has no name. */
    val title: String?,
    val channel: String?,
    val state: State,
    val updatedAt: Instant,
    val phase: String? = null,
    val reason: String? = null,
    /** 0 before the first try. */
    val attempt: Int = 1,
    val attempts: Int? = null,
    /** 0–1 while it runs. */
    val progress: Double? = null,
    val nextTry: Instant? = null,
    val lines: List<Line> = emptyList(),
    /** Which run and which state of it was read: an answer about an older one is refused. */
    val generation: Int = 0,
    val revision: Int = 0,
    /** What may be done to it; empty in lists. */
    val actions: Set<Action> = emptySet(),
    /** Why the action that fits its state is not there, a code. */
    val blocked: String? = null,
    val command: Command? = null
) {
    enum class State {
        FAILED,
        DLQ,
        RUNNING,
        CANCELLING,
        QUEUED,
        RETRYING,
        WAITING,
        SUCCEEDED,
        SKIPPED,
        CANCELLED;

        val hasFailed: Boolean get() = this == FAILED || this == DLQ
        val isOpen: Boolean get() = this in setOf(RUNNING, CANCELLING, QUEUED, RETRYING, WAITING)
    }

    /** A step of the log, as codes the strings have words for. */
    data class Line(val at: Instant, val code: String, val phase: String? = null, val reason: String? = null, val progress: Double? = null)

    enum class Action { RETRY, CANCEL }

    /** Retry or Stop as somebody asked for it: the site carries it out a moment later. */
    data class Command(val action: Action, val state: State, val reason: String? = null) {
        enum class State { QUEUED, RUNNING, DONE, REJECTED, FAILED }

        val isUnderWay: Boolean get() = state == State.QUEUED || state == State.RUNNING
    }

    companion object {
        private val ID = Regex("[A-Za-z0-9_.:@|-]{1,200}")

        /** `<source>:<its own ID>`, as the server checks them. An ID arrives from links too, and becomes a step of a path. */
        fun isValidId(id: String): Boolean = ID.matches(id) && id.any { it != '.' }
    }
}

/** What failed first, then what runs and waits. */
data class AdminJobList(val jobs: List<AdminJob>, val failed: Int, val hasMore: Boolean)

/** What failed, and the site's jobs. */
interface AdminWorkService {
    suspend fun causes(): AdminCauseList

    /** Asks for another try of everything the cause stopped; returns how many items will be tried. */
    suspend fun retry(cause: AdminCause): Int

    /** Marks everything the cause stopped as fixed. What fails again opens it again. */
    suspend fun close(cause: AdminCause)

    suspend fun jobs(): AdminJobList

    suspend fun job(id: String): AdminJob

    /** The site carries it out a moment later. Asked twice with one [key], it is one request. */
    suspend fun ask(action: AdminJob.Action, job: AdminJob, key: String): AdminJob.Command
}

data class AdminPerson(
    val id: String,
    val name: String,
    val handle: String?,
    val email: String?,
    val joined: Instant?,
    val tier: String?,
    val tierId: String? = null,
    val isBanned: Boolean = false,
    val warnings: Int = 0,
    /** Null in lists. */
    val whole: Whole? = null
) {
    data class Whole(
        val videos: Int = 0,
        val comments: Int = 0,
        val channels: List<AdminChannel> = emptyList(),
        val banReason: String? = null,
        /** The language they chose for emails; null when they never chose. */
        val emailLanguage: String? = null
    )
}

data class AdminChannel(
    val id: String,
    val name: String,
    val handle: String?,
    val subscribers: Long = 0,
    val views: Long = 0,
    val isVerified: Boolean = false,
    val isSuspended: Boolean = false,
    val isPrivate: Boolean = false,
    val openReports: Int = 0,
    val created: Instant? = null,
    /** Null in lists. */
    val videos: Int? = null,
    val owner: Owner? = null,
    val suspensionReason: String? = null
) {
    data class Owner(val id: String, val name: String, val email: String? = null)
}

/** [total]: how many there are, listed or not. */
data class AdminFound<out T>(val items: List<T>, val total: Int)

/** What can be done to a person or a channel from here. Deleting, moving and payments stay on the web. */
enum class AdminAccountAction {
    WARN,
    TIER,
    BAN,
    UNBAN,
    VERIFY,
    UNVERIFY,
    SUSPEND,
    RESTORE;

    enum class Need { NOTHING, ALWAYS, IF_WANTED }

    /** Whether words go with it. */
    val text: Need
        get() = when (this) {
            VERIFY, UNVERIFY -> Need.ALWAYS
            WARN, TIER, BAN, SUSPEND -> Need.IF_WANTED
            UNBAN, RESTORE -> Need.NOTHING
        }

    /** Whether one of several has to be chosen: a reason, a tier or a kind of label. */
    val isChosen: Boolean get() = this == WARN || this == TIER || this == VERIFY
}

/** Finds people and channels, and changes what the web admin changes on their pages. */
interface AdminPeopleService {
    /** The newest without a text to look for. */
    suspend fun people(text: String, language: String): AdminFound<AdminPerson>

    suspend fun channels(text: String, language: String): AdminFound<AdminChannel>

    suspend fun person(id: String, language: String): AdminPerson

    suspend fun channel(id: String, language: String): AdminChannel

    /** The site's tiers, lowest first. */
    suspend fun tiers(language: String): List<AdminChoice>

    /** [email] is the language a warning's email is written in. */
    suspend fun change(action: AdminAccountAction, id: String, choice: String?, text: String?, email: String): AdminOutcome
}

/**
 * What the site can email a member of staff about. The first ones share an email that goes out at most once an hour; the last two are
 * emails of their own.
 */
enum class AdminAlert(val wire: String, val isHourly: Boolean = true) {
    ERRORS("errors"),
    CONTACT("contact"),
    REPORTS("reports"),
    APPROVALS("approvals"),
    TIERS("tiers"),
    COSTS("costs"),
    COST_DIGEST("digest", isHourly = false),
    COST_CAPACITY("capacity", isHourly = false)
}

/** What the site can alert a member of staff about in this app, on every device of theirs that takes alerts. */
enum class AdminPushAlert(val wire: String) {
    REVIEW_WAITING("review_waiting"),
    REVIEW_DECIDED("review_decided"),
    OVERDUE_REPORTS("overdue_reports"),
    SITE_DOWN("site_down"),
    COSTS("costs"),
    APPROVALS("approvals")
}

/** Those the server offers this account, and whether each is on. */
data class AdminAlerts(val emails: Map<AdminAlert, Boolean>, val pushes: Map<AdminPushAlert, Boolean>)

interface AdminAlertService {
    /** [reviewsOnly]: for someone who only reviews, whose switches are the review queue's own. */
    suspend fun alerts(reviewsOnly: Boolean): AdminAlerts

    /** Returns once the server has it; [language] is the one the emails come in. */
    suspend fun set(alert: AdminAlert, on: Boolean, language: String)

    /** Returns once the server has it. */
    suspend fun set(alert: AdminPushAlert, on: Boolean, reviewsOnly: Boolean)
}
