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
import net.alummahnow.core.bridge.admin.AdminCheck
import net.alummahnow.core.bridge.admin.AdminDecision.Kind
import net.alummahnow.core.bridge.admin.AdminDecision.Reason
import net.alummahnow.core.bridge.admin.AdminHealth
import net.alummahnow.core.bridge.admin.AdminJob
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

internal val BoardFigure.label: Int
    @StringRes get() = when (this) {
        BoardFigure.COSTS -> R.string.board_figure_costs
        BoardFigure.VISITS -> R.string.board_figure_visits
        BoardFigure.VIEWS -> R.string.board_figure_views
        BoardFigure.USERS -> R.string.board_figure_users
        BoardFigure.PLAYBACK -> R.string.board_figure_playback
        BoardFigure.CONTENT -> R.string.board_figure_content
        BoardFigure.NEWSLETTER -> R.string.board_figure_newsletter
    }

internal val BoardFigure.icon: ImageVector
    get() = when (this) {
        BoardFigure.COSTS -> Icons.Outlined.CreditCard
        BoardFigure.VISITS -> Icons.Outlined.Public
        BoardFigure.VIEWS -> Icons.Outlined.PlayCircle
        BoardFigure.USERS -> Icons.Outlined.PersonAdd
        BoardFigure.PLAYBACK -> Icons.Outlined.GraphicEq
        BoardFigure.CONTENT -> Icons.Outlined.VideoLibrary
        BoardFigure.NEWSLETTER -> Icons.Outlined.Mail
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
        Kind.VIDEOS, Kind.KIDS -> R.string.board_evidence_kids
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

/** An answer and what the app says once it is given. */
internal enum class Answer(@get:StringRes val label: Int, @get:StringRes val done: Int) {
    PUBLISH(R.string.board_answer_publish, R.string.board_answer_publish_done),
    KEEP_OFFLINE(R.string.board_answer_keep_offline, R.string.board_answer_keep_offline_done),
    SUITABLE(R.string.board_answer_suitable, R.string.board_answer_suitable_done),
    NOT_SUITABLE(R.string.board_answer_not_suitable, R.string.board_answer_not_suitable_done),
    TAKE_DOWN(R.string.board_answer_take_down, R.string.board_answer_take_down_done),
    LEAVE_UP(R.string.board_answer_leave_up, R.string.board_answer_leave_up_done),
    HIDE(R.string.board_answer_hide, R.string.board_answer_hide_done),
    APPROVE(R.string.board_answer_approve, R.string.board_answer_approve_done),
    DECLINE(R.string.board_answer_decline, R.string.board_answer_decline_done),
    REPLY(R.string.board_answer_reply, R.string.board_answer_reply_done),
    CLOSE(R.string.board_answer_close, R.string.board_answer_close_done),
    ACCEPT(R.string.board_answer_accept, R.string.board_answer_accept_done),
    CHOOSE_OTHER(R.string.board_answer_choose_other, R.string.board_answer_choose_other_done)
}

/** The two answers in reach of the thumb. */
internal val Kind.answers: List<Answer>
    get() = when (this) {
        Kind.VIDEOS, Kind.APPEALS -> listOf(Answer.PUBLISH, Answer.KEEP_OFFLINE)
        Kind.KIDS -> listOf(Answer.SUITABLE, Answer.NOT_SUITABLE)
        Kind.REPORTS -> listOf(Answer.TAKE_DOWN, Answer.LEAVE_UP)
        Kind.TEXT -> listOf(Answer.HIDE, Answer.LEAVE_UP)
        Kind.ACCESS, Kind.APPROVALS -> listOf(Answer.APPROVE, Answer.DECLINE)
        Kind.MESSAGES -> listOf(Answer.REPLY, Answer.CLOSE)
        Kind.CATEGORIES -> listOf(Answer.ACCEPT, Answer.CHOOSE_OTHER)
    }

internal val Reason.label: Int
    @StringRes get() = when (this) {
        Reason.SCAM -> R.string.board_why_scam
        Reason.SPAM -> R.string.board_why_spam
        Reason.COPYRIGHT -> R.string.board_why_copyright
        Reason.IMPERSONATION -> R.string.board_why_impersonation
        Reason.HARASSMENT -> R.string.board_why_harassment
        Reason.KIDS_SCARY -> R.string.board_why_kids_scary
        Reason.KIDS_UNSURE -> R.string.board_why_kids_unsure
        Reason.KIDS_ADVERT -> R.string.board_why_kids_advert
        Reason.ACCOUNT -> R.string.board_why_topic_account
        Reason.GENERAL -> R.string.board_why_topic_general
    }

internal val AdminWaitingKind.label: Int
    @StringRes get() = when (this) {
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
        AdminJob.State.RUNNING -> R.string.board_job_running
        AdminJob.State.QUEUED -> R.string.board_job_queued
        AdminJob.State.WAITING -> R.string.board_job_waiting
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
        AdminCheck.State.ON -> R.string.board_checks_state_on
    }

/** What a check does in this state, in plain words. */
@StringRes
internal fun AdminCheck.Kind.effect(state: AdminCheck.State): Int = when (this) {
    AdminCheck.Kind.VIDEOS -> when (state) {
        AdminCheck.State.OFF -> R.string.board_checks_videos_off
        AdminCheck.State.RECORDING -> R.string.board_checks_videos_recording
        AdminCheck.State.ON -> R.string.board_checks_videos_on
    }
    AdminCheck.Kind.KIDS -> if (state == AdminCheck.State.ON) R.string.board_checks_kids_on else R.string.board_checks_kids_off
    AdminCheck.Kind.TEXT -> when (state) {
        AdminCheck.State.OFF -> R.string.board_checks_text_off
        AdminCheck.State.RECORDING -> R.string.board_checks_text_recording
        AdminCheck.State.ON -> R.string.board_checks_text_on
    }
}

/** Why a queue is empty while its check is off or only watching: a title and a message. */
internal fun AdminCheck.Kind.note(state: AdminCheck.State): Pair<Int, Int>? = when {
    state == AdminCheck.State.ON -> null
    this == AdminCheck.Kind.KIDS -> R.string.board_check_kids_off to R.string.board_check_kids_off_message
    this == AdminCheck.Kind.VIDEOS && state == AdminCheck.State.OFF ->
        R.string.board_check_videos_off to R.string.board_check_videos_off_message
    this == AdminCheck.Kind.VIDEOS -> R.string.board_check_videos_recording to R.string.board_check_videos_recording_message
    state == AdminCheck.State.OFF -> R.string.board_check_text_off to R.string.board_check_text_off_message
    else -> R.string.board_check_text_recording to R.string.board_check_text_recording_message
}

/** The kids check has no watching mode. */
internal val AdminCheck.Kind.states: List<AdminCheck.State>
    get() = if (this == AdminCheck.Kind.KIDS) listOf(AdminCheck.State.OFF, AdminCheck.State.ON) else AdminCheck.State.entries
