package net.alummahnow.core.bridge.admin

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.SafeInput

/** admin-api's users and channels (`/api/content`) and the verified label (`/api/channels/:id/verification`). */
class HttpAdminPeople(private val http: AdminHttp) : AdminPeopleService {
    @Serializable
    private class Assignment(val tierId: String? = null)

    @Serializable
    private class Creator(val assignment: Assignment? = null)

    @Serializable
    private class Reason(val reason: String? = null)

    @Serializable
    private class Counts(val videos: Int? = null, val comments: Int? = null)

    /** From [creatorTier] on only of one person. */
    @Serializable
    private class User(
        val id: String,
        val displayName: String? = null,
        val userName: String? = null,
        val email: String? = null,
        val createdAt: String? = null,
        val isBanned: Boolean? = null,
        val warningCount: Int? = null,
        val creator: Creator? = null,
        val creatorTier: Assignment? = null,
        val ban: Reason? = null,
        val channels: Kept<Channel>? = null,
        val counts: Counts? = null,
        val emailLanguage: String? = null
    )

    @Serializable
    private class Stats(val videos: Int? = null)

    @Serializable
    private class Owner(val id: String, val displayName: String? = null, val userName: String? = null, val email: String? = null)

    /** From [stats] on only of one channel. */
    @Serializable
    private class Channel(
        val id: String,
        val name: String? = null,
        val nameLocalized: Words? = null,
        val handle: String? = null,
        val ownerId: String? = null,
        val ownerEmail: String? = null,
        val isVerified: Boolean? = null,
        val isSuspended: Boolean? = null,
        val isPrivate: Boolean? = null,
        val subscribers: Long? = null,
        val views: Long? = null,
        val createdAt: String? = null,
        val openReports: Int? = null,
        val stats: Stats? = null,
        val owner: Owner? = null,
        val suspension: Reason? = null
    )

    @Serializable
    private class Users(val items: Kept<User>, val total: Int)

    @Serializable
    private class Channels(val items: Kept<Channel>, val total: Int)

    @Serializable
    private class Tier(val id: String, val name: String, val nameAr: String? = null)

    @Serializable
    private class Tiers(val items: Kept<Tier>)

    /** The server refuses longer texts. */
    private fun query(text: String): List<Pair<String, String>> =
        listOfNotNull(text.trim().take(MAX_TEXT).filled()?.let { "q" to it }, "sort" to "newest", "pageSize" to "$PAGE_SIZE")

    override suspend fun people(text: String, language: String): AdminFound<AdminPerson> = coroutineScope {
        val tiers = async { tierNames(language) }
        val page = http.get(Users.serializer(), "content/users", query = query(text))
        val names = tiers.await()
        AdminFound(page.items.rows.map { person(it, names, language) }, page.total)
    }

    override suspend fun channels(text: String, language: String): AdminFound<AdminChannel> {
        val page = http.get(Channels.serializer(), "content/channels", query = query(text))
        return AdminFound(page.items.rows.map { channel(it, language) }, page.total)
    }

    override suspend fun person(id: String, language: String): AdminPerson = coroutineScope {
        val ids = ids(id)
        val tiers = async { tierNames(language) }
        val row = http.get(User.serializer(), "content/users/*", ids)
        person(row, tiers.await(), language)
    }

    override suspend fun channel(id: String, language: String) =
        channel(http.get(Channel.serializer(), "content/channels/*", ids(id)), language)

    override suspend fun tiers(language: String): List<AdminChoice> =
        // Without the counts, which read every profile.
        http.get(Tiers.serializer(), "content/creator-tiers", query = listOf("counts" to "0")).items.rows
            .map { AdminChoice(it.id, Words(it.name, it.nameAr).text(language) ?: it.id) }

    /** Without them a person still shows, with the tier's ID. */
    private suspend fun tierNames(language: String): Map<String, String> = try {
        tiers(language).associate { it.id to it.name }
    } catch (e: CoreError) {
        AunLog.w("admin", "no tier names", "type" to e.javaClass.simpleName)
        emptyMap()
    } catch (e: ReviewError) {
        AunLog.w("admin", "no tier names", "type" to e.javaClass.simpleName)
        emptyMap()
    }

    /** IDs arrive from links too, and become a step of a path. */
    private fun ids(id: String): List<String> = if (SafeInput.isSafeId(id)) listOf(id) else throw CoreError.NotFound("account")

    private fun person(row: User, tiers: Map<String, String>, language: String): AdminPerson {
        val handle = row.userName.filled()
        val tier = (row.creatorTier ?: row.creator?.assignment)?.tierId
        return AdminPerson(
            id = row.id,
            name = row.displayName.filled() ?: handle ?: row.id,
            handle = handle,
            email = row.email.filled(),
            joined = AdminHttp.date(row.createdAt),
            tier = tier?.let { tiers[it] ?: it },
            tierId = tier,
            isBanned = row.isBanned ?: false,
            warnings = row.warningCount ?: 0,
            whole = row.counts?.let { counts ->
                AdminPerson.Whole(
                    videos = counts.videos ?: 0,
                    comments = counts.comments ?: 0,
                    channels = row.channels?.rows.orEmpty().map { channel(it, language) },
                    banReason = row.ban?.reason.filled(),
                    emailLanguage = row.emailLanguage?.takeIf { it == "en" || it == "ar" }
                )
            }
        )
    }

    private fun channel(row: Channel, language: String): AdminChannel = AdminChannel(
        id = row.id,
        name = row.nameLocalized?.own(language) ?: row.name.filled() ?: row.id,
        handle = row.handle.filled(),
        subscribers = row.subscribers ?: 0,
        views = row.views ?: 0,
        isVerified = row.isVerified ?: false,
        isSuspended = row.isSuspended ?: false,
        isPrivate = row.isPrivate ?: false,
        openReports = row.openReports ?: 0,
        created = AdminHttp.date(row.createdAt),
        videos = row.stats?.videos,
        owner = owner(row),
        suspensionReason = row.suspension?.reason.filled()
    )

    private fun owner(row: Channel): AdminChannel.Owner? =
        row.owner?.let { AdminChannel.Owner(it.id, it.displayName.filled() ?: it.userName.filled() ?: it.id, it.email.filled()) }
            ?: row.ownerId?.let { AdminChannel.Owner(it, row.ownerEmail.filled() ?: it) }

    override suspend fun change(action: AdminAccountAction, id: String, choice: String?, text: String?, email: String): AdminOutcome {
        val (method, path) = when (action) {
            AdminAccountAction.WARN -> "POST" to "content/users/*/warnings"
            AdminAccountAction.TIER -> "PUT" to "content/users/*/creator-tier"
            AdminAccountAction.BAN -> "POST" to "content/users/*/ban"
            AdminAccountAction.UNBAN -> "POST" to "content/users/*/unban"
            AdminAccountAction.SUSPEND -> "POST" to "content/channels/*/suspend"
            AdminAccountAction.RESTORE -> "POST" to "content/channels/*/unsuspend"
            AdminAccountAction.VERIFY, AdminAccountAction.UNVERIFY -> "PUT" to "channels/*/verification"
        }
        val answer = http.send(method, path, ids(id), body = body(action, choice, text.filled(), email))
        // A tier may need a second person, by the site's own rules.
        return if (action == AdminAccountAction.TIER) AccessQueue.outcome(answer) else AdminOutcome.DONE
    }

    private fun body(action: AdminAccountAction, choice: String?, text: String?, email: String): JsonObject = buildJsonObject {
        require(choice != null || !action.isChosen) { "$action needs a choice" }
        require(text != null || action.text != AdminAccountAction.Need.ALWAYS) { "$action needs a reason" }
        when (action) {
            AdminAccountAction.WARN -> {
                put("reasonCode", choice)
                put("locale", email)
                text?.let { put("note", it) }
            }
            AdminAccountAction.TIER -> {
                put("tierId", choice)
                text?.let { put("reason", it) }
            }
            AdminAccountAction.BAN, AdminAccountAction.SUSPEND -> text?.let { put("reason", it) }
            AdminAccountAction.UNBAN, AdminAccountAction.RESTORE -> Unit
            AdminAccountAction.VERIFY, AdminAccountAction.UNVERIFY -> {
                put("verified", action == AdminAccountAction.VERIFY)
                put("reason", text)
                if (action == AdminAccountAction.VERIFY) put("kind", choice)
            }
        }
    }

    private companion object {
        const val PAGE_SIZE = 50
        const val MAX_TEXT = 200
    }
}
