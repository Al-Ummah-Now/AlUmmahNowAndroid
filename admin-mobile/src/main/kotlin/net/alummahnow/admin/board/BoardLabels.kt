package net.alummahnow.admin.board

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.ChildCare
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.HowToReg
import androidx.compose.material.icons.outlined.Mail
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.QueryStats
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.ui.graphics.vector.ImageVector
import net.alummahnow.admin.R
import net.alummahnow.core.bridge.admin.AdminAccountAction
import net.alummahnow.core.bridge.admin.AdminAlert
import net.alummahnow.core.bridge.admin.AdminAnswer
import net.alummahnow.core.bridge.admin.AdminCheck
import net.alummahnow.core.bridge.admin.AdminDecision.Kind
import net.alummahnow.core.bridge.admin.AdminDecision.Unsent
import net.alummahnow.core.bridge.admin.AdminFigure
import net.alummahnow.core.bridge.admin.AdminHealth
import net.alummahnow.core.bridge.admin.AdminJob
import net.alummahnow.core.bridge.admin.AdminPushAlert
import net.alummahnow.core.bridge.admin.AdminWaitingKind

internal val BoardSection.label: Int
    @StringRes get() = when (this) {
        BoardSection.OVERVIEW -> R.string.board_section_overview
        BoardSection.DECISIONS -> R.string.board_section_decisions
        BoardSection.ERRORS -> R.string.board_section_errors
        BoardSection.PEOPLE -> R.string.board_section_people
        BoardSection.FIGURES -> R.string.board_section_figures
    }

internal val BoardSection.icon: ImageVector
    get() = when (this) {
        BoardSection.OVERVIEW -> Icons.Outlined.Dashboard
        BoardSection.DECISIONS -> Icons.Outlined.TaskAlt
        BoardSection.ERRORS -> Icons.Outlined.Build
        BoardSection.PEOPLE -> Icons.Outlined.Group
        BoardSection.FIGURES -> Icons.Outlined.QueryStats
    }

internal val AdminFigure.label: Int
    @StringRes get() = when (this) {
        AdminFigure.COSTS -> R.string.board_figure_costs
        AdminFigure.VISITS -> R.string.board_figure_visits
        AdminFigure.VIEWS -> R.string.board_figure_views
        AdminFigure.USERS -> R.string.board_figure_users
        AdminFigure.PLAYBACK -> R.string.board_figure_playback
        AdminFigure.CONTENT -> R.string.board_figure_content
        AdminFigure.NEWSLETTER -> R.string.board_figure_newsletter
    }

internal val AdminFigure.icon: ImageVector
    get() = when (this) {
        AdminFigure.COSTS -> Icons.Outlined.CreditCard
        AdminFigure.VISITS -> Icons.Outlined.Public
        AdminFigure.VIEWS -> Icons.Outlined.PlayCircle
        AdminFigure.USERS -> Icons.Outlined.PersonAdd
        AdminFigure.PLAYBACK -> Icons.Outlined.GraphicEq
        AdminFigure.CONTENT -> Icons.Outlined.VideoLibrary
        AdminFigure.NEWSLETTER -> Icons.Outlined.Mail
    }

internal val Kind.label: Int
    @StringRes get() = when (this) {
        Kind.VIDEOS -> R.string.board_kind_videos
        Kind.APPEALS -> R.string.board_kind_appeals
        Kind.KIDS -> R.string.board_kind_kids
        Kind.REPORTS -> R.string.board_kind_reports
        Kind.TEXT -> R.string.board_kind_text
        Kind.ACCESS -> R.string.board_kind_access
        Kind.APPROVALS -> R.string.board_kind_approvals
        Kind.MESSAGES -> R.string.board_kind_messages
        Kind.CATEGORIES -> R.string.board_kind_categories
    }

internal val Kind.icon: ImageVector
    get() = when (this) {
        Kind.VIDEOS -> Icons.Outlined.PlayCircle
        Kind.APPEALS -> Icons.Outlined.Gavel
        Kind.KIDS -> Icons.Outlined.ChildCare
        Kind.REPORTS -> Icons.Outlined.Flag
        Kind.TEXT -> Icons.AutoMirrored.Outlined.Chat
        Kind.ACCESS -> Icons.Outlined.PersonAdd
        Kind.APPROVALS -> Icons.Outlined.HowToReg
        Kind.MESSAGES -> Icons.Outlined.Mail
        Kind.CATEGORIES -> Icons.AutoMirrored.Outlined.Label
    }

/** What stands over the item's own words. */
internal val Kind.evidence: Int
    @StringRes get() = when (this) {
        Kind.VIDEOS -> R.string.board_evidence_videos
        Kind.KIDS -> R.string.board_evidence_kids
        Kind.APPEALS -> R.string.board_evidence_appeals
        Kind.REPORTS -> R.string.board_evidence_reports
        Kind.TEXT -> R.string.board_evidence_text
        Kind.ACCESS -> R.string.board_evidence_access
        Kind.APPROVALS -> R.string.board_evidence_approvals
        Kind.MESSAGES -> R.string.board_evidence_messages
        Kind.CATEGORIES -> R.string.board_evidence_categories
    }

internal val Kind.proposal: Int
    @StringRes get() = when (this) {
        Kind.APPROVALS -> R.string.board_fact_approvals
        Kind.CATEGORIES -> R.string.board_fact_categories
        else -> R.string.board_fact_access
    }

internal val AdminAnswer.label: Int
    @StringRes get() = when (this) {
        AdminAnswer.SUITABLE -> R.string.board_answer_suitable
        AdminAnswer.NOT_SUITABLE -> R.string.board_answer_not_suitable
        AdminAnswer.TAKE_DOWN -> R.string.board_answer_take_down
        AdminAnswer.LEAVE_UP -> R.string.board_answer_leave_up
        AdminAnswer.HIDE -> R.string.board_answer_hide
        AdminAnswer.PUT_BACK -> R.string.board_answer_put_back
        AdminAnswer.KEEP_HIDDEN -> R.string.board_answer_keep_hidden
        AdminAnswer.AGREE -> R.string.board_answer_agree
        AdminAnswer.APPROVE -> R.string.board_answer_approve
        AdminAnswer.DECLINE -> R.string.board_answer_decline
        AdminAnswer.REPLY -> R.string.board_answer_reply
        AdminAnswer.CLOSE -> R.string.board_answer_close
        AdminAnswer.ACCEPT -> R.string.board_answer_accept
        AdminAnswer.CHOOSE_OTHER -> R.string.board_answer_choose_other
        AdminAnswer.CHECK_AGAIN -> R.string.board_answer_check_again
        AdminAnswer.WARN -> R.string.board_answer_warn
        AdminAnswer.BAN -> R.string.board_answer_ban
        AdminAnswer.DELETE -> R.string.board_answer_delete
        AdminAnswer.SPAM -> R.string.board_answer_spam
        AdminAnswer.SEND_AGAIN -> R.string.retry
    }

/** What the app says once the server has taken it. */
internal val AdminAnswer.done: Int
    @StringRes get() = when (this) {
        AdminAnswer.SUITABLE -> R.string.board_answer_suitable_done
        AdminAnswer.NOT_SUITABLE -> R.string.board_answer_not_suitable_done
        AdminAnswer.TAKE_DOWN -> R.string.board_answer_take_down_done
        AdminAnswer.LEAVE_UP -> R.string.board_answer_leave_up_done
        AdminAnswer.HIDE -> R.string.board_answer_hide_done
        AdminAnswer.PUT_BACK -> R.string.board_answer_put_back_done
        AdminAnswer.KEEP_HIDDEN -> R.string.board_answer_keep_hidden_done
        AdminAnswer.AGREE -> R.string.board_answer_agree_done
        AdminAnswer.APPROVE -> R.string.board_answer_approve_done
        AdminAnswer.DECLINE -> R.string.board_answer_decline_done
        AdminAnswer.REPLY -> R.string.board_answer_reply_done
        AdminAnswer.CLOSE -> R.string.board_answer_close_done
        AdminAnswer.ACCEPT -> R.string.board_answer_accept_done
        AdminAnswer.CHOOSE_OTHER -> R.string.board_answer_choose_other_done
        AdminAnswer.CHECK_AGAIN -> R.string.board_answer_check_again_done
        AdminAnswer.WARN -> R.string.board_answer_warn_done
        AdminAnswer.BAN -> R.string.board_answer_ban_done
        AdminAnswer.DELETE -> R.string.board_answer_delete_done
        AdminAnswer.SPAM -> R.string.board_answer_spam_done
        AdminAnswer.SEND_AGAIN -> R.string.board_answer_send_again_done
    }

/** What it means, asked before it counts; null for those that count at once. */
internal val AdminAnswer.question: Int?
    get() = when (this) {
        AdminAnswer.TAKE_DOWN -> R.string.board_answer_take_down_ask
        AdminAnswer.APPROVE -> R.string.board_answer_approve_ask
        AdminAnswer.DECLINE -> R.string.board_answer_decline_ask
        AdminAnswer.REPLY -> R.string.board_answer_reply_ask
        AdminAnswer.CHOOSE_OTHER -> R.string.board_answer_choose_other_ask
        AdminAnswer.CHECK_AGAIN -> R.string.board_answer_check_again_ask
        AdminAnswer.WARN -> R.string.board_answer_warn_ask
        AdminAnswer.BAN -> R.string.board_answer_ban_ask
        AdminAnswer.DELETE -> R.string.board_answer_delete_ask
        AdminAnswer.SPAM -> R.string.board_answer_spam_ask
        else -> null
    }

/** The words of what is done to a person or a channel: its name, what it means, and what the app says afterwards. */
internal class AccountWords(@param:StringRes val name: Int, @param:StringRes val about: Int, @param:StringRes val done: Int)

internal val AdminAccountAction.words: AccountWords
    get() = when (this) {
        AdminAccountAction.WARN ->
            AccountWords(R.string.board_person_do_warn, R.string.board_person_do_warn_about, R.string.board_person_do_warn_done)
        AdminAccountAction.TIER ->
            AccountWords(R.string.board_person_do_tier, R.string.board_person_do_tier_about, R.string.board_person_do_tier_done)
        AdminAccountAction.BAN ->
            AccountWords(R.string.board_person_do_ban, R.string.board_person_do_ban_about, R.string.board_person_do_ban_done)
        AdminAccountAction.UNBAN ->
            AccountWords(R.string.board_person_do_unban, R.string.board_person_do_unban_about, R.string.board_person_do_unban_done)
        AdminAccountAction.VERIFY ->
            AccountWords(R.string.board_channel_do_verify, R.string.board_channel_do_verify_about, R.string.board_channel_do_verify_done)
        AdminAccountAction.UNVERIFY ->
            AccountWords(
                R.string.board_channel_do_unverify,
                R.string.board_channel_do_unverify_about,
                R.string.board_channel_do_unverify_done
            )
        AdminAccountAction.SUSPEND ->
            AccountWords(R.string.board_channel_do_suspend, R.string.board_channel_do_suspend_about, R.string.board_channel_do_suspend_done)
        AdminAccountAction.RESTORE ->
            AccountWords(R.string.board_channel_do_restore, R.string.board_channel_do_restore_about, R.string.board_channel_do_restore_done)
    }

/** Who will read the reason: the person themselves reads why they were banned. */
internal val AdminAccountAction.reader: Int?
    get() = when (this) {
        AdminAccountAction.WARN -> R.string.board_account_reads_warn
        AdminAccountAction.TIER -> R.string.board_account_reads_tier
        AdminAccountAction.BAN -> R.string.board_account_reads_ban
        AdminAccountAction.SUSPEND -> R.string.board_account_reads_suspend
        AdminAccountAction.VERIFY, AdminAccountAction.UNVERIFY -> R.string.board_account_reads_verify
        AdminAccountAction.UNBAN, AdminAccountAction.RESTORE -> null
    }

/** Its switch's name for the app: an email about the same thing has the bare one. */
internal val AdminPushAlert.id: String get() = "push-$wire"

internal val AdminPushAlert.label: Int
    get() = when (this) {
        AdminPushAlert.REVIEW_WAITING -> R.string.board_push_review_waiting
        AdminPushAlert.REVIEW_DECIDED -> R.string.board_push_review_decided
        AdminPushAlert.OVERDUE_REPORTS -> R.string.board_push_overdue_reports
        AdminPushAlert.SITE_DOWN -> R.string.board_push_site_down
        AdminPushAlert.COSTS -> R.string.board_push_costs
        AdminPushAlert.APPROVALS -> R.string.board_alert_approvals
    }

internal val AdminAlert.label: Int
    @StringRes get() = when (this) {
        AdminAlert.ERRORS -> R.string.board_alert_errors
        AdminAlert.CONTACT -> R.string.board_alert_contact
        AdminAlert.REPORTS -> R.string.board_alert_reports
        AdminAlert.APPROVALS -> R.string.board_alert_approvals
        AdminAlert.TIERS -> R.string.board_alert_tiers
        AdminAlert.COSTS -> R.string.board_alert_costs
        AdminAlert.COST_DIGEST -> R.string.board_alert_cost_digest
        AdminAlert.COST_CAPACITY -> R.string.board_alert_cost_capacity
    }

internal val AdminWaitingKind.label: Int
    @StringRes get() = when (this) {
        AdminWaitingKind.REVIEWS -> R.string.board_waiting_reviews
        AdminWaitingKind.APPEALS -> R.string.board_waiting_appeals
        AdminWaitingKind.KIDS -> R.string.board_waiting_kids
        AdminWaitingKind.REPORTS -> R.string.board_waiting_reports
        AdminWaitingKind.SIGNALS -> R.string.board_waiting_signals
        AdminWaitingKind.ACCESS -> R.string.board_waiting_access
        AdminWaitingKind.APPROVALS -> R.string.board_waiting_approvals
        AdminWaitingKind.CONTACT -> R.string.board_waiting_contact
        AdminWaitingKind.CATEGORIES -> R.string.board_waiting_categories
        AdminWaitingKind.ERRORS -> R.string.board_waiting_errors
        AdminWaitingKind.JOBS -> R.string.board_waiting_jobs
    }

internal val AdminWaitingKind.icon: ImageVector
    get() = decision?.icon ?: if (this == AdminWaitingKind.ERRORS) Icons.Outlined.ErrorOutline else Icons.Outlined.Sync

internal val AdminHealth.label: Int
    @StringRes get() = when (this) {
        AdminHealth.OPERATIONAL -> R.string.board_health_operational
        AdminHealth.MAINTENANCE -> R.string.board_health_maintenance
        AdminHealth.DEGRADED -> R.string.board_health_degraded
        AdminHealth.PARTIAL -> R.string.board_health_partial
        AdminHealth.MAJOR -> R.string.board_health_major
    }

internal val AdminJob.State.label: Int
    @StringRes get() = when (this) {
        AdminJob.State.FAILED -> R.string.board_job_failed
        AdminJob.State.DLQ -> R.string.board_job_dlq
        AdminJob.State.RUNNING -> R.string.board_job_running
        AdminJob.State.QUEUED -> R.string.board_job_queued
        AdminJob.State.WAITING -> R.string.board_job_waiting
        AdminJob.State.CANCELLING -> R.string.board_job_cancelling
        AdminJob.State.RETRYING -> R.string.board_job_retrying
        AdminJob.State.SUCCEEDED -> R.string.board_job_succeeded
        AdminJob.State.SKIPPED -> R.string.board_job_skipped
        AdminJob.State.CANCELLED -> R.string.board_job_cancelled
    }

internal val AdminCheck.Kind.label: Int
    @StringRes get() = when (this) {
        AdminCheck.Kind.VIDEOS -> R.string.board_checks_videos
        AdminCheck.Kind.KIDS -> R.string.board_checks_kids
        AdminCheck.Kind.TEXT -> R.string.board_checks_text
    }

internal val AdminCheck.State.label: Int
    @StringRes get() = when (this) {
        AdminCheck.State.OFF -> R.string.board_checks_state_off
        AdminCheck.State.RECORDING -> R.string.board_checks_state_recording
        AdminCheck.State.NARROW -> R.string.board_checks_state_narrow
        AdminCheck.State.ON -> R.string.board_checks_state_on
    }

/** What a check does in this state, in plain words. */
@StringRes
internal fun AdminCheck.Kind.effect(state: AdminCheck.State): Int = when (this) {
    AdminCheck.Kind.VIDEOS -> when (state) {
        AdminCheck.State.OFF -> R.string.board_checks_videos_off
        AdminCheck.State.RECORDING -> R.string.board_checks_videos_recording
        AdminCheck.State.NARROW -> R.string.board_checks_videos_narrow
        AdminCheck.State.ON -> R.string.board_checks_videos_on
    }
    AdminCheck.Kind.KIDS -> if (state == AdminCheck.State.ON) R.string.board_checks_kids_on else R.string.board_checks_kids_off
    AdminCheck.Kind.TEXT -> when (state) {
        AdminCheck.State.OFF -> R.string.board_checks_text_off
        AdminCheck.State.RECORDING -> R.string.board_checks_text_recording
        AdminCheck.State.NARROW, AdminCheck.State.ON -> R.string.board_checks_text_on
    }
}

/** Why a queue is empty while its check is off or only watching: a title and a message. */
internal fun AdminCheck.Kind.note(state: AdminCheck.State): Pair<Int, Int>? = when {
    state == AdminCheck.State.ON || state == AdminCheck.State.NARROW -> null
    this == AdminCheck.Kind.KIDS -> R.string.board_check_kids_off to R.string.board_check_kids_off_message
    this == AdminCheck.Kind.VIDEOS && state == AdminCheck.State.OFF ->
        R.string.board_check_videos_off to R.string.board_check_videos_off_message
    this == AdminCheck.Kind.VIDEOS -> R.string.board_check_videos_recording to R.string.board_check_videos_recording_message
    state == AdminCheck.State.OFF -> R.string.board_check_text_off to R.string.board_check_text_off_message
    else -> R.string.board_check_text_recording to R.string.board_check_text_recording_message
}

internal val AdminCheck.Kind.about: Int
    @StringRes get() = when (this) {
        AdminCheck.Kind.VIDEOS -> R.string.board_checks_videos_about
        AdminCheck.Kind.KIDS -> R.string.board_checks_kids_about
        AdminCheck.Kind.TEXT -> R.string.board_checks_text_about
    }

internal val Unsent.Email.label: Int
    @StringRes get() = when (this) {
        Unsent.Email.REPLY -> R.string.board_unsent_reply
        Unsent.Email.ACK -> R.string.board_unsent_ack
        Unsent.Email.NOTIFY -> R.string.board_unsent_notify
    }
