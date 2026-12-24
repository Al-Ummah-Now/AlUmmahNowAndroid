package net.alummahnow.admin.board

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.alummahnow.core.bridge.admin.AdminBoard
import net.alummahnow.core.bridge.admin.AdminCheck
import net.alummahnow.core.bridge.admin.AdminDecision
import net.alummahnow.core.bridge.admin.AdminDecision.Kind
import net.alummahnow.core.bridge.admin.AdminJob
import net.alummahnow.core.bridge.admin.AdminWaiting
import net.alummahnow.core.bridge.admin.AdminWaitingKind
import net.alummahnow.core.bridge.admin.StaffProfile

/** The five places of the app: a bar on a phone, a rail on a wide window. */
enum class BoardSection { OVERVIEW, DECISIONS, ERRORS, PEOPLE, FIGURES }

/** A page that lies over a section's first one. */
sealed interface BoardPage {
    data class Decision(val id: String) : BoardPage

    data class Person(val id: String) : BoardPage

    data object Site : BoardPage

    data object Settings : BoardPage

    data object Checks : BoardPage

    data object Alerts : BoardPage
}

/** What this account may see, by the server's own permissions (`GET /api/me`). The server checks again on every call. */
class BoardAccess(profile: StaffProfile) {
    private val roles = profile.roles.map(StaffProfile::normalizeRole).toSet()
    private val permissions = profile.permissions.toSet()

    private fun may(permission: String) = "super_admin" in roles || permission in permissions

    val isAdmin = roles.any { it == "super_admin" || it == "admin" }

    /** Super admins, admins and moderators; reviewers see the review queues only. */
    val isModerator = isAdmin || "moderator" in roles
    val seesErrors = may("errors:read")
    val seesJobs = may("ops:read")
    val seesCosts = may("ops:read")
    val seesSite = may("status:manage")

    val kinds: List<Kind> = Kind.entries.filter {
        when (it) {
            Kind.VIDEOS, Kind.APPEALS, Kind.KIDS -> true
            Kind.REPORTS, Kind.TEXT, Kind.ACCESS, Kind.APPROVALS -> isModerator
            Kind.MESSAGES -> may("contact:read")
            Kind.CATEGORIES -> may("videos:categories")
        }
    }

    val sections: List<BoardSection> = BoardSection.entries.filter {
        when (it) {
            BoardSection.DECISIONS -> true
            BoardSection.ERRORS -> seesErrors || seesJobs
            BoardSection.OVERVIEW, BoardSection.PEOPLE, BoardSection.FIGURES -> isModerator
        }
    }

    fun sees(kind: AdminWaitingKind): Boolean = when (kind) {
        AdminWaitingKind.ERRORS -> seesErrors
        AdminWaitingKind.JOBS -> seesJobs
        else -> kind.decision in kinds
    }
}

/** The queue a waiting row opens; null for errors and jobs, which have their own page. */
val AdminWaitingKind.decision: Kind?
    get() = when (this) {
        AdminWaitingKind.APPEALS -> Kind.APPEALS
        AdminWaitingKind.KIDS -> Kind.KIDS
        AdminWaitingKind.REPORTS -> Kind.REPORTS
        AdminWaitingKind.SIGNALS -> Kind.TEXT
        AdminWaitingKind.ACCESS -> Kind.ACCESS
        AdminWaitingKind.APPROVALS -> Kind.APPROVALS
        AdminWaitingKind.CONTACT -> Kind.MESSAGES
        AdminWaitingKind.CATEGORIES -> Kind.CATEGORIES
        AdminWaitingKind.ERRORS, AdminWaitingKind.JOBS -> null
    }

/** The automatic check that fills this queue. */
val Kind.check: AdminCheck.Kind?
    get() = when (this) {
        Kind.VIDEOS -> AdminCheck.Kind.VIDEOS
        Kind.KIDS -> AdminCheck.Kind.KIDS
        Kind.TEXT -> AdminCheck.Kind.TEXT
        else -> null
    }

/** Where the app is and what has been answered since the board was read. */
class BoardState(val board: AdminBoard, profile: StaffProfile, start: BoardSection? = null) {
    val access = BoardAccess(profile)
    var section by mutableStateOf(start ?: access.sections.first())
        private set
    val pages = mutableStateListOf<BoardPage>()
    var kind by mutableStateOf<Kind?>(null)
    private val answered = mutableStateListOf<String>()
    private val checks = mutableStateMapOf<AdminCheck.Kind, AdminCheck.State>().apply {
        board.checks.forEach { put(it.kind, it.state) }
    }

    /** Everything still to decide, the overdue first, then the longest waiting. */
    val open: List<AdminDecision>
        get() = board.decisions.filter { it.id !in answered && it.kind in access.kinds }
            .sortedWith(compareBy({ !isLate(it) }, { it.since }))
    val listed: List<AdminDecision> get() = open.filter { kind == null || it.kind == kind }

    fun isLate(item: AdminDecision): Boolean = item.due?.isBefore(board.figures.asOf) == true

    fun count(kind: Kind): Int = open.count { it.kind == kind }

    /** The rows of "Needs you now", each with what is really left of it. */
    val waiting: List<AdminWaiting>
        get() = board.figures.waiting.filter { access.sees(it.kind) }.map { row ->
            val left = when (row.kind) {
                AdminWaitingKind.ERRORS -> board.causes.size
                AdminWaitingKind.JOBS -> board.jobs.count { it.state == AdminJob.State.FAILED }
                else -> row.kind.decision?.let(::count) ?: 0
            }
            row.copy(count = left, overdue = minOf(row.overdue, left))
        }.filter { it.count > 0 }.sortedWith(compareBy({ it.overdue == 0 }, { -it.count }))

    fun state(check: AdminCheck.Kind): AdminCheck.State = checks[check] ?: AdminCheck.State.OFF

    fun set(check: AdminCheck.Kind, state: AdminCheck.State) {
        checks[check] = state
    }

    fun go(to: BoardSection) {
        pages.clear()
        section = to
    }

    fun open(row: AdminWaitingKind) {
        row.decision?.let { kind = it }
        go(if (row.decision == null) BoardSection.ERRORS else BoardSection.DECISIONS)
    }

    fun show(page: BoardPage) {
        pages += page
    }

    fun back() {
        pages.removeLastOrNull()
    }

    fun answer(item: AdminDecision) {
        answered += item.id
        pages.remove(BoardPage.Decision(item.id))
    }

    fun undo(item: AdminDecision) {
        answered -= item.id
    }
}
