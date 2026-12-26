package net.alummahnow.core.bridge.admin

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.SafeInput

/**
 * admin-api's queues, each read as it is on the web admin: what waits, one item, and the answer. Child-safety cases are left out or
 * withheld by the server; nothing here asks for them.
 */
class HttpAdminDecisions(private val http: AdminHttp, review: ReviewService) : AdminDecisionService {
    private val queues: Map<AdminDecision.Kind, AdminQueue> = mapOf(
        AdminDecision.Kind.VIDEOS to VideoQueue(review),
        AdminDecision.Kind.REPORTS to ReportQueue(http),
        AdminDecision.Kind.TEXT to TextQueue(http),
        AdminDecision.Kind.APPEALS to AppealQueue(http),
        AdminDecision.Kind.KIDS to KidsQueue(http),
        AdminDecision.Kind.ACCESS to AccessQueue(http),
        AdminDecision.Kind.APPROVALS to ApprovalQueue(http),
        AdminDecision.Kind.MESSAGES to MessageQueue(http),
        AdminDecision.Kind.CATEGORIES to CategoryQueue(http)
    )

    override suspend fun list(kind: AdminDecision.Kind, language: String) = queues.getValue(kind).list(language)

    override suspend fun detail(kind: AdminDecision.Kind, ref: String, language: String) = queues.getValue(kind).item(ref, language)

    override suspend fun video(item: AdminDecision): List<String> {
        val id = item.videoId.takeUnless { item.isHeld } ?: return emptyList()
        return http.get(VideoAddress.serializer(), "content/videos/*", listOf(id)).urls
    }

    override suspend fun decide(item: AdminDecision, answer: AdminAnswer, text: String?, choice: String?): AdminOutcome =
        queues.getValue(item.kind).decide(item, answer, text.filled(), choice)
}

/** One of admin-api's queues. */
internal interface AdminQueue {
    suspend fun list(language: String): AdminDecisionList

    suspend fun item(ref: String, language: String): AdminDecision

    suspend fun decide(item: AdminDecision, answer: AdminAnswer, text: String?, choice: String?): AdminOutcome

    companion object {
        /** How many of each kind are read; the page says when there are more. */
        const val LIMIT = 50

        /** Where the site shows it, after the language; null for what has no page of its own. */
        fun sitePath(type: String, id: String, parent: String? = null, parentType: String? = null): String? {
            val (place, ref) = when (type) {
                "comment" -> (parentType ?: "video") to parent
                "live_chat" -> "livestream" to parent
                else -> type to id
            }
            val page = PAGES[place] ?: return null
            return ref?.takeIf(SafeInput::isSafeId)?.let { "$page/$it" }
        }

        /** The address of a picture or a video, if it is a public https one. */
        fun address(address: String?): String? = address?.takeIf { it.startsWith("https://") && SafeInput.isSafeBrowserUrl(it) }

        /** An answer this kind of item does not have. */
        fun unknown(): Nothing = throw CoreError.NotFound("answer")

        private val PAGES =
            mapOf("video" to "video", "channel" to "channels", "playlist" to "playlist", "post" to "post", "livestream" to "live")
    }
}

/** Videos in review. The review page decides these itself: it holds the claim and the version. */
private class VideoQueue(private val review: ReviewService) : AdminQueue {
    override suspend fun list(language: String): AdminDecisionList {
        val page = review.queue(ReviewTab.ACTION_NEEDED, null, null)
        return AdminDecisionList(page.items.map(::decision), if (page.nextCursor == null) page.items.size else null)
    }

    override suspend fun item(ref: String, language: String) = decision(review.detail(ref).item)

    override suspend fun decide(item: AdminDecision, answer: AdminAnswer, text: String?, choice: String?): AdminOutcome =
        AdminQueue.unknown()

    private fun decision(item: ReviewItem) = AdminDecision(
        kind = AdminDecision.Kind.VIDEOS,
        ref = item.id,
        title = item.title.orEmpty(),
        what = "video",
        by = item.channelName.orEmpty(),
        reasons = listOfNotNull(item.topCategory?.let { "videos.$it" }),
        since = item.createdAt,
        due = item.slaDueAt,
        score = item.risk
    )
}

/** What people reported (`/api/moderation/queue`), one row for each thing. */
private class ReportQueue(private val http: AdminHttp) : AdminQueue {
    @Serializable
    private class Item(
        val type: String,
        val id: String,
        val takenDown: Boolean? = null,
        val title: String? = null,
        val parentId: String? = null,
        val parentType: String? = null,
        val channel: Named? = null,
        val owner: Named? = null
    )

    @Serializable
    private class Text(val description: String? = null, val reporter: Named? = null)

    @Serializable
    private class Machine(val topScore: Double? = null)

    @Serializable
    private class Group(
        val item: Item,
        val reportCount: Int,
        val reasons: Map<String, Int>? = null,
        val firstReportedAt: String? = null,
        val latest: Kept<Text>? = null,
        val ai: Machine? = null
    )

    @Serializable
    private class Page(val items: Kept<Group>, val total: Int? = null)

    @Serializable
    private class Outcome(val action: String, val available: Boolean)

    @Serializable
    private class Detail(val group: Group? = null, val item: Item, val open: Kept<Text>? = null, val outcomes: List<Outcome>? = null)

    override suspend fun list(language: String): AdminDecisionList {
        val query = listOf("sort" to "oldest", "page" to "1", "pageSize" to "${AdminQueue.LIMIT}")
        val page = http.get(Page.serializer(), "moderation/queue", query = query)
        return AdminDecisionList(page.items.rows.map { decision(it, it.item, it.latest?.rows.orEmpty()) }, page.total)
    }

    override suspend fun item(ref: String, language: String): AdminDecision {
        val found = http.get(Detail.serializer(), "moderation/queue/items/*/*", reported(ref))
        // Without open reports somebody else has decided it.
        val group = found.group ?: throw AdminRefusal("already_closed")
        val outcomes = found.outcomes.orEmpty().filter(Outcome::available).map(Outcome::action).toSet()
        return decision(group, found.item, found.open?.rows ?: group.latest?.rows.orEmpty(), outcomes)
    }

    private fun reported(ref: String): List<String> = ref.split('-', limit = 2).also {
        if (it.size < 2) throw CoreError.NotFound("report")
    }

    private fun decision(group: Group, item: Item, texts: List<Text>, outcomes: Set<String> = emptySet()): AdminDecision {
        val withheld = item.takenDown == true
        // A post cannot be hidden, so taking it down is its deletion.
        val isPost = item.type == "post"
        val takeDown = "removed" in outcomes || (isPost && "deleted" in outcomes)
        return AdminDecision(
            kind = AdminDecision.Kind.REPORTS,
            ref = "${item.type}-${item.id}",
            title = if (withheld) "" else item.title.orEmpty(),
            what = item.type,
            by = item.owner?.name.orEmpty(),
            place = if (item.type == "channel") null else item.channel?.name,
            reasons = group.reasons.orEmpty().entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                .map { "reports.${it.key}" },
            evidence = texts.mapNotNull { text -> text.description.filled()?.let { AdminDecision.Evidence(it, text.reporter?.name) } },
            since = AdminHttp.date(group.firstReportedAt),
            reports = group.reportCount,
            score = group.ai?.topScore,
            isWithheld = withheld,
            answers = listOfNotNull(
                AdminAnswer.TAKE_DOWN.takeIf { takeDown },
                AdminAnswer.LEAVE_UP.takeIf { "dismissed" in outcomes }
            ),
            moreAnswers = listOfNotNull(
                AdminAnswer.WARN.takeIf { "warning" in outcomes },
                AdminAnswer.BAN.takeIf { "banned" in outcomes },
                AdminAnswer.DELETE.takeIf { "deleted" in outcomes && !isPost }
            ),
            sitePath = if (withheld) null else AdminQueue.sitePath(item.type, item.id, item.parentId, item.parentType)
        )
    }

    override suspend fun decide(item: AdminDecision, answer: AdminAnswer, text: String?, choice: String?): AdminOutcome {
        val (type, id) = reported(item.ref)
        val action = when (answer) {
            AdminAnswer.TAKE_DOWN -> if (type == "post") "deleted" else "removed"
            AdminAnswer.LEAVE_UP -> "dismissed"
            AdminAnswer.WARN -> "warning"
            AdminAnswer.BAN -> "banned"
            AdminAnswer.DELETE -> "deleted"
            else -> AdminQueue.unknown()
        }
        http.send("POST", "moderation/queue/items/*/*/action", listOf(type, id), body = buildJsonObject { put("action", action) })
        return AdminOutcome.DONE
    }
}

/** A comment, post or chat message the text check stopped at, as two queues have it. */
@Serializable
private class TextItem(
    val id: String,
    val surface: String? = null,
    val subjectType: String? = null,
    val subjectId: String? = null,
    val subjectLabel: String? = null,
    val place: Place? = null,
    val author: Named? = null,
    val channel: Named? = null,
    val category: String? = null,
    val score: Double? = null,
    val state: String? = null,
    val canHide: Boolean? = null,
    val createdAt: String? = null,
    /** The words the flag is about, the check's sentence, and the text the flag was made on. */
    val quote: String? = null,
    val rationale: String? = null,
    val checkedText: String? = null
) {
    @Serializable
    class Place(val kind: String? = null, val id: String? = null, val name: String? = null)

    /** What was written, with the words the check marked: in the text it read when that was changed since. */
    fun evidence(now: String?): List<AdminDecision.Evidence> {
        val isEarlier = MarkedText.wasChanged(checkedText, now)
        val texts = if (isEarlier) listOfNotNull(checkedText) else listOfNotNull(now, checkedText)
        val text = texts.firstOrNull { MarkedText.of(it, quote) != null } ?: texts.firstOrNull() ?: quote ?: return emptyList()
        return listOfNotNull(
            AdminDecision.Evidence(text, quote = quote, said = rationale, isEarlier = isEarlier),
            // The text as it is now, which is what an answer hides or leaves up.
            now?.takeIf { isEarlier }?.let { AdminDecision.Evidence(it, isNow = true) }
        )
    }

    /** A post has its own page; a comment and a message are seen where they were written. */
    val sitePath: String?
        get() {
            val kind = place?.kind
            val placeId = place?.id
            if (subjectType != "post" && kind != null && placeId != null) return AdminQueue.sitePath(kind, placeId)
            return if (subjectType != null && subjectId != null) AdminQueue.sitePath(subjectType, subjectId) else null
        }
}

/** Comments, posts and chat (`/api/moderation/ai`). */
private class TextQueue(private val http: AdminHttp) : AdminQueue {
    @Serializable
    private class Page(val items: Kept<TextItem>, val total: Int? = null)

    @Serializable
    private class Content(val text: String? = null, val hidden: Boolean? = null, val canHide: Boolean? = null)

    @Serializable
    private class Detail(val content: Content? = null, val item: TextItem? = null)

    override suspend fun list(language: String): AdminDecisionList {
        val page = http.get(Page.serializer(), "moderation/ai/queue", query = listOf("tab" to "action", "limit" to "${AdminQueue.LIMIT}"))
        return AdminDecisionList(page.items.rows.map { decision(it, null, isWhole = false) }, page.total)
    }

    override suspend fun item(ref: String, language: String): AdminDecision {
        val found = http.get(Detail.serializer(), "moderation/ai/signals/*", listOf(ref))
        return decision(found.item ?: throw CoreError.NotFound("signal"), found.content, isWhole = true)
    }

    private fun decision(item: TextItem, content: Content?, isWhole: Boolean): AdminDecision {
        val words = content?.text ?: item.subjectLabel
        val canHide = content?.canHide ?: item.canHide ?: false
        val hidden = content?.hidden ?: (item.state == "hidden")
        return AdminDecision(
            kind = AdminDecision.Kind.TEXT,
            ref = item.id,
            title = item.subjectLabel ?: words.orEmpty(),
            what = item.surface,
            by = item.author?.name.orEmpty(),
            place = item.place?.name ?: item.channel?.name,
            reasons = listOfNotNull(item.category?.let { "text.$it" }),
            evidence = item.evidence(words),
            since = AdminHttp.date(item.createdAt),
            score = item.score,
            answers = when {
                !isWhole -> emptyList()
                hidden && canHide -> listOf(AdminAnswer.KEEP_HIDDEN, AdminAnswer.PUT_BACK)
                canHide -> listOf(AdminAnswer.HIDE, AdminAnswer.LEAVE_UP)
                else -> listOf(AdminAnswer.AGREE, AdminAnswer.LEAVE_UP)
            },
            seen = if (hidden) "hidden" else "visible",
            sitePath = item.sitePath
        )
    }

    override suspend fun decide(item: AdminDecision, answer: AdminAnswer, text: String?, choice: String?): AdminOutcome {
        val body = buildJsonObject {
            when (answer) {
                // Hiding it also records that the check was right.
                AdminAnswer.HIDE -> put("hidden", true)
                AdminAnswer.KEEP_HIDDEN, AdminAnswer.AGREE -> put("verdict", "agree")
                AdminAnswer.LEAVE_UP -> put("verdict", "disagree")
                AdminAnswer.PUT_BACK -> {
                    put("verdict", "disagree")
                    put("restore", true)
                }
                else -> AdminQueue.unknown()
            }
        }
        val part = if (answer == AdminAnswer.HIDE) "visibility" else "review"
        http.send("POST", "moderation/ai/signals/*/$part", listOf(item.ref), body = body)
        return AdminOutcome.DONE
    }
}

/** People who say the text check was wrong (`/api/moderation/appeals`). */
private class AppealQueue(private val http: AdminHttp) : AdminQueue {
    @Serializable
    private class Appeal(
        val id: String,
        val message: String? = null,
        val author: Named? = null,
        val createdAt: String? = null,
        val item: TextItem? = null
    )

    @Serializable
    private class Page(val items: Kept<Appeal>, val total: Int? = null)

    override suspend fun list(language: String): AdminDecisionList {
        val page = try {
            http.get(Page.serializer(), "moderation/appeals", query = listOf("tab" to "action", "limit" to "${AdminQueue.LIMIT}"))
        } catch (_: CoreError.NotFound) {
            // A server from before this queue.
            return AdminDecisionList(emptyList(), 0)
        }
        return AdminDecisionList(page.items.rows.map { decision(it, isWhole = false) }, page.total)
    }

    override suspend fun item(ref: String, language: String) =
        decision(http.get(Appeal.serializer(), "moderation/appeals/*", listOf(ref)), isWhole = true)

    private fun decision(appeal: Appeal, isWhole: Boolean): AdminDecision {
        val words = appeal.item?.subjectLabel
        return AdminDecision(
            kind = AdminDecision.Kind.APPEALS,
            ref = appeal.id,
            title = words ?: appeal.message.orEmpty(),
            what = appeal.item?.surface,
            by = appeal.author?.name.orEmpty(),
            place = appeal.item?.place?.name ?: appeal.item?.channel?.name,
            reasons = listOfNotNull(appeal.item?.category?.let { "text.$it" }),
            evidence = listOfNotNull(
                appeal.message?.let { AdminDecision.Evidence(it, appeal.author?.name) },
                words?.let { AdminDecision.Evidence(it) }
            ),
            since = AdminHttp.date(appeal.createdAt),
            score = appeal.item?.score,
            // Without its check the site can no longer show it again.
            answers = when {
                !isWhole -> emptyList()
                appeal.item == null -> listOf(AdminAnswer.KEEP_HIDDEN)
                else -> listOf(AdminAnswer.PUT_BACK, AdminAnswer.KEEP_HIDDEN)
            },
            sitePath = appeal.item?.sitePath
        )
    }

    override suspend fun decide(item: AdminDecision, answer: AdminAnswer, text: String?, choice: String?): AdminOutcome {
        val outcome = when (answer) {
            AdminAnswer.PUT_BACK -> "overturned"
            AdminAnswer.KEEP_HIDDEN -> "upheld"
            else -> AdminQueue.unknown()
        }
        http.send("POST", "moderation/appeals/*/decision", listOf(item.ref), body = buildJsonObject { put("outcome", outcome) })
        return AdminOutcome.DONE
    }
}
