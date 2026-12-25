package net.alummahnow.admin.board

import android.content.res.Resources
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import net.alummahnow.admin.R
import net.alummahnow.core.bridge.admin.AdminAnswer
import net.alummahnow.core.bridge.admin.AdminCheck
import net.alummahnow.core.bridge.admin.AdminDecision
import net.alummahnow.core.bridge.admin.AdminDecision.Kind
import net.alummahnow.core.bridge.admin.AdminDecisionList
import net.alummahnow.core.bridge.admin.AdminOutcome
import net.alummahnow.design.format.aunString

/** What the app says once something is done, in the reader's language. */
typealias BoardText = (Resources) -> String

/** What every part of the board shares: who asks, in which language, and where the answers go. */
class BoardContext(
    val services: BoardServices,
    val access: BoardAccess,
    var language: String,
    val scope: CoroutineScope,
    val clock: () -> Instant,
    val say: (BoardText) -> Unit,
    val onFailure: (AdminFailure) -> Unit
) {
    val action = ServerAction(onFailure)

    fun <T : Any> fetched(): Fetched<T> = Fetched(clock, onFailure)
}

/**
 * The queues a person decides: what waits of each kind, the item that is open, and the answer on its way. An item leaves the lists only
 * when the server has taken the answer.
 */
class DecisionsModel(private val board: BoardContext) {
    data class Unread(val kind: Kind, val failure: AdminFailure)

    /** Null shows every kind. */
    var kind by mutableStateOf<Kind?>(null)

    /** Chosen in the list where the item lies beside it. */
    var picked by mutableStateOf<String?>(null)
    val kinds: List<Kind> = board.access.kinds
    val checks: Fetched<List<AdminCheck>> = board.fetched()
    val action: ServerAction get() = board.action

    /** Told when something was decided: pages close, the counts are read again. */
    var onAnswered: (String) -> Unit = {}

    private val service = board.services.decisions
    private val lists: Map<Kind, Fetched<AdminDecisionList>> = kinds.associateWith { board.fetched() }

    /** Items read in full, by ID. */
    private val whole = mutableMapOf<String, Fetched<AdminDecision>>()

    /** Answered here, and so out of the lists until these are read again after the time given. */
    private val answered = mutableStateMapOf<String, Instant>()

    /** Every kind by itself, so a slow or broken one keeps nothing else from the page. */
    suspend fun load(ifOlderThan: Long = 0) = coroutineScope {
        kinds.filter { lists.getValue(it).isOlderThan(ifOlderThan) }.forEach { launch { load(it) } }
        if (checks.isOlderThan(ifOlderThan)) launch { loadChecks() }
    }

    suspend fun load(kind: Kind) {
        val list = lists[kind] ?: return
        // What was answered before this reading is no longer in the server's list; what is answered during it may be.
        val now = board.clock()
        val settled = answered.filter { (id, until) -> until <= now && id.startsWith("${kind.name.lowercase()}-") }.keys
        list.load { service.list(kind, board.language) }
        if (list.failure == null) settled.forEach(answered::remove)
    }

    suspend fun loadChecks(ifOlderThan: Long = 0) {
        if (checks.isOlderThan(ifOlderThan)) checks.load { board.services.checks.checks() }
    }

    suspend fun reload() {
        whole.values.forEach { it.clear() }
        lists.values.filter { it.value != null }.forEach { it.clear() }
        load()
    }

    /** The item in full; made when a page asks for it, so that the page can wait on it. */
    fun detail(id: String): Fetched<AdminDecision> = whole.getOrPut(id) { board.fetched() }

    suspend fun loadDetail(id: String) {
        val (kind, ref) = AdminDecision.parse(id) ?: listed(id)?.let { it.kind to it.ref } ?: return
        if (kind in kinds) detail(id).load { service.detail(kind, ref, board.language) }
    }

    private var watched: Pair<String, DecisionVideo>? = null

    /** The video of an item. There is one at a time: the one before it is closed. */
    fun video(id: String): DecisionVideo {
        watched?.let { (of, video) -> if (of == id) return video else video.close() }
        return DecisionVideo { detail(id).value?.let { service.video(it) }.orEmpty() }.also { watched = id to it }
    }

    fun stopWatching() {
        watched?.second?.close()
    }

    /** The row of an item, for its page to show at once. */
    fun listed(id: String): AdminDecision? = lists.values.firstNotNullOfOrNull { list -> list.value?.items?.firstOrNull { it.id == id } }

    private val shown: List<Kind> get() = kind?.let(::listOf) ?: kinds

    /** What waits of the chosen kind, the overdue first and then the longest wait. */
    val open: List<AdminDecision>
        get() {
            val now = board.clock()
            return shown.flatMap { lists[it]?.value?.items.orEmpty() }.filter { it.id !in answered }
                .sortedWith(compareBy({ !it.isLate(now) }, { it.since ?: Instant.MIN }))
        }

    /** The item beside the list: the chosen one, else the first. */
    val beside: AdminDecision? get() = open.let { items -> items.firstOrNull { it.id == picked } ?: items.firstOrNull() }

    /** Nothing has answered yet. */
    val isWaiting: Boolean get() = shown.all { lists[it]?.value == null && lists[it]?.failure == null }

    /** The shown kinds that could not be read, for a line above the others. */
    val failed: List<Unread> get() = shown.mapNotNull { kind -> lists[kind]?.failure?.let { Unread(kind, it) } }

    /** Why there is nothing at all to show, when every shown kind failed. */
    val failure: AdminFailure? get() = failed.takeIf { it.size == shown.size }?.firstOrNull()?.failure

    /** The server has more than what is listed. */
    val hasMore: Boolean get() = shown.any { lists[it]?.value?.hasMore == true }

    /** How many wait, as the server counts them; null until it has. */
    fun count(kind: Kind): Int? = lists[kind]?.value?.let { list ->
        maxOf(0, (list.total ?: list.items.size) - list.items.count { it.id in answered })
    }

    /** The count is of the first page only. */
    fun isAtLeast(kind: Kind): Boolean = lists[kind]?.value?.let { it.total == null } == true

    /** Why the item has no answers here, a code of [BoardCodes.CLOSED]; null when it has some. */
    fun closed(item: AdminDecision): String? = when {
        !board.access.mayAnswer(item.kind) -> "readOnly"
        item.answers.isEmpty() && item.moreAnswers.isEmpty() -> item.closed ?: "readOnly"
        else -> null
    }

    /**
     * True once the server has taken the answer. Until then, and when it refuses, everything stays as it was. A reply that was kept
     * although its email failed is taken too: written again, it would go out twice.
     */
    suspend fun answer(item: AdminDecision, answer: AdminAnswer, text: String? = null, choice: String? = null): Boolean {
        // Refused because it has changed: show it as it is now, next to why the answer did not count.
        val outcome = action.run(
            item.id,
            readAgain = {
                loadDetail(item.id)
                load(item.kind)
            }
        ) { service.decide(item, answer, text, choice) }
        if (outcome == null) return action.refusal?.name == "reply_not_sent"
        if (answer == AdminAnswer.SEND_AGAIN) {
            // Decides nothing: the message is shown as it is now, without the email that is on its way.
            board.say { it.aunString(answer.done, item.name(it)) }
            loadDetail(item.id)
            load(item.kind)
            return true
        }
        if (outcome == AdminOutcome.SENT_FOR_APPROVAL) {
            board.say { it.aunString(R.string.board_answer_sent_for_approval, item.name(it)) }
        } else {
            answered[item.id] = if (answer == AdminAnswer.REPLY) board.clock().plusSeconds(SENDING_SECONDS) else Instant.MIN
            whole.remove(item.id)
            board.say { it.aunString(answer.done, item.name(it)) }
        }
        onAnswered(item.id)
        board.scope.launch { load(item.kind) }
        return true
    }

    /** How a check is set; null until that is known. */
    fun state(check: AdminCheck.Kind): AdminCheck.State? = checks.value?.firstOrNull { it.kind == check }?.state

    suspend fun set(check: AdminCheck.Kind, state: AdminCheck.State) {
        // Read again after a refusal: it may have been changed although nothing came back.
        val now = action.run(check.name, readAgain = { loadChecks() }) { board.services.checks.set(check, state) } ?: return
        val all = checks.value.orEmpty().map { if (it.kind == check) now else it }
        checks.load { all }
        board.say { it.getString(R.string.board_checks_saved) }
    }

    companion object {
        /** A message counts as answered on the server only once the reply has been sent, which takes a moment. */
        const val SENDING_SECONDS = 60L
    }
}

/** Asked again before it counts: what takes something away from a person, or changes who holds something. */
internal fun AdminAnswer.isAskedAgain(item: AdminDecision): Boolean =
    this == AdminAnswer.TAKE_DOWN || this in item.moreAnswers || (this == AdminAnswer.APPROVE && item.kind == Kind.APPROVALS)

/** The server may want a sign-in from the last 15 minutes for these. */
internal fun AdminAnswer.mayNeedSignIn(item: AdminDecision): Boolean =
    this == AdminAnswer.BAN ||
        (this == AdminAnswer.APPROVE && item.kind == Kind.APPROVALS) ||
        (this == AdminAnswer.SUITABLE && item.isHeld)
