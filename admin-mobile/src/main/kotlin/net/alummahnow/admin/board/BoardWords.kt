package net.alummahnow.admin.board

import android.content.res.Resources
import java.time.ZoneId
import net.alummahnow.admin.R
import net.alummahnow.admin.ui.Labels
import net.alummahnow.core.bridge.admin.AdminCause
import net.alummahnow.core.bridge.admin.AdminDecision
import net.alummahnow.core.bridge.admin.AdminDecision.Kind
import net.alummahnow.core.bridge.admin.AdminDecision.Value
import net.alummahnow.core.bridge.admin.AdminJob
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.displayLocale

/** The words of a code; null when this app has none. */
internal fun Resources.known(group: BoardCodes, code: String): String? = group.name(code)?.let(::getString)

/** The words of a code; one this app does not know yet is shown as words. */
internal fun Resources.word(group: BoardCodes, code: String): String =
    known(group, code) ?: code.substringAfterLast('.').replace('_', ' ')

internal fun Resources.count(number: Int): String = AunFormat.number(number.toLong(), displayLocale())

internal fun Resources.counted(plural: Int, number: Int): String = aunPlural(plural, number, count(number))

/** Where visits came from; [brand] is whose own sites one of them is. */
internal fun Resources.sourceName(id: String, brand: String): String = when (id) {
    "search" -> getString(R.string.board_source_search)
    "social" -> getString(R.string.board_source_social)
    "direct" -> getString(R.string.board_source_direct)
    "platform" -> aunString(R.string.board_source_platform, brand)
    "ai" -> getString(R.string.board_source_ai)
    else -> getString(R.string.board_source_site)
}

private fun Resources.meta(vararg parts: String?): String = AunFormat.joinMeta(parts.toList(), displayLocale())

/** What to call it: its title, or what it is when it has none or may not be shown. */
internal fun AdminDecision.name(res: Resources): String = when {
    isWithheld -> res.getString(R.string.board_item_withheld)
    title.isEmpty() -> res.getString(R.string.board_item_nameless)
    else -> title
}

/** What it is, whose, and where. */
internal fun AdminDecision.about(res: Resources): String {
    val person = by.takeIf { it.isNotEmpty() }?.let { if (kind == Kind.APPROVALS) res.aunString(R.string.board_asked_by, it) else it }
    return res.meta(what?.let { res.word(BoardCodes.ITEM, it) }, person, place?.takeIf { it != by }, proposal)
}

/** `<group>.<code>`; the video check's categories have their names from the review page. */
internal fun Resources.reason(reason: String): String {
    val category = reason.removePrefix("videos.")
    if (category == reason) return word(BoardCodes.WHY, reason)
    return Labels.categoryName(category)?.let(::getString) ?: category.replace('_', ' ')
}

internal fun Value.text(res: Resources): String {
    val locale = res.displayLocale()
    return when (this) {
        Value.None -> res.getString(R.string.board_change_nothing)
        is Value.Text -> text
        is Value.Number -> AunFormat.number(number, locale)
        is Value.Percent -> AunFormat.percent(share, locale)
        is Value.Money -> AunFormat.money(amount.toDouble(), currency, locale)
        is Value.Flag -> res.getString(if (on) R.string.board_change_yes else R.string.board_change_no)
        // In Arabic the short form is digits only; the long one names the month.
        is Value.Date -> at.atZone(ZoneId.systemDefault()).let {
            if (AunFormat.isArabic(locale)) AunFormat.exactDateTime(it, locale) else AunFormat.dateTime(it, locale)
        }
        Value.Secret -> res.getString(R.string.board_change_secret)
    }
}

// The site keeps its errors in English: a title for each kind and the words of whatever failed. The usual ones read in the reader's
// language here, as on the web admin; any other is shown as it was written.

private val Resources.isEnglish: Boolean get() = displayLocale().language != "ar"

internal fun AdminCause.name(res: Resources): String =
    if (res.isEnglish) title else res.known(BoardCodes.CAUSE_TITLE, code(title)) ?: res.named(title) ?: title

/** A title with a name in it, "Social post to Telegram failed", if it is one of the usual ones. */
private fun Resources.named(title: String): String? {
    val (match, key) = TITLES.firstNotNullOfOrNull { (pattern, key) -> pattern.find(title)?.let { it to key } } ?: return null
    val words = BoardCodes.CAUSE_TITLE.name(key) ?: return null
    return match.groupValues.getOrNull(1)?.let { aunString(words, it) } ?: getString(words)
}

internal fun AdminCause.why(res: Resources): String {
    val words = reason
    // English readers get the site's own words: they say more. Some are in the reader's language already.
    if (words != null && (res.isEnglish || words.any { it in '\u0600'..'\u06FF' })) return words
    val shape = words?.let { text -> SHAPES.firstOrNull { it.first.containsMatchIn(text) }?.second }
    return shape?.let { res.known(BoardCodes.CAUSE_REASON, it) }
        ?: res.known(BoardCodes.CAUSE_SOURCE, code(source)) ?: res.getString(R.string.board_cause_source_other)
}

/** "5 items stopped · 3 can be tried again": the second part only when it is not all of them. */
internal fun AdminCause.stopped(res: Resources): String = res.meta(
    res.counted(R.plurals.board_cause_items, count),
    if (isPartlyRetryable) res.counted(R.plurals.board_cause_some, canRetry) else null,
    if (retrying > 0) res.counted(R.plurals.board_cause_retrying, retrying) else null
)

/** "Retry all 5", or "Retry 3" when only those can be. */
internal fun AdminCause.retryTitle(res: Resources): String =
    res.counted(if (isPartlyRetryable) R.plurals.board_cause_retry_some else R.plurals.board_cause_retry, canRetry)

/** "R2 transcode failed (Bunny unaffected)" becomes `r2_transcode_failed_bunny_unaffected`. */
internal fun code(title: String): String =
    title.lowercase().replace("'", "").replace("’", "").split(NOT_PLAIN).filter { it.isNotEmpty() }.joinToString("_")

private val NOT_PLAIN = Regex("[^a-z0-9]+")

/** Titles with a name or a number in them. */
private val TITLES = listOf(
    "^Queue message dead-lettered" to "queue_message_dead_lettered",
    "^Social post to (.+) failed" to "social_post_failed",
    "^Account event failed" to "account_event_failed",
    "^Admin job failed" to "admin_job_failed",
    "^YouTube import step failed" to "youtube_import_step_failed",
    "^R2 transcode was stuck" to "r2_transcode_was_stuck",
    "^Free allowance projected to run out: (.+)$" to "allowance_projected",
    "^Free allowance .+ used: (.+)$" to "allowance_used",
    "^Capacity: (.+) over threshold$" to "capacity",
    "^Ops: (.+) over threshold$" to "ops",
    "^Status: (.+) is down$" to "status_down",
    "^Status: (.+) has a partial outage$" to "status_partial",
    "^(.+) is failing$" to "provider_failing"
).map { Regex(it.first) to it.second }

private val SHAPES = listOf(
    "^Audio extraction failed" to "audio",
    "no speech" to "no_speech",
    "transcri(be|ption)" to "transcription",
    "translat" to "translation",
    "budget" to "budget",
    "\\b429\\b|rate.?limit|too many requests" to "rate_limited",
    "timed? ?out|timeout|deadline exceeded" to "timeout",
    "\\b404\\b|not found|no longer exists|was deleted" to "not_found",
    "dead-letter queue after" to "dead_lettered",
    "(^|[\\s:(])[45]\\d\\d($|[\\s:).,])" to "service"
).map { Regex(it.first, RegexOption.IGNORE_CASE) to it.second }

internal fun AdminJob.kindName(res: Resources): String = res.word(BoardCodes.JOB_KIND, code(kind))

/** What it works on, or what it is when that has no name. */
internal fun AdminJob.name(res: Resources): String = title ?: kindName(res)

/** The code itself for one this app does not know: never hidden, never guessed. */
internal fun Resources.jobReason(code: String): String =
    known(BoardCodes.JOB_REASON, code) ?: aunString(R.string.board_job_reason_other, code)

/** The step it is at, for one that moves, if this app has words for it. */
private val AdminJob.step: Int?
    get() = phase?.takeIf { state == AdminJob.State.RUNNING || state == AdminJob.State.WAITING }?.let(BoardCodes.JOB_PHASE::name)

internal val AdminJob.hasWhy: Boolean get() = reason != null || step != null

/** Why it is where it is: the reason, else the step it is at. */
internal fun AdminJob.why(res: Resources): String? = reason?.let(res::jobReason) ?: step?.let(res::getString)

internal fun AdminJob.about(res: Resources): String =
    res.meta(if (title == null) res.word(BoardCodes.PIPELINE, pipeline) else kindName(res), why(res) ?: channel)

internal fun AdminJob.Line.text(res: Resources): String {
    val event = res.word(BoardCodes.JOB_EVENT, code)
    val more = reason?.let(res::jobReason)
        ?: phase?.let { res.known(BoardCodes.JOB_PHASE, it) }
        ?: progress?.let { AunFormat.percent(it, res.displayLocale()) }
    return if (more == null || more == event) event else res.aunString(R.string.board_job_event_with, event, more)
}

/** What came of the last thing asked for; null once it is done. */
internal fun AdminJob.Command.outcome(res: Resources): String? {
    val retries = action == AdminJob.Action.RETRY
    return when (state) {
        AdminJob.Command.State.QUEUED, AdminJob.Command.State.RUNNING ->
            res.getString(if (retries) R.string.board_job_asked_retry else R.string.board_job_asked_cancel)
        AdminJob.Command.State.REJECTED -> res.aunString(
            if (retries) R.string.board_job_rejected_retry else R.string.board_job_rejected_cancel,
            res.jobReason(reason ?: "unknown")
        )
        AdminJob.Command.State.FAILED -> res.getString(if (retries) R.string.board_job_lost_retry else R.string.board_job_lost_cancel)
        AdminJob.Command.State.DONE -> null
    }
}
