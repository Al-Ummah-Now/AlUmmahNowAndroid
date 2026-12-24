package net.alummahnow.admin.board

import net.alummahnow.admin.R
import net.alummahnow.core.bridge.admin.AdminAccountAction
import net.alummahnow.core.bridge.admin.AdminAlert
import net.alummahnow.core.bridge.admin.AdminAlerts
import net.alummahnow.core.bridge.admin.AdminChannel
import net.alummahnow.core.bridge.admin.AdminChoice
import net.alummahnow.core.bridge.admin.AdminFound
import net.alummahnow.core.bridge.admin.AdminOutcome
import net.alummahnow.core.bridge.admin.AdminPerson
import net.alummahnow.core.bridge.admin.AdminPushAlert
import net.alummahnow.design.format.aunString

/** Whom or what an action is about. */
data class AccountTarget(val id: String, val name: String, val isChannel: Boolean) {
    constructor(person: AdminPerson) : this(person.id, person.name, isChannel = false)
    constructor(channel: AdminChannel) : this(channel.id, channel.name, isChannel = true)
}

/** Users and channels: the lists, one of each in full, and what is done to them. */
class PeopleModel(private val board: BoardContext) {
    val people: Fetched<AdminFound<AdminPerson>> = board.fetched()
    val channels: Fetched<AdminFound<AdminChannel>> = board.fetched()

    /** The site's tiers, read when somebody wants to change one. */
    val tiers: Fetched<List<AdminChoice>> = board.fetched()
    val action: ServerAction get() = board.action

    private val service = board.services.people
    private val persons = mutableMapOf<String, Fetched<AdminPerson>>()
    private val wholeChannels = mutableMapOf<String, Fetched<AdminChannel>>()

    /** What the lists were last asked for: people, then channels. */
    private val asked = mutableMapOf<Boolean, String>()

    /** Reads a list again. An answer to another text must not stay under this one when its own cannot be read. */
    suspend fun find(text: String, isChannels: Boolean) {
        if (!board.access.isModerator) return
        val isSame = asked[isChannels] == text
        asked[isChannels] = text
        if (isChannels) {
            channels.load(isSame) { service.channels(text, board.language) }
        } else {
            people.load(isSame) { service.people(text, board.language) }
        }
    }

    /** Whether the list shown answers this text. */
    fun hasFound(text: String, isChannels: Boolean): Boolean =
        asked[isChannels] == text && (if (isChannels) channels.value else people.value) != null

    fun person(id: String): Fetched<AdminPerson> = persons.getOrPut(id) { board.fetched() }

    fun channel(id: String): Fetched<AdminChannel> = wholeChannels.getOrPut(id) { board.fetched() }

    suspend fun loadPerson(id: String) = person(id).load { service.person(id, board.language) }

    suspend fun loadChannel(id: String) = channel(id).load { service.channel(id, board.language) }

    suspend fun loadTiers() {
        if (tiers.value == null) tiers.load { service.tiers(board.language) }
    }

    suspend fun reload() {
        persons.values.forEach { it.clear() }
        wholeChannels.values.forEach { it.clear() }
        tiers.clear()
        for ((isChannels, text) in asked.toMap()) find(text, isChannels)
    }

    /** What this account may do to a person or a channel; the server checks it again. */
    fun actions(person: AdminPerson): List<AdminAccountAction> = if (board.access.isAdmin) {
        listOf(
            AdminAccountAction.WARN,
            AdminAccountAction.TIER,
            if (person.isBanned) AdminAccountAction.UNBAN else AdminAccountAction.BAN
        )
    } else {
        listOf(AdminAccountAction.WARN)
    }

    fun actions(channel: AdminChannel): List<AdminAccountAction> = if (board.access.isAdmin) {
        listOf(
            if (channel.isVerified) AdminAccountAction.UNVERIFY else AdminAccountAction.VERIFY,
            if (channel.isSuspended) AdminAccountAction.RESTORE else AdminAccountAction.SUSPEND
        )
    } else {
        emptyList()
    }

    /** True once the server has taken it. */
    suspend fun change(wanted: AdminAccountAction, target: AccountTarget, choice: String?, text: String?): Boolean {
        val email = emailLanguage(target)
        val outcome = action.run(target.id, readAgain = { load(target) }) {
            service.change(wanted, target.id, choice, text, email)
        } ?: return false
        board.say {
            val done = if (outcome == AdminOutcome.SENT_FOR_APPROVAL) R.string.board_answer_sent_for_approval else wanted.words.done
            it.aunString(done, target.name)
        }
        load(target)
        for ((isChannels, words) in asked.toMap()) find(words, isChannels)
        return true
    }

    /** Theirs, or the one of this app when they never chose. */
    fun emailLanguage(target: AccountTarget): String = person(target.id).value?.whole?.emailLanguage ?: board.language

    private suspend fun load(target: AccountTarget) = if (target.isChannel) loadChannel(target.id) else loadPerson(target.id)
}

/** What this person is told about, in the app and by email. A switch moves only once the server has taken it. */
class AlertsModel(private val board: BoardContext) {
    val chosen: Fetched<AdminAlerts> = board.fetched()
    val action: ServerAction get() = board.action

    private val reviewsOnly get() = !board.access.isModerator

    suspend fun load() = chosen.load { board.services.alerts.alerts(reviewsOnly) }

    suspend fun set(alert: AdminAlert, on: Boolean) {
        action.run(alert.wire) { board.services.alerts.set(alert, on, board.language) } ?: return
        load()
    }

    suspend fun set(alert: AdminPushAlert, on: Boolean) {
        action.run(alert.id) { board.services.alerts.set(alert, on, reviewsOnly) } ?: return
        load()
    }
}
