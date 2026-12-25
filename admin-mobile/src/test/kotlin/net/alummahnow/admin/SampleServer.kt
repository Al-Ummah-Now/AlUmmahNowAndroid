package net.alummahnow.admin

import java.time.Instant
import kotlinx.coroutines.awaitCancellation
import net.alummahnow.admin.board.BoardServices
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.admin.AdminAccountAction
import net.alummahnow.core.bridge.admin.AdminAlert
import net.alummahnow.core.bridge.admin.AdminAlertService
import net.alummahnow.core.bridge.admin.AdminAlerts
import net.alummahnow.core.bridge.admin.AdminAnswer
import net.alummahnow.core.bridge.admin.AdminCause
import net.alummahnow.core.bridge.admin.AdminCauseList
import net.alummahnow.core.bridge.admin.AdminChannel
import net.alummahnow.core.bridge.admin.AdminCheck
import net.alummahnow.core.bridge.admin.AdminCheckService
import net.alummahnow.core.bridge.admin.AdminDecision
import net.alummahnow.core.bridge.admin.AdminDecisionList
import net.alummahnow.core.bridge.admin.AdminDecisionService
import net.alummahnow.core.bridge.admin.AdminFigure
import net.alummahnow.core.bridge.admin.AdminFigurePart
import net.alummahnow.core.bridge.admin.AdminFigureReading
import net.alummahnow.core.bridge.admin.AdminFigures
import net.alummahnow.core.bridge.admin.AdminFound
import net.alummahnow.core.bridge.admin.AdminJob
import net.alummahnow.core.bridge.admin.AdminJobList
import net.alummahnow.core.bridge.admin.AdminOutcome
import net.alummahnow.core.bridge.admin.AdminPart
import net.alummahnow.core.bridge.admin.AdminPeopleService
import net.alummahnow.core.bridge.admin.AdminPerson
import net.alummahnow.core.bridge.admin.AdminPushAlert
import net.alummahnow.core.bridge.admin.AdminRefusal
import net.alummahnow.core.bridge.admin.AdminWorkService

/** As the server answers for [parts]: nobody asked for the others. */
fun AdminFigures.only(parts: Set<AdminFigurePart>) = AdminFigures(
    asOf,
    waiting = waiting.takeIf { AdminFigurePart.ATTENTION in parts } ?: AdminPart.Unavailable,
    site = site.takeIf { AdminFigurePart.HEALTH in parts } ?: AdminPart.Unavailable,
    costs = costs.takeIf { AdminFigurePart.COSTS in parts } ?: AdminPart.Unavailable,
    visits = visits.takeIf { AdminFigurePart.VISITS in parts } ?: AdminPart.Unavailable,
    views = views.takeIf { AdminFigurePart.VIEWS in parts } ?: AdminPart.Unavailable,
    users = users.takeIf { AdminFigurePart.USERS in parts } ?: AdminPart.Unavailable,
    playback = playback.takeIf { AdminFigurePart.PLAYBACK in parts } ?: AdminPart.Unavailable,
    content = content.takeIf { AdminFigurePart.CONTENT in parts } ?: AdminPart.Unavailable,
    newsletter = newsletter.takeIf { AdminFigurePart.NEWSLETTER in parts } ?: AdminPart.Unavailable,
    live = live.takeIf { AdminFigurePart.LIVE in parts } ?: AdminPart.Unavailable,
    jobs = jobs.takeIf { AdminFigurePart.JOBS in parts } ?: AdminPart.Unavailable
)

/** The made-up site as a server: it keeps what is done to it, and refuses or fails when a test says so. */
class SampleServer(private val now: Instant, private val state: SampleBoard.State = SampleBoard.State.USUAL) :
    AdminFigureReading,
    AdminDecisionService,
    AdminCheckService,
    AdminWorkService,
    AdminPeopleService,
    AdminAlertService {
    data class Sent(val action: AdminAccountAction, val id: String, val choice: String?, val text: String?, val email: String)

    /** Thrown by every reading. */
    var failure: Exception? = null

    /** Queues that cannot be read. */
    var broken: Set<AdminDecision.Kind> = emptySet()

    /** Thrown by the coming requests to change something, one each. */
    val refusals = ArrayDeque<Exception>()
    var outcome = AdminOutcome.DONE
    var isAllowedHere = true

    /** What was asked of the server, by its name: `decide reports-comment-1 TAKE_DOWN`. */
    val asked = mutableListOf<String>()
    val sent = mutableListOf<Sent>()
    val keys = mutableListOf<String>()

    /** Answered items stay in the list, as a message does while its reply is on its way. */
    var isSlow = false

    /** The first message was answered, and its email failed. */
    var isUnsent = false

    /** Answered or closed, by ID. */
    val gone = mutableSetOf<String>()
    private val retried = mutableSetOf<String>()
    private val commands = mutableMapOf<String, AdminJob.Command>()
    private val checks = mutableMapOf(
        AdminCheck.Kind.VIDEOS to AdminCheck.State.OFF,
        AdminCheck.Kind.KIDS to AdminCheck.State.ON,
        AdminCheck.Kind.TEXT to AdminCheck.State.ON
    )
    private val alerts = AdminAlert.entries.associateWith { it != AdminAlert.COSTS && it != AdminAlert.TIERS }.toMutableMap()
    private val pushes = AdminPushAlert.entries.associateWith {
        it == AdminPushAlert.REVIEW_WAITING || it == AdminPushAlert.SITE_DOWN
    }.toMutableMap()
    private val people = mutableMapOf<String, (AdminPerson) -> AdminPerson>()
    private val channels = mutableMapOf<String, (AdminChannel) -> AdminChannel>()

    val services = BoardServices(this, this, this, this, this, this, site = "https://site.example") { null }

    private val isQuiet = state == SampleBoard.State.QUIET

    private fun board(language: String): SampleBoard {
        failure?.let { throw it }
        return SampleBoard(language == "ar", now, state)
    }

    private fun take() {
        refusals.removeFirstOrNull()?.let { throw it }
    }

    /** The first page's answer never comes. */
    var waits = false

    override suspend fun overview(language: String): AdminFigures {
        if (waits) awaitCancellation()
        asked += "overview $language"
        return board(language).figures()
    }

    override suspend fun figures(figure: AdminFigure, days: Int, language: String): AdminFigures {
        asked += "figures $figure $days"
        val all = board(language).figures()
        return when (figure) {
            AdminFigure.COSTS -> AdminFigures(all.asOf, costs = all.costs)
            AdminFigure.VISITS -> AdminFigures(all.asOf, visits = all.visits)
            AdminFigure.VIEWS -> AdminFigures(all.asOf, views = all.views)
            AdminFigure.USERS -> AdminFigures(all.asOf, users = all.users)
            AdminFigure.PLAYBACK -> AdminFigures(all.asOf, playback = all.playback)
            AdminFigure.CONTENT -> AdminFigures(all.asOf, content = all.content)
            AdminFigure.NEWSLETTER -> AdminFigures(all.asOf, newsletter = all.newsletter)
        }
    }

    override suspend fun widgets(asked: Map<Int, Set<AdminFigurePart>>, language: String): Map<Int, AdminFigures> {
        AdminFigurePart.entries.forEach { part -> asked.filterValues { part in it }.keys.forEach { this.asked += "widgets $part $it" } }
        return asked.mapValues { (_, parts) -> board(language).figures().only(parts) }
    }

    private fun items(language: String): List<AdminDecision> {
        if (isQuiet) return emptyList()
        val board = board(language)
        return board.decisions().map { if (isUnsent && it.id == "messages-1") board.unsent() else it }.filter { it.id !in gone }
    }

    override suspend fun list(kind: AdminDecision.Kind, language: String): AdminDecisionList {
        asked += "list $kind"
        if (kind in broken) throw CoreError.Http(500)
        board(language)
        return items(language).filter { it.kind == kind }.let { AdminDecisionList(it, it.size) }
    }

    override suspend fun detail(kind: AdminDecision.Kind, ref: String, language: String): AdminDecision {
        board(language)
        return (items(language) + board(language).held()).firstOrNull { it.kind == kind && it.ref == ref }
            ?: throw CoreError.NotFound("item")
    }

    /** What the item's video is watched at; none for one with nothing to play. */
    var addresses = listOf("https://stream.example/video.m3u8")

    override suspend fun video(item: AdminDecision): List<String> {
        asked += "video ${item.id}"
        take()
        return addresses
    }

    override suspend fun decide(item: AdminDecision, answer: AdminAnswer, text: String?, choice: String?): AdminOutcome {
        asked += listOfNotNull("decide", item.id, answer.name, text, choice).joinToString(" ")
        take()
        if (answer == AdminAnswer.SEND_AGAIN) {
            isUnsent = false
            return outcome
        }
        if (outcome == AdminOutcome.DONE && !isSlow && !gone.add(item.id)) throw AdminRefusal("already_decided")
        return outcome
    }

    override suspend fun checks(): List<AdminCheck> {
        board("en")
        return checks.map { (kind, state) -> AdminCheck(kind, state, isAllowedHere) }
    }

    override suspend fun set(kind: AdminCheck.Kind, state: AdminCheck.State): AdminCheck {
        take()
        checks[kind] = state
        return AdminCheck(kind, state, isAllowedHere)
    }

    /** The server does not translate these; the sample's language is the test's. */
    var language = "en"

    override suspend fun causes(): AdminCauseList {
        val all = board(language).causes()
        val causes = if (isQuiet) {
            emptyList()
        } else {
            all.filter { it.id !in gone }.map {
                it.copy(
                    retrying = if (it.id in
                        retried
                    ) {
                        it.retryable
                    } else {
                        0
                    }
                )
            }
        }
        return AdminCauseList(causes, causes.size)
    }

    override suspend fun retry(cause: AdminCause): Int {
        asked += "retry ${cause.id}"
        take()
        if (cause.canRetry == 0) throw AdminRefusal("nothing_to_retry")
        retried += cause.id
        return cause.retryable
    }

    override suspend fun close(cause: AdminCause) {
        take()
        gone += cause.id
    }

    override suspend fun jobs(): AdminJobList {
        val all = board(language).jobs()
        val jobs = if (isQuiet) emptyList() else all
        return AdminJobList(jobs, jobs.count { it.state.hasFailed }, hasMore = false)
    }

    override suspend fun job(id: String): AdminJob {
        val job = board(language).jobs().firstOrNull { it.id == id } ?: throw CoreError.NotFound("job")
        return commands[id]?.let { job.copy(command = it, actions = emptySet()) } ?: job
    }

    override suspend fun ask(action: AdminJob.Action, job: AdminJob, key: String): AdminJob.Command {
        keys += key
        take()
        return AdminJob.Command(action, AdminJob.Command.State.DONE).also { commands[job.id] = it }
    }

    private fun <T> found(items: List<T>, text: String, names: (T) -> List<String?>) =
        items.filter { item -> text.isEmpty() || names(item).any { it?.contains(text, ignoreCase = true) == true } }
            .let { AdminFound(it, it.size) }

    private fun persons(language: String) = board(language).people().map { people[it.id]?.invoke(it) ?: it }

    private fun allChannels(language: String) = board(language).channels().map { channels[it.id]?.invoke(it) ?: it }

    override suspend fun people(text: String, language: String): AdminFound<AdminPerson> {
        asked += "people $text"
        return found(persons(language), text) { listOf(it.name, it.handle, it.email) }
    }

    override suspend fun channels(text: String, language: String): AdminFound<AdminChannel> =
        found(allChannels(language), text) { listOf(it.name, it.handle) }

    override suspend fun person(id: String, language: String) =
        persons(language).firstOrNull { it.id == id } ?: throw CoreError.NotFound("person")

    override suspend fun channel(id: String, language: String) =
        allChannels(language).firstOrNull { it.id == id } ?: throw CoreError.NotFound("channel")

    override suspend fun tiers(language: String) = board(language).tiers()

    override suspend fun change(action: AdminAccountAction, id: String, choice: String?, text: String?, email: String): AdminOutcome {
        sent += Sent(action, id, choice, text, email)
        take()
        if (outcome != AdminOutcome.DONE) return outcome
        when (action) {
            AdminAccountAction.WARN -> people[id] = { it.copy(warnings = it.warnings + 1) }
            AdminAccountAction.TIER -> people[id] = { it.copy(tierId = choice) }
            AdminAccountAction.BAN -> people[id] = { it.copy(isBanned = true) }
            AdminAccountAction.UNBAN -> people[id] = { it.copy(isBanned = false) }
            AdminAccountAction.VERIFY -> channels[id] = { it.copy(isVerified = true) }
            AdminAccountAction.UNVERIFY -> channels[id] = { it.copy(isVerified = false) }
            AdminAccountAction.SUSPEND -> channels[id] = { it.copy(isSuspended = true) }
            AdminAccountAction.RESTORE -> channels[id] = { it.copy(isSuspended = false) }
        }
        return outcome
    }

    override suspend fun alerts(reviewsOnly: Boolean): AdminAlerts {
        board(language)
        val reviews = setOf(AdminPushAlert.REVIEW_WAITING, AdminPushAlert.REVIEW_DECIDED)
        return if (reviewsOnly) {
            AdminAlerts(
                emptyMap(),
                pushes.filterKeys {
                    it in reviews
                }
            )
        } else {
            AdminAlerts(alerts.toMap(), pushes.toMap())
        }
    }

    override suspend fun set(alert: AdminPushAlert, on: Boolean, reviewsOnly: Boolean) {
        asked += "push ${alert.wire} $on${if (reviewsOnly) " reviews" else ""}"
        take()
        pushes[alert] = on
    }

    override suspend fun set(alert: AdminAlert, on: Boolean, language: String) {
        asked += "alert ${alert.wire} $on $language"
        take()
        alerts[alert] = on
    }
}
