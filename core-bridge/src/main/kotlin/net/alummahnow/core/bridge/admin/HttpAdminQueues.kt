package net.alummahnow.core.bridge.admin

import java.math.BigDecimal
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.admin.AdminDecision.Unsent
import net.alummahnow.core.bridge.studio.core.o
import net.alummahnow.core.bridge.studio.core.obj
import net.alummahnow.core.bridge.studio.core.s

// The queues of requests, messages, categories and the kids check; the others are in HttpAdminDecisions.kt.

@Serializable
private class Category(val value: String, val label: Words, val retired: Boolean? = null, val kids: Boolean? = null) {
    fun choice(language: String) = AdminChoice(value, label.text(language) ?: value)
}

private const val MILLIS = 1000.0

/** Videos a check found not made for children (`/api/review/kids`). */
internal class KidsQueue(private val http: AdminHttp) : AdminQueue {
    @Serializable
    private class Reason(val code: String, val quote: String? = null, val atMs: Double? = null)

    /** The detail's. */
    @Serializable
    private class Video(
        val title: String? = null,
        val titleLocalized: Words? = null,
        val thumbnailUrl: String? = null,
        val ageRestricted: Boolean? = null
    )

    /** [restricted]: sent to child safety, and this account may not see more. */
    @Serializable
    private class Row(
        val videoId: String,
        val contentKey: String? = null,
        val reasons: Kept<Reason>? = null,
        val title: String? = null,
        val titleLocalized: Words? = null,
        val thumbnailUrl: String? = null,
        val channelName: String? = null,
        val restricted: Boolean? = null,
        val held: Boolean? = null,
        val askedAt: Double? = null,
        val updatedAt: Double? = null,
        val video: Video? = null,
        val categories: List<Category>? = null
    ) {
        /** In the reader's language if it has one there. */
        fun title(language: String): String {
            val own = video?.titleLocalized?.own(language) ?: titleLocalized?.own(language)
            return own ?: video?.title ?: title.orEmpty()
        }
    }

    @Serializable
    private class Page(val items: Kept<Row>, val total: Int? = null)

    override suspend fun list(language: String): AdminDecisionList {
        val query = listOf("view" to "decide", "limit" to "${AdminQueue.LIMIT}", "offset" to "0")
        val page = http.get(Page.serializer(), "review/kids", query = query)
        return AdminDecisionList(page.items.rows.map { decision(it, language, isWhole = false) }, page.total)
    }

    override suspend fun item(ref: String, language: String) =
        decision(http.get(Row.serializer(), "review/kids/*", listOf(ref)), language, isWhole = true)

    private fun decision(item: Row, language: String, isWhole: Boolean): AdminDecision {
        val restricted = item.restricted == true
        val isHeld = restricted || item.held == true
        val reasons = item.reasons?.rows.orEmpty()
        // A held video is a senior reviewer's; the server says the same to anyone else.
        val canAnswer = isWhole && !restricted && item.contentKey != null
        return AdminDecision(
            kind = AdminDecision.Kind.KIDS,
            ref = item.videoId,
            title = if (restricted) "" else item.title(language),
            what = "video",
            by = item.channelName.orEmpty(),
            reasons = reasons.map { "kids.${it.code}" }.distinct(),
            evidence = reasons.filter { it.quote.filled() != null || it.atMs != null }.map { reason ->
                val seconds = reason.atMs?.let { (it / MILLIS).toLong() }
                AdminDecision.Evidence(reason.quote.orEmpty(), seconds = seconds, reason = "kids.${reason.code}")
            },
            since = AdminHttp.date(item.askedAt ?: item.updatedAt),
            isWithheld = restricted,
            isHeld = isHeld,
            videoId = item.videoId.takeIf { isWhole && !isHeld },
            answers = listOfNotNull(
                AdminAnswer.SUITABLE.takeIf { canAnswer && item.video?.ageRestricted != true },
                AdminAnswer.NOT_SUITABLE.takeIf { canAnswer }
            ),
            moreAnswers = if (canAnswer) listOf(AdminAnswer.CHECK_AGAIN, AdminAnswer.CHOOSE_OTHER) else emptyList(),
            choices = item.categories.orEmpty().filter { it.kids != true && it.retired != true }.map { it.choice(language) },
            closed = "senior".takeIf { isWhole && restricted },
            seen = item.contentKey,
            picture = AdminQueue.address(item.video?.thumbnailUrl ?: item.thumbnailUrl).takeUnless { isHeld },
            sitePath = AdminQueue.sitePath("video", item.videoId).takeUnless { restricted }
        )
    }

    override suspend fun decide(item: AdminDecision, answer: AdminAnswer, text: String?, choice: String?): AdminOutcome {
        val (part, body) = when (answer) {
            AdminAnswer.SUITABLE, AdminAnswer.NOT_SUITABLE -> "decision" to buildJsonObject {
                put("suitable", answer == AdminAnswer.SUITABLE)
                put("contentKey", item.seen.orEmpty())
            }
            AdminAnswer.CHECK_AGAIN -> "recheck" to null
            AdminAnswer.CHOOSE_OTHER -> "move" to buildJsonObject { put("category", choice ?: AdminQueue.unknown()) }
            else -> AdminQueue.unknown()
        }
        http.send("POST", "review/kids/*/$part", listOf(item.ref), body = body)
        return AdminOutcome.DONE
    }
}

/** People who ask to publish (`/api/content/tier-requests`). */
internal class AccessQueue(private val http: AdminHttp) : AdminQueue {
    @Serializable
    private class Request(
        val id: String,
        val name: String? = null,
        val about: String? = null,
        val status: String? = null,
        val createdAt: String? = null,
        val displayName: String? = null,
        val userName: String? = null,
        val tierName: String? = null,
        val tierNameAr: String? = null,
        val currentTierName: String? = null,
        val currentTierNameAr: String? = null
    )

    @Serializable
    private class Page(val items: Kept<Request>, val pending: Int? = null)

    @Serializable
    private class Detail(val request: Request)

    override suspend fun list(language: String): AdminDecisionList {
        val query = listOf("filter" to "pending", "pageSize" to "${AdminQueue.LIMIT}")
        val page = http.get(Page.serializer(), "content/tier-requests", query = query)
        return AdminDecisionList(page.items.rows.map { decision(it, language, isWhole = false) }, page.pending)
    }

    override suspend fun item(ref: String, language: String) =
        decision(http.get(Detail.serializer(), "content/tier-requests/*", listOf(ref)).request, language, isWhole = true)

    private fun decision(request: Request, language: String, isWhole: Boolean): AdminDecision {
        val isOpen = isWhole && request.status == "pending"
        return AdminDecision(
            kind = AdminDecision.Kind.ACCESS,
            ref = request.id,
            title = request.displayName.filled() ?: request.name.filled() ?: request.userName.filled().orEmpty(),
            by = request.userName?.let { "@$it" }.orEmpty(),
            place = Words(request.currentTierName, request.currentTierNameAr).text(language),
            evidence = listOfNotNull(request.about.filled()?.let { AdminDecision.Evidence(it) }),
            since = AdminHttp.date(request.createdAt),
            proposal = Words(request.tierName, request.tierNameAr).text(language),
            answers = if (isOpen) listOf(AdminAnswer.APPROVE, AdminAnswer.DECLINE) else emptyList(),
            closed = "decided".takeIf { isWhole && !isOpen }
        )
    }

    override suspend fun decide(item: AdminDecision, answer: AdminAnswer, text: String?, choice: String?): AdminOutcome {
        val (part, body) = when (answer) {
            AdminAnswer.APPROVE -> "approve" to null
            AdminAnswer.DECLINE -> "decline" to buildJsonObject { put("reason", text) }
            else -> AdminQueue.unknown()
        }
        return outcome(http.send("POST", "content/tier-requests/*/$part", listOf(item.ref), body = body))
    }

    companion object {
        /** The site's rules may want a second person for a new tier. */
        fun outcome(answer: JsonElement): AdminOutcome =
            if (answer.obj()?.o("result")?.s("status") == "pending_approval") AdminOutcome.SENT_FOR_APPROVAL else AdminOutcome.DONE
    }
}

/** Changes that wait for a second person (`/api/workflows/requests`). */
internal class ApprovalQueue(private val http: AdminHttp) : AdminQueue {
    @Serializable
    private class Can(val approve: Boolean? = null, val reject: Boolean? = null, val blocks: List<String>? = null)

    /** [fields] to [can] are the detail's. */
    @Serializable
    private class Request(
        val id: String,
        val title: Words,
        val proposedBy: String? = null,
        val proposedAt: String? = null,
        val expiresAt: String? = null,
        val fields: Kept<Field>? = null,
        val reason: String? = null,
        val version: Int? = null,
        val can: Can? = null
    )

    @Serializable
    private class Page(val items: Kept<Request>, val next: String? = null)

    @Serializable
    private class Names(val users: Map<String, Named>)

    @Serializable
    private class Field(
        val key: String,
        val label: Words,
        val kind: String,
        val before: JsonElement = JsonNull,
        val after: JsonElement = JsonNull,
        val currency: String? = null,
        val enumLabels: Map<String, Words>? = null
    ) {
        val isShown: Boolean get() = kind == "secret" || kind == "person" || before != after
        val people: List<String> get() = if (kind == "person") before.texts + after.texts else emptyList()

        /** [names] are of the accounts the value has only the IDs of. */
        fun value(value: JsonElement, language: String, names: Map<String, String>): AdminDecision.Value {
            if (value is JsonNull) return AdminDecision.Value.None
            val plain = (value as? JsonPrimitive)?.takeUnless { it.isString }
            val number = plain?.doubleOrNull
            val date = if (kind == "date") AdminHttp.date(value.texts.firstOrNull()) else null
            return when {
                kind == "secret" -> AdminDecision.Value.Secret
                kind == "bool" && plain?.booleanOrNull != null -> AdminDecision.Value.Flag(plain.booleanOrNull == true)
                number != null -> number(number)
                date != null -> AdminDecision.Value.Date(date)
                else -> words(value.texts, language, names)
            }
        }

        private fun number(number: Double): AdminDecision.Value = when (kind) {
            "money" -> {
                // In the currency's smallest unit.
                val code = currency ?: "USD"
                AdminDecision.Value.Money(BigDecimal.valueOf(number).movePointLeft(decimals(code)), code)
            }
            "percent" -> AdminDecision.Value.Percent(number / PERCENT)
            "bps" -> AdminDecision.Value.Percent(number / BASIS_POINTS)
            else -> AdminDecision.Value.Number(number)
        }

        private fun words(texts: List<String>, language: String, names: Map<String, String>): AdminDecision.Value {
            if (texts.isEmpty()) return AdminDecision.Value.None
            val words = texts.map { if (kind == "person") names[it] ?: "…" else enumLabels?.get(it)?.text(language) ?: it }
            return AdminDecision.Value.Text(words.joinToString(if (language == "ar") "، " else ", "))
        }
    }

    override suspend fun list(language: String): AdminDecisionList {
        val query = listOf("view" to "waiting", "limit" to "${AdminQueue.LIMIT}")
        val page = http.get(Page.serializer(), "workflows/requests", query = query)
        val names = names(page.items.rows.mapNotNull { it.proposedBy })
        return AdminDecisionList(
            page.items.rows.map { decision(it, language, names, isWhole = false) },
            if (page.next == null) page.items.rows.size else null
        )
    }

    override suspend fun item(ref: String, language: String): AdminDecision {
        val request = http.get(Request.serializer(), "workflows/requests/*", listOf(ref))
        val people = request.fields?.rows.orEmpty().flatMap(Field::people) + listOfNotNull(request.proposedBy)
        return decision(request, language, names(people), isWhole = true)
    }

    /** Names for account IDs; without them the page still says what would change. */
    private suspend fun names(ids: List<String>): Map<String, String> {
        val wanted = ids.filter { it != "system" && it.isNotEmpty() }.distinct().take(MAX_NAMES)
        if (wanted.isEmpty()) return emptyMap()
        val body = buildJsonObject { putJsonArray("users") { wanted.forEach { add(JsonPrimitive(it)) } } }
        return try {
            val names = AdminHttp.decode(Names.serializer(), http.send("POST", "names", body = body))
            names.users.mapNotNull { (id, user) -> user.name?.let { id to it } }.toMap()
        } catch (e: CoreError) {
            AunLog.w("admin", "no names", "type" to e.javaClass.simpleName)
            emptyMap()
        } catch (_: ReviewError.Offline) {
            emptyMap()
        }
    }

    private fun decision(request: Request, language: String, names: Map<String, String>, isWhole: Boolean): AdminDecision {
        val answers = listOfNotNull(
            AdminAnswer.APPROVE.takeIf { request.can?.approve == true },
            AdminAnswer.DECLINE.takeIf { request.can?.reject == true }
        )
        return AdminDecision(
            kind = AdminDecision.Kind.APPROVALS,
            ref = request.id,
            title = request.title.text(language).orEmpty(),
            by = request.proposedBy?.let(names::get).orEmpty(),
            evidence = listOfNotNull(request.reason.filled()?.let { AdminDecision.Evidence(it) }),
            changes = request.fields?.rows.orEmpty().filter(Field::isShown).map {
                AdminDecision.Change(
                    it.label.text(language) ?: it.key,
                    it.value(it.before, language, names),
                    it.value(it.after, language, names)
                )
            },
            since = AdminHttp.date(request.proposedAt),
            due = AdminHttp.date(request.expiresAt),
            answers = answers,
            closed = if (isWhole && answers.isEmpty()) request.can?.blocks?.firstOrNull() ?: "decided" else null,
            seen = request.version?.toString()
        )
    }

    override suspend fun decide(item: AdminDecision, answer: AdminAnswer, text: String?, choice: String?): AdminOutcome {
        val version = item.seen?.toIntOrNull() ?: AdminQueue.unknown()
        val part = when (answer) {
            AdminAnswer.APPROVE -> "approve"
            AdminAnswer.DECLINE -> "reject"
            else -> AdminQueue.unknown()
        }
        val body = buildJsonObject {
            put("version", version)
            if (answer == AdminAnswer.DECLINE) put("reason", text.orEmpty())
        }
        http.send("POST", "workflows/requests/*/$part", listOf(item.ref), body = body)
        return AdminOutcome.DONE
    }

    private companion object {
        const val PERCENT = 100
        const val BASIS_POINTS = 10_000
        const val MAX_NAMES = 100
        const val USUAL_DECIMALS = 2
        const val THREE_DECIMALS = 3
        val WHOLE = setOf("JPY", "KRW", "VND", "CLP", "ISK", "UGX", "XAF", "XOF", "PYG", "RWF")
        val THOUSANDTHS = setOf("KWD", "BHD", "OMR", "JOD", "IQD", "TND", "LYD")

        fun decimals(code: String): Int = when (code) {
            in WHOLE -> 0
            in THOUSANDTHS -> THREE_DECIMALS
            else -> USUAL_DECIMALS
        }

        val JsonElement.texts: List<String>
            get() = when (this) {
                is JsonNull, is JsonObject -> emptyList()
                is JsonArray -> flatMap { it.texts }
                is JsonPrimitive -> when {
                    isString -> listOfNotNull(content.takeIf(String::isNotEmpty))
                    booleanOrNull != null -> emptyList()
                    else -> listOf(longOrNull?.toString() ?: content)
                }
            }
    }
}

/** What people wrote to the site (`/api/contact`). */
internal class MessageQueue(private val http: AdminHttp) : AdminQueue {
    @Serializable
    private class Row(
        val id: String,
        val topic: String? = null,
        val name: String? = null,
        val excerpt: String? = null,
        val createdAt: String? = null,
        val sendFailed: Boolean? = null
    )

    @Serializable
    private class Page(val items: Kept<Row>, val total: Int? = null)

    @Serializable
    @Suppress("ConstructorParameterNaming") // the server's own names
    private class Message(
        val id: String,
        val status: String? = null,
        val topic: String? = null,
        val name: String? = null,
        val message: String? = null,
        val created_at: String? = null,
        val notify_status: String? = null,
        val ack_status: String? = null
    )

    @Serializable
    @Suppress("ConstructorParameterNaming") // the server's own names
    private class Note(val id: String? = null, val kind: String? = null, val body: String? = null, val email_status: String? = null)

    @Serializable
    private class Thread(val message: Message, val notes: Kept<Note>? = null) {
        /** The emails that failed, what the sender waits for first. */
        val unsent: List<Unsent>
            get() = notes?.rows.orEmpty().filter { it.kind == "reply" && it.email_status == FAILED && it.id != null }
                .map { Unsent(Unsent.Email.REPLY, it.id) } +
                listOfNotNull(
                    Unsent(Unsent.Email.ACK).takeIf { message.ack_status == FAILED },
                    Unsent(Unsent.Email.NOTIFY).takeIf { message.notify_status == FAILED }
                )
    }

    override suspend fun list(language: String): AdminDecisionList {
        val page = http.get(Page.serializer(), "contact/queue", query = listOf("tab" to "action", "limit" to "${AdminQueue.LIMIT}"))
        val items = page.items.rows.map {
            AdminDecision(
                kind = AdminDecision.Kind.MESSAGES,
                ref = it.id,
                title = it.excerpt.orEmpty(),
                by = it.name.orEmpty(),
                reasons = listOfNotNull(it.topic?.let { topic -> "messages.$topic" }),
                since = AdminHttp.date(it.createdAt),
                isUnsent = it.sendFailed == true
            )
        }
        return AdminDecisionList(items, page.total)
    }

    override suspend fun item(ref: String, language: String): AdminDecision {
        val thread = http.get(Thread.serializer(), "contact/messages/*", listOf(ref))
        val message = thread.message
        val words = message.message.orEmpty()
        val isOpen = (message.status ?: "open") in setOf("open", "in_progress")
        // Closed, it is settled whatever became of its emails.
        val unsent = if (isOpen || message.status == "replied") thread.unsent else emptyList()
        return AdminDecision(
            kind = AdminDecision.Kind.MESSAGES,
            ref = message.id,
            title = words.lineSequence().firstOrNull(String::isNotBlank).orEmpty().take(MAX_TITLE),
            by = message.name.orEmpty(),
            reasons = listOfNotNull(message.topic?.let { "messages.$it" }),
            // With what staff wrote after it, so nobody answers twice.
            evidence = listOf(AdminDecision.Evidence(words, message.name)) +
                thread.notes?.rows.orEmpty().mapNotNull { note -> note.body?.let { AdminDecision.Evidence(it) } },
            since = AdminHttp.date(message.created_at),
            answers = when {
                isOpen -> listOf(AdminAnswer.REPLY, AdminAnswer.CLOSE)
                unsent.isNotEmpty() -> listOf(AdminAnswer.CLOSE)
                else -> emptyList()
            },
            moreAnswers = if (isOpen) listOf(AdminAnswer.SPAM) else emptyList(),
            closed = if (isOpen || unsent.isNotEmpty()) null else "decided",
            isUnsent = unsent.isNotEmpty(),
            unsent = unsent
        )
    }

    override suspend fun decide(item: AdminDecision, answer: AdminAnswer, text: String?, choice: String?): AdminOutcome {
        when (answer) {
            AdminAnswer.REPLY -> {
                val body = buildJsonObject { put("body", text ?: AdminQueue.unknown()) }
                val sent = http.send("POST", "contact/messages/*/reply", listOf(item.ref), body = body)
                // The reply is kept, but its email could not be handed over: it can be sent again.
                if (sent.obj()?.o("result")?.o("note")?.s("email_status") == FAILED) throw AdminRefusal("reply_not_sent")
            }
            AdminAnswer.CLOSE, AdminAnswer.SPAM -> {
                val body = buildJsonObject { put("status", if (answer == AdminAnswer.CLOSE) "closed" else "spam") }
                http.send("PATCH", "contact/messages/*", listOf(item.ref), body = body)
            }
            AdminAnswer.SEND_AGAIN -> item.unsent.forEach { unsent ->
                val body = buildJsonObject {
                    put("kind", unsent.email.name.lowercase())
                    unsent.note?.let { put("noteId", it) }
                }
                http.send("POST", "contact/messages/*/retry", listOf(item.ref), body = body)
            }
            else -> AdminQueue.unknown()
        }
        return AdminOutcome.DONE
    }

    private companion object {
        const val MAX_TITLE = 120
        const val FAILED = "failed"
    }
}

/** Categories the site suggests for videos (`/api/category-suggestions`). */
internal class CategoryQueue(private val http: AdminHttp) : AdminQueue {
    @Serializable
    private class Video(val title: String? = null, val thumbnailUrl: String? = null, val channelName: String? = null)

    @Serializable
    private class Suggestion(
        val videoId: String,
        val category: String? = null,
        val confidence: Double? = null,
        val updatedAt: Double? = null,
        val video: Video? = null
    )

    @Serializable
    private class Page(val items: Kept<Suggestion>, val total: Int? = null, val canEdit: Boolean? = null)

    @Serializable
    private class Categories(val categories: Kept<Category>)

    @Serializable
    private class Done(val ok: Boolean? = null)

    /** One result per video. */
    @Serializable
    private class Changed(val results: List<Done>? = null)

    override suspend fun list(language: String): AdminDecisionList {
        val known = http.get(Categories.serializer(), "video-categories").categories.rows
        val choices = known.filter { it.retired != true }.map { it.choice(language) }
        val query = listOf("view" to "review", "limit" to "${AdminQueue.LIMIT}", "offset" to "0")
        val page = http.get(Page.serializer(), "category-suggestions", query = query)
        return AdminDecisionList(page.items.rows.map { decision(it, choices, canEdit = page.canEdit == true) }, page.total)
    }

    private fun decision(item: Suggestion, choices: List<AdminChoice>, canEdit: Boolean) = AdminDecision(
        kind = AdminDecision.Kind.CATEGORIES,
        ref = item.videoId,
        title = item.video?.title.orEmpty(),
        what = "video",
        by = item.video?.channelName.orEmpty(),
        since = AdminHttp.date(item.updatedAt),
        score = item.confidence,
        proposal = item.category?.let { value -> choices.firstOrNull { it.id == value }?.name ?: value },
        answers = listOfNotNull(
            AdminAnswer.ACCEPT.takeIf { canEdit && item.category != null },
            AdminAnswer.CHOOSE_OTHER.takeIf { canEdit }
        ),
        choices = choices,
        closed = if (canEdit) null else "adminsOnly",
        picture = AdminQueue.address(item.video?.thumbnailUrl),
        sitePath = AdminQueue.sitePath("video", item.videoId)
    )

    /** There is no request for one suggestion: the list has everything about it. */
    override suspend fun item(ref: String, language: String) =
        list(language).items.firstOrNull { it.ref == ref } ?: throw CoreError.NotFound("suggestion")

    override suspend fun decide(item: AdminDecision, answer: AdminAnswer, text: String?, choice: String?): AdminOutcome {
        val body = buildJsonObject {
            putJsonArray("videoIds") { add(JsonPrimitive(item.ref)) }
            if (answer == AdminAnswer.CHOOSE_OTHER) put("category", choice ?: AdminQueue.unknown())
        }
        val part = when (answer) {
            AdminAnswer.ACCEPT -> "accept"
            AdminAnswer.CHOOSE_OTHER -> "set"
            else -> AdminQueue.unknown()
        }
        val changed = AdminHttp.decode(Changed.serializer(), http.send("POST", "category-suggestions/$part", body = body))
        if (changed.results?.firstOrNull()?.ok != true) throw AdminRefusal("conflict")
        return AdminOutcome.DONE
    }
}
