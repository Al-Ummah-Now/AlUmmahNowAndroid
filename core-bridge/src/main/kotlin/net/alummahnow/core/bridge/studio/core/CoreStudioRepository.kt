package net.alummahnow.core.bridge.studio.core

import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.alummahnow.core.ApiClient
import net.alummahnow.core.AunException
import net.alummahnow.core.PathCall
import net.alummahnow.core.SuggestionKind
import net.alummahnow.core.SuggestionQuery
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.attestation.NativeProofProvider
import net.alummahnow.core.bridge.attestation.NoNativeProof
import net.alummahnow.core.bridge.attestation.withNativeProof
import net.alummahnow.core.bridge.studio.AccountStanding
import net.alummahnow.core.bridge.studio.AnalyticsRange
import net.alummahnow.core.bridge.studio.AnalyticsWindow
import net.alummahnow.core.bridge.studio.BulkChanges
import net.alummahnow.core.bridge.studio.BulkResult
import net.alummahnow.core.bridge.studio.ChannelAnalytics
import net.alummahnow.core.bridge.studio.ChannelRole
import net.alummahnow.core.bridge.studio.CommentModeration
import net.alummahnow.core.bridge.studio.CommentReportReason
import net.alummahnow.core.bridge.studio.CommentsSummary
import net.alummahnow.core.bridge.studio.ContentCounts
import net.alummahnow.core.bridge.studio.ContentPage
import net.alummahnow.core.bridge.studio.ContentQuery
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.CreatorAccess
import net.alummahnow.core.bridge.studio.HeldComment
import net.alummahnow.core.bridge.studio.ReprocessOutcome
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.StudioError
import net.alummahnow.core.bridge.studio.StudioPlaylist
import net.alummahnow.core.bridge.studio.StudioRepository
import net.alummahnow.core.bridge.studio.StudioSuggestion
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.core.bridge.studio.VideoEdit
import net.alummahnow.core.bridge.studio.VideoStat

/**
 * [StudioRepository] over aun-core's `ApiClient` (auth, refresh on 401, retries). Studio routes that
 * are not in Core's pinned OpenAPI document go through `request_path`.
 *
 * [client] returns the client bound to the active account (a new one after an account switch).
 *
 * Several calls catch a 404 on purpose: it means the server predates a Studio route (for example
 * `/content` from AlUmmahNow#483), and the call falls back to an older route or reports
 * [StudioError.NotSupported]. That is why swallowed exceptions are allowed here.
 */
@Suppress("SwallowedException")
class CoreStudioRepository(
    private val client: () -> ApiClient,
    private val proofs: NativeProofProvider = NoNativeProof,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val today: () -> LocalDate = { LocalDate.now(zone()) },
    private val executePath: suspend (PathCall) -> String = { call -> client().requestPath(call).body }
) : StudioRepository {

    private suspend fun call(
        method: String,
        path: String,
        params: Map<String, String> = emptyMap(),
        query: Map<String, String> = emptyMap(),
        body: JsonObject? = null,
        channelId: String? = null,
        idempotent: Boolean = false
    ): String = withContext(Dispatchers.IO) {
        // One idempotency key per logical call, so a retry with a fresh attestation proof is the same write.
        val idempotencyKey = if (idempotent) UUID.randomUUID().toString() else null
        coreCall {
            withNativeProof(proofs, method, ::isNativeProofRequired) { proofHeaders ->
                executePath(
                    PathCall(
                        method = method,
                        pathTemplate = path,
                        pathParams = params,
                        query = query.filterValues { it.isNotEmpty() },
                        headers = channelId?.let { mapOf("channelId" to it) }.orEmpty() + proofHeaders,
                        bodyJson = body?.toString(),
                        idempotencyKey = idempotencyKey,
                        authRequired = true
                    )
                )
            }
        }
    }

    /** Like [call], but a 404 for the route itself means the server predates this feature. */
    private suspend fun callNew(feature: String, block: suspend () -> String): String = try {
        block()
    } catch (e: CoreError.NotFound) {
        AunLog.w("studio", "route missing", "feature" to feature)
        throw StudioError.NotSupported(feature)
    }

    override suspend fun channels(): List<StudioChannel> = try {
        StudioMappers.channels(call("GET", "/api/channels/access"))
    } catch (e: CoreError.NotFound) {
        // Legacy fallback before /api/channels/access shipped: scope=mine only lists owned channels.
        StudioMappers.channels(call("GET", "/api/channels", query = mapOf("scope" to "mine", "limit" to "100")))
            .map { if (it.role == ChannelRole.UNKNOWN) it.copy(role = ChannelRole.OWNER) else it }
    }

    override suspend fun creatorAccess(): CreatorAccess =
        StudioMappers.creatorAccess(call("GET", "/api/me/creator"))

    override suspend fun createChannel(name: String): StudioChannel {
        val body = orRefusal {
            call("POST", "/api/channels", body = buildJsonObject { put("name", name.trim()) }, idempotent = true)
        }
        return StudioMappers.createdChannel(body) ?: throw CoreError.Decode(IllegalStateException("The new channel has no id"))
    }

    private inline fun <T> orRefusal(block: () -> T): T = try {
        block()
    } catch (e: CoreError) {
        throw channelRefusal(e)
    } catch (e: StudioError) {
        throw channelRefusal(e)
    }

    override suspend fun accountStanding(): AccountStanding = try {
        call("GET", "/api/profile")
        AccountStanding.GOOD
    } catch (e: CoreError.NotFound) {
        AccountStanding.NO_PROFILE
    } catch (e: CoreError) {
        restriction(e) ?: throw e
    } catch (e: StudioError) {
        restriction(e) ?: throw e
    }

    private fun restriction(e: Throwable): AccountStanding? = when (forbiddenCode(e)) {
        VIDEOS_BANNED -> AccountStanding.SUSPENDED
        VIDEOS_PENDING_DELETION -> AccountStanding.PENDING_DELETION
        else -> null
    }

    override suspend fun acceptCreatorTerms(version: String) {
        try {
            call("POST", "/api/me/creator/terms", body = buildJsonObject { put("version", version) })
        } catch (e: CoreError.Http) {
            // The route's only 409. The core keeps neither its code nor its currentVersion (AlUmmahNowCore#61).
            if (e.code == HTTP_CONFLICT) throw StudioError.TermsChanged() else throw e
        }
    }

    override suspend fun features(channelId: String?): UserFeatures =
        StudioMappers.features(call("GET", "/api/me/features", query = channelId?.let { mapOf("channelId" to it) }.orEmpty()))

    override suspend fun content(query: ContentQuery): ContentPage {
        if (query.status == ContentStatus.DELETED) return deleted(query)
        return try {
            val body = call(
                "GET",
                "/api/channels/{id}/content",
                mapOf("id" to query.channelId),
                buildMap {
                    put("status", query.status.apiValue)
                    put("q", query.text.trim())
                    putAll(query.filters.params())
                    put("sort", query.sort.apiValue)
                    put("limit", query.limit.toString())
                    query.cursor?.let { put("cursor", it) }
                }
            )
            val r = J.parse(body).unwrap().obj() ?: return ContentPage(emptyList(), null)
            ContentPage(
                r.a("items").mapNotNull { it.obj()?.let(StudioMappers::video) },
                r.s("cursor")?.ifEmpty { null },
                r.l("reviewQueueMinutes").toInt().takeIf { it > 0 }
            )
        } catch (e: CoreError.NotFound) {
            ownerSearch(query)
        }
    }

    /** Fallback while `/content` (AlUmmahNow#483) is not deployed: owner search + client-side status. */
    private suspend fun ownerSearch(query: ContentQuery): ContentPage {
        val body = call(
            "GET",
            "/api/videos/search",
            query = buildMap {
                put("isOwner", "true")
                put("channelIds", query.channelId)
                put("q", query.text.trim())
                put("limit", query.limit.toString())
                put("filter", query.visibility.apiValue)
                put(
                    "sort",
                    when (query.sort) {
                        net.alummahnow.core.bridge.studio.ContentSort.VIEWS -> "views"
                        net.alummahnow.core.bridge.studio.ContentSort.TITLE -> "title"
                        else -> "date"
                    }
                )
                if (query.status == ContentStatus.SCHEDULED) put("scheduleFilter", "scheduled")
                query.cursor?.let { put("cursor", it) }
            },
            channelId = query.channelId
        )
        val root = J.parse(body).obj() ?: return ContentPage(emptyList(), null)
        val items = root.a("data").mapNotNull { it.obj()?.let(StudioMappers::video) }
            .filter { query.status == ContentStatus.SCHEDULED || query.status == ContentStatus.ALL || it.status == query.status }
        return ContentPage(items, root.s("cursor")?.ifEmpty { null })
    }

    private suspend fun deleted(query: ContentQuery): ContentPage {
        val body = callNew("deleted-videos") {
            call(
                "GET",
                "/api/channels/{id}/deleted-videos",
                mapOf("id" to query.channelId),
                buildMap {
                    put("limit", query.limit.toString())
                    query.cursor?.let { put("cursor", it) }
                }
            )
        }
        val r = J.parse(body).unwrap().obj() ?: return ContentPage(emptyList(), null)
        val text = query.text.trim()
        val items = r.a("items").mapNotNull { it.obj()?.let(StudioMappers::video) }
            .map { it.copy(status = ContentStatus.DELETED) }
            .filter { text.isEmpty() || it.title.contains(text, ignoreCase = true) }
        return ContentPage(items, r.s("cursor")?.ifEmpty { null })
    }

    override suspend fun counts(channelId: String): ContentCounts? = try {
        val r = J.parse(call("GET", "/api/channels/{id}/content/summary", mapOf("id" to channelId))).unwrap().obj()?.o("counts")
        r?.let {
            ContentCounts(
                it.l("published").toInt(),
                it.l("scheduled").toInt(),
                it.l("drafts").toInt(),
                it.l("processing").toInt(),
                it.l("failed").toInt(),
                it.l("in_review").toInt(),
                it.l("not_approved").toInt(),
                // Absent on a server that predates Needs attention
                if (it.containsKey("needs_attention")) it.l("needs_attention").toInt() else null,
                if (it.containsKey(DUPLICATES_COUNT)) it.l(DUPLICATES_COUNT).toInt() else null,
                if (it.containsKey("all")) it.l("all").toInt() else null
            )
        }
    } catch (e: CoreError.NotFound) {
        null
    }

    override suspend fun commentsSummary(channelId: String, cursor: String?): CommentsSummary {
        val body = callNew("held-comments") {
            call(
                "GET",
                "/api/channels/{id}/comments",
                mapOf("id" to channelId),
                query = buildMap {
                    put("tab", "held")
                    put("limit", "20")
                    cursor?.let { put("cursor", it) }
                },
                channelId = channelId
            )
        }
        val page = J.parse(body).unwrap().obj() ?: throw CoreError.Decode(IllegalStateException("Invalid held comments page"))
        val items = page.a("items").mapNotNull { item ->
            val row = item.obj() ?: return@mapNotNull null
            val id = row.s("id")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val author = row.o("author")
            val name = author?.s("resolvedDisplayName")?.takeIf(String::isNotBlank)
                ?: author?.s("displayName")?.takeIf(String::isNotBlank)
                ?: listOfNotNull(author?.s("firstName"), author?.s("lastName")).joinToString(" ").trim()
            HeldComment(
                id,
                row.s("text").orEmpty(),
                name,
                author?.s("userId")?.takeIf(String::isNotBlank),
                row.s("kind"),
                row.s("targetId")?.takeIf(String::isNotBlank),
                row.s("heldBy") == "moderation"
            )
        }
        val total = if ("total" in page) page.l("total").toInt().coerceAtLeast(items.size) else items.size
        return CommentsSummary(held = total, inbox = 0, items = items, nextCursor = page.s("nextCursor")?.takeIf(String::isNotBlank))
    }

    override suspend fun moderateComment(channelId: String, comment: HeldComment, action: CommentModeration) {
        require(comment.canModerate)
        val item = buildJsonObject {
            put("kind", requireNotNull(comment.kind))
            put("targetId", requireNotNull(comment.targetId))
            put("commentId", comment.id)
        }
        val body = buildJsonObject {
            put("action", action.apiValue)
            put("items", JsonArray(listOf(item)))
        }
        val response = call(
            "POST",
            "/api/channels/{id}/comments/bulk",
            mapOf("id" to channelId),
            body = body,
            channelId = channelId
        )
        val result = successfulCommentResponse(response).a("results").singleOrNull()?.obj()
        if (result?.s("commentId") != comment.id || result.b("ok") != true) {
            throw StudioError.Invalid("Comment moderation failed")
        }
    }

    override suspend fun reportComment(commentId: String, reason: CommentReportReason, description: String?) {
        val body = buildJsonObject {
            put("entityType", "comment")
            put("entityId", commentId)
            put("reason", reason.apiValue)
            description?.let { put("description", it) }
        }
        successfulCommentResponse(call("POST", "/api/moderation/reports", body = body))
    }

    override suspend fun hideCommentAuthor(channelId: String, authorId: String) {
        val body = buildJsonObject { put("userId", authorId) }
        successfulCommentResponse(
            call("POST", "/api/channels/{id}/blocks", mapOf("id" to channelId), body = body, channelId = channelId)
        )
    }

    private fun successfulCommentResponse(body: String): JsonObject {
        val response = J.parse(body).obj()
        if (response?.b("success") != true) throw StudioError.Invalid("Comment action failed")
        return response
    }

    override suspend fun suggestions(channelId: String, text: String): List<StudioSuggestion> = withContext(Dispatchers.IO) {
        if (text.isBlank()) return@withContext emptyList()
        try {
            client().searchSuggestions(
                SuggestionQuery(text = text, limit = SUGGESTION_LIMIT.toUInt(), kinds = listOf(SuggestionKind.VIDEO), channelId = channelId)
            ).map { StudioSuggestion(it.text, it.id, it.subtitle) }
        } catch (e: AunException.RateLimited) {
            emptyList()
        } catch (e: AunException) {
            throw mapCoreError(e)
        }
    }

    override suspend fun video(id: String): StudioVideo {
        val body = call("GET", "/api/videos/{id}", mapOf("id" to id), query = mapOf("for" to "edit"))
        return J.parse(body).unwrap().obj()?.let(StudioMappers::video) ?: throw CoreError.NotFound(id)
    }

    override suspend fun update(id: String, channelId: String, edit: VideoEdit): StudioVideo {
        val body = buildJsonObject {
            edit.title?.let { put("title", it) }
            edit.description?.let { put("description", it) }
            edit.titleLocalized?.let { m -> put("titleLocalized", JsonObject(m.mapValues { JsonPrimitive(it.value) })) }
            edit.descriptionLocalized?.let { m -> put("descriptionLocalized", JsonObject(m.mapValues { JsonPrimitive(it.value) })) }
            edit.isPublic?.let { put("isPublic", it) }
            edit.category?.let { if (it == VideoEdit.CLEAR) put("category", JsonNull) else put("category", it) }
            edit.language?.let { put("language", it) }
            edit.tags?.let { t -> put("tags", JsonArray(t.map(::JsonPrimitive))) }
        }
        val res = call("PUT", "/api/videos/{id}", mapOf("id" to id), body = body, channelId = channelId)
        return J.parse(res).unwrap().obj()?.let(StudioMappers::video) ?: video(id)
    }

    override suspend fun bulkUpdate(ids: List<String>, channelId: String, changes: BulkChanges): BulkResult {
        require(ids.size <= BulkChanges.MAX_BULK) { "at most ${BulkChanges.MAX_BULK} videos" }
        val body = buildJsonObject {
            put("videoIds", JsonArray(ids.map(::JsonPrimitive)))
            put(
                "changes",
                buildJsonObject {
                    changes.isPublic?.let { put("isPublic", it) }
                    changes.category?.let { if (it == VideoEdit.CLEAR) put("category", JsonNull) else put("category", it) }
                    if (changes.addTags.isNotEmpty()) put("addTags", JsonArray(changes.addTags.map(::JsonPrimitive)))
                    if (changes.removeTags.isNotEmpty()) put("removeTags", JsonArray(changes.removeTags.map(::JsonPrimitive)))
                }
            )
        }
        return StudioMappers.bulk(
            call("POST", "/api/videos/bulk-update", body = body, channelId = channelId, idempotent = true),
            ids
        )
    }

    private val softDeleteByChannel = ConcurrentHashMap<String, Boolean>()

    override suspend fun softDeleteSupported(channelId: String): Boolean = softDeleteByChannel[channelId] ?: try {
        call("GET", "/api/channels/{id}/deleted-videos", mapOf("id" to channelId), mapOf("limit" to "1"))
        true
    } catch (e: CoreError.NotFound) {
        false
    } catch (e: StudioError.FeatureOff) {
        false
    }.also { softDeleteByChannel[channelId] = it }

    override suspend fun delete(ids: List<String>, channelId: String): BulkResult {
        val body = buildJsonObject { put("videoIds", JsonArray(ids.map(::JsonPrimitive))) }
        return StudioMappers.bulk(call("POST", "/api/videos/bulk-delete", body = body, channelId = channelId, idempotent = true), ids)
    }

    override suspend fun restore(ids: List<String>, channelId: String): BulkResult {
        val body = buildJsonObject { put("videoIds", JsonArray(ids.map(::JsonPrimitive))) }
        val res = callNew("restore") { call("POST", "/api/videos/bulk-restore", body = body, channelId = channelId, idempotent = true) }
        return StudioMappers.bulk(res, ids)
    }

    override suspend fun deletePermanently(id: String, channelId: String) {
        callNew("permanent-delete") { call("DELETE", "/api/videos/{id}/permanent", mapOf("id" to id), channelId = channelId) }
    }

    override suspend fun appealReview(id: String, message: String) {
        call("POST", "/api/videos/{id}/review/appeal", mapOf("id" to id), body = buildJsonObject { put("message", message) })
    }

    override suspend fun resubmitReview(id: String) {
        call("POST", "/api/videos/{id}/review/resubmit", mapOf("id" to id))
    }

    override suspend fun reprocess(id: String, channelId: String): ReprocessOutcome {
        val body = buildJsonObject { put("videoId", id) }
        val answer = call("POST", "/api/channels/{id}/content/reprocess", mapOf("id" to channelId), body = body, channelId = channelId)
        return ReprocessOutcome.from(J.parse(answer).unwrap().obj()?.a("results")?.firstOrNull()?.obj()?.s("outcome"))
    }

    override suspend fun publishNow(id: String, channelId: String) {
        call("POST", "/api/videos/{id}/publish-now", mapOf("id" to id), channelId = channelId)
    }

    override suspend fun playlists(channelId: String): List<StudioPlaylist> {
        val body = call("GET", "/api/playlists", query = mapOf("channelId" to channelId, "limit" to "100"))
        val root = J.parse(body)
        val list = root.obj()?.a("data")?.takeIf { it.isNotEmpty() } ?: root.unwrap().arr() ?: JsonArray(emptyList())
        return list.mapNotNull { it.obj()?.let(StudioMappers::playlist) }
    }

    override suspend fun schedule(videoId: String, channelId: String, publishAtIso: String, timezone: String) {
        val body = buildJsonObject {
            put("scheduledPublishDate", publishAtIso)
            put("timezone", timezone)
            put("notifyOnPublish", true)
        }
        call("POST", "/api/videos/{id}/schedule", mapOf("id" to videoId), body = body, channelId = channelId, idempotent = true)
    }

    override suspend fun addToPlaylists(videoId: String, channelId: String, playlistIds: List<String>, orderKey: String) {
        if (playlistIds.isEmpty()) return
        val body = buildJsonObject {
            put("videoId", videoId)
            put("playlistIds", JsonArray(playlistIds.take(MAX_UPLOAD_PLAYLISTS).map(::JsonPrimitive)))
            put("orderKey", orderKey)
        }
        call("POST", "/api/playlists/upload-adds", body = body, channelId = channelId, idempotent = true)
    }

    override suspend fun analytics(channelId: String, range: AnalyticsRange): ChannelAnalytics {
        val window = AnalyticsWindow.last(range.days, today(), zone())
        val body = callNew("analytics") {
            call("GET", "/api/analytics/channels/{channelId}", mapOf("channelId" to channelId), window.params())
        }
        val analytics = StudioMappers.analytics(J.parse(body).unwrap().obj() ?: JsonObject(emptyMap()))
        val top = topOfPeriod(channelId, window) ?: withLocalizedTitles(analytics.topVideos)
        return analytics.copy(topVideos = top)
    }

    /**
     * The most watched videos of [window], as the web's "Top content". The channel analytics only rank videos by their
     * views since the beginning, so that list is used where this route is not there or does not answer: null.
     */
    private suspend fun topOfPeriod(channelId: String, window: AnalyticsWindow): List<VideoStat>? = try {
        val body = call(
            "GET",
            "/api/channels/{id}/analytics/top-content",
            mapOf("id" to channelId),
            window.params() + ("limit" to MAX_TOP_TITLE_LOOKUPS.toString())
        )
        J.parse(body).unwrap().obj()?.let(StudioMappers::topContent)
    } catch (e: CoreError.NotSignedIn) {
        throw e
    } catch (e: CoreError) {
        AunLog.w("studio", "top content", "error" to e.javaClass.simpleName)
        null
    } catch (e: StudioError) {
        AunLog.w("studio", "top content", "error" to e.javaClass.simpleName)
        null
    }

    /**
     * The analytics API returns only the stored title for top videos; their per-language titles come from the video
     * itself (at most [MAX_TOP_TITLE_LOOKUPS] parallel reads). A failed read keeps the stored title.
     */
    private suspend fun withLocalizedTitles(top: List<VideoStat>): List<VideoStat> = coroutineScope {
        top.mapIndexed { i, stat ->
            if (stat.titleLocalized.isNotEmpty() || i >= MAX_TOP_TITLE_LOOKUPS) {
                async { stat }
            } else {
                async { stat.copy(titleLocalized = localizedTitle(stat.videoId)) }
            }
        }.awaitAll()
    }

    private suspend fun localizedTitle(videoId: String): Map<String, String> = try {
        video(videoId).titleLocalized
    } catch (e: CoreError) {
        AunLog.w("studio", "top video title", "error" to e.javaClass.simpleName)
        emptyMap()
    } catch (e: StudioError) {
        AunLog.w("studio", "top video title", "error" to e.javaClass.simpleName)
        emptyMap()
    }

    private companion object {
        const val SUGGESTION_LIMIT = 6

        /** The summary count of videos with an open duplicate group (the Has duplicates filter). */
        const val DUPLICATES_COUNT = "duplicates"
        const val MAX_UPLOAD_PLAYLISTS = 20
        const val MAX_TOP_TITLE_LOOKUPS = 10
    }
}
