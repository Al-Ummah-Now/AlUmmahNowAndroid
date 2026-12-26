package net.alummahnow.core.bridge.admin

import java.math.BigDecimal
import java.time.Instant

/** What a person can decide. */
enum class AdminAnswer {
    SUITABLE,
    NOT_SUITABLE,
    TAKE_DOWN,
    LEAVE_UP,
    HIDE,
    PUT_BACK,
    KEEP_HIDDEN,
    AGREE,
    APPROVE,
    DECLINE,
    REPLY,
    CLOSE,
    ACCEPT,
    CHOOSE_OTHER,
    CHECK_AGAIN,
    WARN,
    BAN,
    DELETE,
    SPAM,

    /** The emails about a message that failed, once more. */
    SEND_AGAIN;

    /** What must be given with it. */
    enum class Needs { NOTHING, CHOICE, TEXT, TEXT_OR_NOTHING }
}

/** One of several values to choose from, with its name in the reader's language. */
data class AdminChoice(val id: String, val name: String)

/** One thing a person decides, whichever queue of admin-api it is in. */
data class AdminDecision(
    val kind: Kind,
    /** The server's own ID; a report's is its item's, `<type>-<id>`. */
    val ref: String,
    /** Empty when the server has none. */
    val title: String,
    /** What it is, a code: `video`, `comment`. */
    val what: String? = null,
    /** The channel, the author or the person asking; empty when nobody is known. */
    val by: String = "",
    /** Where a comment or a message was written. */
    val place: String? = null,
    /** `<group>.<code>`: `reports.spam`. */
    val reasons: List<String> = emptyList(),
    val evidence: List<Evidence> = emptyList(),
    /** What an approval would change, line by line. */
    val changes: List<Change> = emptyList(),
    /** Null only when the server gave no date that can be read. */
    val since: Instant? = null,
    val due: Instant? = null,
    /** How many people reported it, 0 where that says nothing. */
    val reports: Int = 0,
    /** How sure the check was, 0–1. */
    val score: Double? = null,
    /** What the decision would change: the tier asked for or the category suggested. */
    val proposal: String? = null,
    /** Taken down for child safety, and this account may not see what it is. */
    val isWithheld: Boolean = false,
    /** Sent to child safety: its picture and its video are shown to nobody here. */
    val isHeld: Boolean = false,
    /** The video a person watches before deciding; null where there is none to watch. */
    val videoId: String? = null,
    /** The two answers most items get, yes then no. */
    val answers: List<AdminAnswer> = emptyList(),
    /** The rest, behind the More button. */
    val moreAnswers: List<AdminAnswer> = emptyList(),
    val choices: List<AdminChoice> = emptyList(),
    /** Why this account has no answer, a code: `senior`, `decided`. */
    val closed: String? = null,
    /** What was looked at, for the server to refuse an answer about something that has changed since. */
    val seen: String? = null,
    /** An email about it failed for good. */
    val isUnsent: Boolean = false,
    /** Which ones; known with the whole item only. */
    val unsent: List<Unsent> = emptyList(),
    val picture: String? = null,
    /** Its page on the site: a path after the language, like `video/<id>`. */
    val sitePath: String? = null
) {
    enum class Kind { VIDEOS, APPEALS, KIDS, REPORTS, TEXT, ACCESS, APPROVALS, MESSAGES, CATEGORIES }

    /**
     * A line of what the check or the person said, and where in the video it was; without [by] it is the item's own words. A moment that
     * nothing was said at has no [text], only its [reason], a code like those of the item.
     */
    data class Evidence(
        val text: String,
        val by: String? = null,
        val seconds: Long? = null,
        val reason: String? = null,
        /** The words of it that the check marked. */
        val quote: String? = null,
        /** The check's own sentence about it. */
        val said: String? = null,
        /** It was found in this text, and the one there now is another. */
        val isEarlier: Boolean = false,
        /** The text there now, beside an earlier one. */
        val isNow: Boolean = false
    )

    /** An email that failed; a reply is a [note] of its message. */
    data class Unsent(val email: Email, val note: String? = null) {
        /** The reply, the automatic confirmation to the sender, and the alert to the team. */
        enum class Email { REPLY, ACK, NOTIFY }
    }

    data class Change(val name: String, val before: Value, val after: Value)

    sealed interface Value {
        data object None : Value

        data class Text(val text: String) : Value

        data class Number(val number: Double) : Value

        /** Of 1: 0.25 is 25%. */
        data class Percent(val share: Double) : Value

        data class Money(val amount: BigDecimal, val currency: String) : Value

        data class Flag(val on: Boolean) : Value

        data class Date(val at: Instant) : Value

        /** A secret: only that it is there or was replaced. */
        data object Secret : Value
    }

    /** `<kind>-<ref>`, so that a link or an alert can name one thing. */
    val id: String get() = "${kind.name.lowercase()}-$ref"

    fun isLate(now: Instant): Boolean = due?.isBefore(now) == true

    /** What this answer needs with it on this kind of item. */
    fun needs(answer: AdminAnswer): AdminAnswer.Needs = when (answer) {
        AdminAnswer.CHOOSE_OTHER -> AdminAnswer.Needs.CHOICE
        AdminAnswer.REPLY -> AdminAnswer.Needs.TEXT
        // A person asking for approval is told why not; one asking to publish may be.
        AdminAnswer.DECLINE -> if (kind == Kind.APPROVALS) AdminAnswer.Needs.TEXT else AdminAnswer.Needs.TEXT_OR_NOTHING
        else -> AdminAnswer.Needs.NOTHING
    }

    companion object {
        private val PLAIN = Regex("[A-Za-z0-9_-]{1,200}")

        /** The kind and the server's ID in an ID that came from a link or an alert; null for anything but plain IDs. */
        fun parse(id: String): Pair<Kind, String>? {
            val kind = Kind.entries.firstOrNull { it.name.lowercase() == id.substringBefore('-', "") } ?: return null
            return id.substringAfter('-').takeIf(PLAIN::matches)?.let { kind to it }
        }
    }
}

/** What waits of one kind. [total] is more than [items] when the server has further pages, null when it did not count them. */
data class AdminDecisionList(val items: List<AdminDecision>, val total: Int?) {
    val hasMore: Boolean get() = total == null || total > items.size
}

/** What became of an answer the server took: done, or the site's rules want a second person for it. */
enum class AdminOutcome { DONE, SENT_FOR_APPROVAL }

/** The server's own reason for not taking an answer. */
class AdminRefusal(val code: String) : Exception("refused: $code") {
    /** The item is no longer as it was shown, so it must be read again. */
    val itemHasChanged: Boolean get() = code in CHANGED

    companion object {
        private val CHANGED = setOf(
            "conflict", "already_closed", "already_decided", "kids_changed_since", "request_closed", "version_conflict",
            "tier_request_not_pending", "job_changed", "job_in_progress", "not_banned", "tier_not_found", "reply_not_sent"
        )
        val KNOWN: Set<String> = CHANGED + setOf(
            "different_reviewer", "kids_age_restricted", "kids_kids_category", "kids_not_marked", "kids_still_kids",
            "change_pending", "approval_not_allowed", "request_stale", "unsupported", "passkey_required",
            "job_action_unsupported", "job_runs_to_end", "job_pipeline_off", "job_actions_off", "jobs_not_ready",
            "rate_limited", "nothing_to_retry", "super_admin_tier", "no_email"
        )
    }
}

/** The queues a person decides. */
interface AdminDecisionService {
    suspend fun list(kind: AdminDecision.Kind, language: String): AdminDecisionList

    /** One item with all it takes to decide it. */
    suspend fun detail(kind: AdminDecision.Kind, ref: String, language: String): AdminDecision

    /** Where to watch the item's video now: its copies in the order to try them, none when it has nothing to play. Never kept. */
    suspend fun video(item: AdminDecision): List<String>

    /** Returns once the server has taken the answer. [text] is a reply or a reason, [choice] one of the item's choices. */
    suspend fun decide(item: AdminDecision, answer: AdminAnswer, text: String?, choice: String?): AdminOutcome
}

/** An automatic check and how it is set; [RECORDING][State.RECORDING] keeps results without acting on them. */
data class AdminCheck(
    val kind: Kind,
    val state: State,
    /** False where this environment never runs it, whatever the setting says. */
    val isAllowedHere: Boolean = true,
    /** What it can be set to. */
    val states: List<State> = if (kind == Kind.VIDEOS) State.entries else listOf(State.OFF, State.ON)
) {
    enum class Kind { VIDEOS, KIDS, TEXT }

    /** [NARROW] acts on nudity only. */
    enum class State { OFF, RECORDING, NARROW, ON }
}

/** The site's automatic checks. */
interface AdminCheckService {
    /** Those this account may read. */
    suspend fun checks(): List<AdminCheck>

    /** Sets one for the whole site and gives it back as the server has it now. */
    suspend fun set(kind: AdminCheck.Kind, state: AdminCheck.State): AdminCheck
}
