package net.alummahnow.admin.board

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import net.alummahnow.admin.widgets.AdminPagePath
import net.alummahnow.admin.widgets.AdminTap
import net.alummahnow.core.bridge.admin.AdminAlertService
import net.alummahnow.core.bridge.admin.AdminCheck
import net.alummahnow.core.bridge.admin.AdminCheckService
import net.alummahnow.core.bridge.admin.AdminDecision
import net.alummahnow.core.bridge.admin.AdminDecision.Kind
import net.alummahnow.core.bridge.admin.AdminDecisionService
import net.alummahnow.core.bridge.admin.AdminFigure
import net.alummahnow.core.bridge.admin.AdminFigureReading
import net.alummahnow.core.bridge.admin.AdminFigures
import net.alummahnow.core.bridge.admin.AdminPeopleService
import net.alummahnow.core.bridge.admin.AdminWaiting
import net.alummahnow.core.bridge.admin.AdminWaitingKind
import net.alummahnow.core.bridge.admin.AdminWorkService
import net.alummahnow.core.bridge.admin.ReviewTab
import net.alummahnow.core.bridge.admin.StaffProfile

/** Everything the pages ask of admin-api. */
class BoardServices(
    val figures: AdminFigureReading,
    val decisions: AdminDecisionService,
    val checks: AdminCheckService,
    val work: AdminWorkService,
    val people: AdminPeopleService,
    val alerts: AdminAlertService,
    /** The website, for "Open on the site". */
    val site: String,
    /** A picture's bytes, kept in memory only; null when it cannot be loaded. */
    val picture: suspend (String) -> ByteArray?
)

/** The five places of the app: a bar on a phone, a rail on a wide window. */
enum class BoardSection { OVERVIEW, DECISIONS, ERRORS, PEOPLE, FIGURES }

/** The cards of the first page, in their usual order. */
enum class OverviewCard { NEEDS, SITE, COSTS, VISITS, VIEWS, USERS, LIVE, JOBS }

/** A page that lies over a section's first one. */
sealed interface BoardPage {
    data class Decision(val id: String) : BoardPage

    /** The videos that need nobody: only recorded, or passed. */
    data class Reviews(val tab: ReviewTab) : BoardPage

    data class Person(val id: String) : BoardPage

    data class Cause(val id: String) : BoardPage

    data class Job(val id: String) : BoardPage

    data class Channel(val id: String) : BoardPage

    data object Site : BoardPage

    data object Live : BoardPage

    data object Settings : BoardPage

    data object Checks : BoardPage

    data object Alerts : BoardPage

    data object Widgets : BoardPage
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
    val seesSite = may("status:manage")

    val figures: List<AdminFigure> = AdminFigure.entries.filter {
        when (it) {
            AdminFigure.COSTS -> may("ops:read")
            AdminFigure.PLAYBACK -> may("media:manage")
            AdminFigure.NEWSLETTER -> may("newsletter:manage")
            AdminFigure.VISITS, AdminFigure.VIEWS, AdminFigure.USERS, AdminFigure.CONTENT -> isModerator
        }
    }

    val kinds: List<Kind> = Kind.entries.filter {
        when (it) {
            Kind.VIDEOS, Kind.KIDS -> true
            Kind.REPORTS, Kind.TEXT, Kind.APPEALS, Kind.ACCESS -> isModerator
            Kind.APPROVALS -> isAdmin
            Kind.MESSAGES -> may("contact:read")
            Kind.CATEGORIES -> may("videos:categories")
        }
    }

    /** Those who only read a queue see no answers in it. The others the server offers item by item. */
    fun mayAnswer(kind: Kind): Boolean = when (kind) {
        // The server goes by the role here, and `/api/me` names no permission for it.
        Kind.ACCESS -> isAdmin
        Kind.MESSAGES -> may("contact:manage")
        Kind.KIDS -> may("review:decide")
        else -> true
    }

    val sections: List<BoardSection> = BoardSection.entries.filter {
        when (it) {
            BoardSection.DECISIONS -> true
            BoardSection.ERRORS -> seesErrors || seesJobs
            BoardSection.OVERVIEW, BoardSection.PEOPLE -> isModerator
            BoardSection.FIGURES -> figures.isNotEmpty()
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
        AdminWaitingKind.REVIEWS -> Kind.VIDEOS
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

/** Where the person is in the app, what they filtered, and everything read from the server. */
class BoardState(
    services: BoardServices,
    profile: StaffProfile,
    language: String,
    private val scope: CoroutineScope,
    onFailure: (AdminFailure) -> Unit = {},
    private val clock: () -> Instant = Instant::now
) {
    private val texts = Channel<BoardText>(Channel.BUFFERED)
    val access = BoardAccess(profile)
    private val board = BoardContext(services, access, language, scope, clock, { texts.trySend(it) }, onFailure)

    /** What the app has to say, one after the other. */
    val messages: Flow<BoardText> = texts.receiveAsFlow()
    val site: String = services.site
    val picture: suspend (String) -> ByteArray? = services.picture

    /** The figures of the first page, the site's status and the live streams. */
    val overview: Fetched<AdminFigures> = board.fetched()

    /** The figures page: the kind and period shown now. */
    val figures: Fetched<AdminFigures> = board.fetched()
    val decisions = DecisionsModel(board)
    val work = WorkModel(board)
    val people = PeopleModel(board)
    val alerts = AlertsModel(board)
    val action: ServerAction get() = board.action
    val now: Instant get() = clock()

    var section by mutableStateOf(access.sections.first())
        private set
    val pages = mutableStateListOf<BoardPage>()
    var showsJobs by mutableStateOf(!access.seesErrors)
    var showsChannels by mutableStateOf(false)
    var search by mutableStateOf("")
    var figure by mutableStateOf(access.figures.firstOrNull() ?: AdminFigure.VISITS)
        private set

    /** How many days the trends show. */
    var period by mutableIntStateOf(MONTH)

    init {
        decisions.onAnswered = { id ->
            pages.remove(BoardPage.Decision(id))
            launch { loadOverview() }
        }
        work.onChanged = { gone ->
            if (gone != null) pages.remove(BoardPage.Cause(gone))
            launch { loadOverview() }
        }
    }

    /** For what must go on when its page closes: an answer on its way, reading again afterwards. */
    fun launch(work: suspend () -> Unit) {
        scope.launch { work() }
    }

    /** The server names parts and titles in one language, so a change of language reads them again. */
    suspend fun reload(language: String) {
        if (language == board.language) return
        board.language = language
        loadOverview()
        if (figures.value != null) loadFigures()
        decisions.reload()
        people.reload()
    }

    /** Only for those with a first page: the server refuses the figures to everybody else. */
    suspend fun loadOverview(ifOlderThan: Long = 0) {
        if (access.isModerator && overview.isOlderThan(ifOlderThan)) {
            overview.load { board.services.figures.overview(board.language) }
        }
    }

    /** Costs are of the month, whatever period is chosen. */
    val figureDays: Int get() = if (figure == AdminFigure.COSTS) MONTH else period

    suspend fun loadFigures() {
        val asked = figure
        val days = figureDays
        figures.load { board.services.figures.figures(asked, days, board.language) }
    }

    fun choose(figure: AdminFigure) {
        if (figure == this.figure) return
        this.figure = figure
        // The old kind's answer says nothing about the new one.
        figures.clear()
    }

    /** The first page's cards this account may see: a broken site and costs over the budget come before everything else. */
    val overviewCards: List<OverviewCard>
        get() {
            val figures = overview.value ?: return emptyList()
            return OverviewCard.entries.filter {
                when (it) {
                    OverviewCard.NEEDS -> true
                    OverviewCard.SITE -> access.seesSite && figures.site.value != null
                    OverviewCard.COSTS -> AdminFigure.COSTS in access.figures && figures.costs.value != null
                    OverviewCard.VISITS -> figures.visits.value != null
                    OverviewCard.VIEWS -> figures.views.value != null
                    OverviewCard.USERS -> figures.users.value != null
                    OverviewCard.LIVE -> figures.live.value != null
                    OverviewCard.JOBS -> access.seesJobs && figures.jobs.value != null
                }
            }.sortedBy { !isAlarm(it) }
        }

    fun isAlarm(card: OverviewCard): Boolean = when (card) {
        OverviewCard.SITE -> overview.value?.site?.value?.troubled?.isNotEmpty() == true
        OverviewCard.COSTS -> overview.value?.costs?.value?.isOver == true
        else -> false
    }

    /** The rows of "Needs you now", as the server counts them. */
    val waiting: List<AdminWaiting>
        get() = overview.value?.waiting?.value.orEmpty().filter { access.sees(it.kind) && it.count > 0 }
            .sortedWith(compareBy({ it.overdue == 0 }, { -it.count }))

    private fun counted(kind: AdminWaitingKind): Int = waiting.firstOrNull { it.kind == kind }?.count ?: 0

    /** How many decisions wait: what the queues say once they are read, before that the overview's counts. */
    val decisionCount: Int
        get() = decisions.kinds.sumOf { kind ->
            decisions.count(kind) ?: waiting.firstOrNull { it.kind.decision == kind }?.count ?: 0
        }

    val causeCount: Int get() = work.causes.value?.total ?: counted(AdminWaitingKind.ERRORS)
    val failedJobCount: Int get() = work.jobs.value?.failed ?: counted(AdminWaitingKind.JOBS)

    /** How many things wait in a section, for its badge. */
    fun badge(section: BoardSection): Int = when (section) {
        BoardSection.DECISIONS -> decisionCount
        BoardSection.ERRORS -> causeCount + failedJobCount
        else -> 0
    }

    fun go(to: BoardSection, page: BoardPage? = null) {
        if (to !in access.sections) return
        pages.clear()
        section = to
        page?.let(pages::add)
    }

    fun open(row: AdminWaitingKind) {
        if (!access.sees(row)) return
        val kind = row.decision
        if (kind != null) {
            decisions.kind = kind
            go(BoardSection.DECISIONS)
        } else {
            showsJobs = row == AdminWaitingKind.JOBS
            go(BoardSection.ERRORS)
        }
    }

    fun open(to: AdminFigure) {
        if (to !in access.figures) return
        choose(to)
        go(BoardSection.FIGURES)
    }

    /** The page a widget opens; one this account may not see leaves the app as it is. */
    fun open(tap: AdminTap) {
        when (val page = tap.page) {
            AdminPagePath.Overview -> go(BoardSection.OVERVIEW)
            AdminPagePath.Site -> if (access.seesSite) go(BoardSection.OVERVIEW, BoardPage.Site)
            AdminPagePath.Live -> go(BoardSection.OVERVIEW, BoardPage.Live)
            is AdminPagePath.Waiting -> open(page.kind)
            is AdminPagePath.Figures -> {
                tap.days?.let { period = it }
                open(page.figure)
            }
        }
    }

    fun show(page: BoardPage) {
        pages += page
    }

    /** Back closes the page on top; on another section's first page it leads to the app's first section, then out of the app. */
    val canGoBack: Boolean get() = pages.isNotEmpty() || section != access.sections.first()

    fun back() {
        if (pages.removeLastOrNull() == null) section = access.sections.first()
    }

    /** The review of a video on screen now, for the record of screenshots; [wide] when an item lies beside its list. */
    fun openReviewId(wide: Boolean): String? {
        val page = pages.lastOrNull()
        val id = when {
            page is BoardPage.Decision -> page.id
            page == null && wide && section == BoardSection.DECISIONS -> decisions.beside?.id
            else -> null
        } ?: return null
        return AdminDecision.parse(id)?.takeIf { it.first == Kind.VIDEOS }?.second
    }
}
