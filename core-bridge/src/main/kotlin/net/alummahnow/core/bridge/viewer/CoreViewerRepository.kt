package net.alummahnow.core.bridge.viewer

import java.io.IOException
import java.time.Instant
import java.util.TimeZone
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import net.alummahnow.core.ApiClient
import net.alummahnow.core.AunException
import net.alummahnow.core.PathCall
import net.alummahnow.core.bridge.AunClient
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.attestation.NATIVE_PROOF_REQUIRED
import net.alummahnow.core.bridge.attestation.NativeProofProvider
import net.alummahnow.core.bridge.attestation.NoNativeProof
import net.alummahnow.core.bridge.attestation.withNativeProof
import net.alummahnow.core.bridge.catalog.PlaylistDetails
import net.alummahnow.core.bridge.internal.ListEnvelope
import net.alummahnow.core.bridge.internal.toSummary
import net.alummahnow.core.bridge.model.VideoCollaborator
import net.alummahnow.core.bridge.model.VideoFeedPage
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * [ViewerRepository] over aun-core's `ApiClient` (the signed-in account's token, refresh on 401, retries) through
 * `request_path`. The avatar upload is multipart, which `request_path` does not send: it goes over OkHttp with the
 * same account's token. Writes carry a Play Integrity proof when the videos admin asks for one.
 */
@Suppress("TooManyFunctions", "LargeClass")
class CoreViewerRepository(
    private val client: () -> ApiClient,
    private val proofs: NativeProofProvider = NoNativeProof,
    private val upload: AvatarUploader? = null,
    /** False for a guest: the public reads ([PUBLIC_READS]) then go out without a token, on the guest client. */
    private val signedIn: () -> Boolean = { true },
    override val actingChannelId: String? = null,
    private val executePath: suspend (PathCall) -> String = { call -> client().requestPath(call).body }
) : ViewerRepository, ProfileSetup {
    private val json = Json {
        ignoreUnknownKeys = true
        // A field stored as null (an imported video's description) reads as one that is not there.
        coerceInputValues = true
    }

    private suspend fun call(
        method: String,
        path: String,
        params: Map<String, String> = emptyMap(),
        query: Map<String, String?> = emptyMap(),
        body: JsonElement? = null,
        actor: String? = actingChannelId
    ): JsonObject = withContext(Dispatchers.IO) {
        val idempotencyKey = if (method == "POST") UUID.randomUUID().toString() else null
        val raw = try {
            withNativeProof(proofs, method, ::isProofRequired) { headers ->
                executePath(
                    PathCall(
                        method = method,
                        pathTemplate = path,
                        pathParams = params,
                        query = query.filterValues { !it.isNullOrEmpty() }.mapValues { it.value!! },
                        headers = actor?.let { headers + ("channelId" to it) } ?: headers,
                        bodyJson = body?.toString(),
                        idempotencyKey = idempotencyKey,
                        authRequired = !(method == "GET" && path in PUBLIC_READS) || signedIn()
                    )
                )
            }
        } catch (e: AunException) {
            throw mapError(e)
        }
        if (raw.isBlank()) return@withContext JsonObject(emptyMap())
        runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: JsonObject(emptyMap())
    }

    // --- Subscriptions ---

    override suspend fun subscription(channelId: String) =
        subscriptionOf(channelId, call("GET", "/api/channels/{id}/subscriptions/status", mapOf("id" to channelId)))

    override suspend fun setSubscribed(channelId: String, subscribed: Boolean): SubscriptionState {
        val answer = call(if (subscribed) "POST" else "DELETE", "/api/channels/{id}/subscriptions", mapOf("id" to channelId))
        return subscriptionOf(channelId, answer, subscribed).also {
            SubscriptionChanges.tell(
                if (it.subscribed) SubscriptionChange.Subscribed(channelId) else SubscriptionChange.Unsubscribed(channelId)
            )
        }
    }

    private fun subscriptionOf(channelId: String, answer: JsonObject, fallback: Boolean = false): SubscriptionState {
        val r = answer.result()
        return SubscriptionState(channelId, r.bool("isSubscribed") ?: fallback, r.long("subscriberCount") ?: 0)
    }

    override suspend fun bell(channelId: String): BellLevel? = try {
        BellLevel.from(call("GET", "/api/notifications/channels/{id}/bell", mapOf("id" to channelId)).result().str("bell"))
            ?: BellLevel.HIGHLIGHTS
    } catch (e: CoreError.NotFound) {
        // Not subscribed (or the channel is gone): no bell to show.
        AunLog.i("viewer", "no bell", "what" to e.what)
        null
    }

    override suspend fun setBell(channelId: String, level: BellLevel) {
        call(
            "PUT",
            "/api/notifications/channels/{id}/bell",
            mapOf("id" to channelId),
            body = buildJsonObject {
                put("bell", level.apiValue)
            }
        )
    }

    override suspend fun creatorNavigation(): ViewerCreatorNavigation = coroutineScope {
        val channels = async {
            try {
                call("GET", "/api/channels/access").array("data").mapNotNull { (it as? JsonObject)?.str("id") }.toSet()
            } catch (_: CoreError) {
                emptySet()
            } catch (_: ViewerRejected) {
                emptySet()
            }
        }
        val invites = async {
            try {
                call("GET", "/api/channel-invites").result().array("invites").size
            } catch (_: CoreError) {
                0
            } catch (_: ViewerRejected) {
                0
            }
        }
        val ids = channels.await()
        ViewerCreatorNavigation(ids.isNotEmpty(), invites.await(), ids)
    }

    override suspend fun subscriptionFeed(cursor: String?): VideoFeedPage {
        val answer = call("GET", "/api/profile/subscriptions/feed", query = mapOf("limit" to "20", "cursor" to cursor)).withRows()
        val page = json.decodeFromJsonElement(ListEnvelope.serializer(), answer)
        return VideoFeedPage(page.data.map { it.toSummary() }, page.cursor)
    }

    // The next five are the person's, whichever channel they act as: no channelId header

    override suspend fun subscriptionRow(page: Int): SubscriptionRowPage {
        val answer = call(
            "GET",
            "/api/profile/subscriptions/menu",
            query = mapOf("page" to "$page", "pageSize" to "$ROW_PAGE"),
            actor = null
        )
        val channels = answer.subscribedChannels()
        return SubscriptionRowPage(channels, answer.long("total")?.toInt() ?: channels.size, answer.bool("hasMore") ?: false)
    }

    override suspend fun subscribedChannels(query: SubscriptionQuery, language: String, page: Int): SubscriptionListPage {
        val answer = call(
            "GET",
            "/api/profile/subscriptions",
            query = mapOf(
                "page" to "$page",
                "pageSize" to "$SUBSCRIPTIONS_PAGE",
                // Always sent: without it the answer has no live, new, date or counts
                "sort" to query.sort.apiValue,
                "filter" to query.filter.apiValue,
                "q" to query.search,
                "lang" to language
            ),
            actor = null
        )
        val channels = answer.subscribedChannels()
        val total = answer.long("total")?.toInt() ?: channels.size
        val counts = answer.obj("counts")?.let {
            SubscriptionCounts(it.long("all")?.toInt() ?: total, it.long("new")?.toInt() ?: 0, it.long("live")?.toInt() ?: 0)
        }
        return SubscriptionListPage(channels, total, counts, hasMore = page * SUBSCRIPTIONS_PAGE < total)
    }

    override suspend fun unsubscribeEverywhere(channelId: String): RemovedSubscription {
        val result = call(
            "DELETE",
            "/api/channels/{id}/subscriptions",
            mapOf("id" to channelId),
            query = mapOf("scope" to "all"),
            actor = null
        ).result()
        SubscriptionChanges.tell(SubscriptionChange.Unsubscribed(channelId))
        val identities = result.array("unsubscribed").mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        // A server that does not say who: Undo subscribes the person
        if ("unsubscribed" !in result) return RemovedSubscription()
        return RemovedSubscription(identities, BellLevel.from(result.str("bell")))
    }

    override suspend fun resubscribe(channelId: String, removed: RemovedSubscription) {
        val id = mapOf("id" to channelId)
        removed.identities.forEach { identity ->
            call("POST", "/api/channels/{id}/subscriptions", id, actor = identity.takeUnless { it == RemovedSubscription.ME })
        }
        // Highlights is what a new subscription has
        if (removed.bell != null && removed.bell != BellLevel.HIGHLIGHTS) {
            call(
                "PUT",
                "/api/notifications/channels/{id}/bell",
                id,
                body = buildJsonObject { put("bell", removed.bell.apiValue) },
                actor = null
            )
        }
        SubscriptionChanges.tell(SubscriptionChange.Subscribed(channelId))
    }

    override suspend fun visitChannel(channelId: String) {
        SubscriptionChanges.tell(SubscriptionChange.Visited(channelId))
        call(
            "POST",
            "/api/profile/subscriptions/visits",
            body = buildJsonObject {
                put("target", "channel")
                put("channelId", channelId)
            },
            actor = null
        )
    }

    /** An answer that cannot be read, or has no list in it, is a failure: it does not say that there is nothing. */
    private fun JsonObject.withRows(): JsonObject =
        if (this["data"] is JsonArray) this else throw CoreError.Decode(IllegalStateException("an answer without rows"))

    private fun JsonObject.subscribedChannels() = withRows().array("data").mapNotNull { (it as? JsonObject)?.let(::channelOf) }

    private fun channelOf(o: JsonObject): SubscribedChannel? {
        val id = o.str("id") ?: return null
        return SubscribedChannel(
            id,
            o.str("name").orEmpty(),
            o.str("avatarUrl") ?: o.str("avatar"),
            o.long("subscribersCount") ?: 0,
            handle = o.str("handle"),
            names = o.obj("nameLocalized").orEmpty().mapNotNull { (language, value) ->
                (value as? JsonPrimitive)?.contentOrNull?.let { language to it }
            }.toMap(),
            isLive = o.bool("isLive") ?: false,
            hasNew = o.bool("hasNew") ?: false,
            latestVideoAt = o.str("latestVideoAt")
        )
    }

    // --- Likes and saving ---

    override suspend fun reaction(videoId: String, userId: String): VideoReaction {
        val v = call("GET", "/api/videos/{id}", mapOf("id" to videoId)).let { it.obj("result") ?: it }
        val liked = v.array("likes").any { like ->
            (like as? JsonObject)?.let {
                if (actingChannelId != null) {
                    it.str("channelId") == actingChannelId
                } else {
                    it.str("channelId") in setOf(userId, "user:$userId") ||
                        (it.str("channelId") == null && it.str("userId") == userId)
                }
            } ==
                true
        }
        return VideoReaction(liked, v.long("likesCount") ?: 0, v.long("commentsCount") ?: 0, CommentSettings.from(v.str("commentSettings")))
    }

    override suspend fun setLiked(videoId: String, liked: Boolean) {
        call(if (liked) "POST" else "DELETE", "/api/videos/{id}/likes", mapOf("id" to videoId))
    }

    override suspend fun inWatchLater(videoId: String): Boolean =
        call("GET", "/api/library/watch-later/{id}", mapOf("id" to videoId)).result().bool("saved") ?: false

    override suspend fun setWatchLater(videoId: String, saved: Boolean) {
        if (saved) {
            call("POST", "/api/library/watch-later", body = buildJsonObject { put("videoId", videoId) })
        } else {
            call("DELETE", "/api/library/watch-later/{id}", mapOf("id" to videoId))
        }
    }

    override suspend fun personalPlaylistVideos(id: String): VideoFeedPage {
        val result = call(
            "GET",
            "/api/playlists/{id}",
            params = mapOf("id" to id),
            query = mapOf("includeVideos" to "true")
        )
        val playlist = json.decodeFromJsonElement(PlaylistDetails.serializer(), result)
        return VideoFeedPage(playlist.videos())
    }

    override suspend fun playlists(): List<ViewerPlaylist> {
        val out = mutableListOf<ViewerPlaylist>()
        var cursor: String? = null
        repeat(MAX_PICKER_PAGES) {
            val owner = actingChannelId?.let { "channelId" to it } ?: ("mine" to "true")
            val answer = call("GET", "/api/playlists", query = mapOf(owner, "limit" to "$PAGE", "cursor" to cursor))
            out += answer.array("data").mapNotNull { (it as? JsonObject)?.let(::playlistOf) }
            cursor = answer.str("cursor")?.takeIf { c -> c.isNotBlank() } ?: return out
        }
        return out
    }

    private fun playlistOf(o: JsonObject): ViewerPlaylist? {
        val id = o.str("id") ?: return null
        val ids = o.array("videos").mapNotNull { e -> (e as? JsonPrimitive)?.contentOrNull ?: (e as? JsonObject)?.str("id") }.toSet()
        return ViewerPlaylist(
            id = id,
            title = o.str("title") ?: o.str("name").orEmpty(),
            videosCount = (o.long("videosCount") ?: ids.size.toLong()).toInt(),
            visibility = PlaylistVisibility.from(o.str("visibility"), o.bool("isPublic")),
            videoIds = ids,
            channelId = o.str("channelId")?.takeIf { it.isNotBlank() },
            // The website's getPlaylistCoverUrl: the custom thumbnail, then the API-derived cover.
            thumbnailUrl = o.str("thumbnailUrl")?.takeIf { it.isNotBlank() } ?: o.obj("cover")?.str("thumbnailUrl")
        )
    }

    override suspend fun setInPlaylist(playlistId: String, videoId: String, inPlaylist: Boolean) {
        if (inPlaylist) {
            call("POST", "/api/playlists/{id}/videos", mapOf("id" to playlistId), body = buildJsonObject { put("videoId", videoId) })
        } else {
            call("DELETE", "/api/playlists/{id}/videos/{videoId}", mapOf("id" to playlistId, "videoId" to videoId))
        }
    }

    override suspend fun createPlaylist(title: String, visibility: PlaylistVisibility, videoId: String?): ViewerPlaylist {
        val body = buildJsonObject {
            put("title", title)
            put("visibility", visibility.apiValue)
            if (videoId != null) put("videos", buildJsonArray { add(JsonPrimitive(videoId)) })
        }
        val created =
            call("POST", "/api/playlists", body = body).result().obj("playlist") ?: throw CoreError.Decode(IOException("no playlist"))
        return playlistOf(created)?.let { if (videoId != null) it.copy(videoIds = it.videoIds + videoId) else it }
            ?: throw CoreError.Decode(IOException("no playlist id"))
    }

    // --- History and library ---

    override suspend fun recordProgress(videoId: String, positionSeconds: Long, durationSeconds: Long) {
        val body = buildJsonObject {
            put("progress", positionSeconds)
            put("duration", durationSeconds)
        }
        val answer = call("POST", "/api/watch-history/{id}/progress", mapOf("id" to videoId), body = body)
        // The first watch is recorded separately (the web's useWatchProgress); a paused history stores nothing.
        if (answer.bool("recorded") == false && answer.bool("paused") != true) {
            call(
                "POST",
                "/api/watch-history",
                body = buildJsonObject {
                    put("videoId", videoId)
                    put("progress", positionSeconds)
                    put("duration", durationSeconds)
                }
            )
        }
    }

    override suspend fun savedProgress(videoId: String): SavedProgress? {
        val answer = try {
            call("GET", "/api/watch-history/{id}/progress", mapOf("id" to videoId))
        } catch (_: CoreError.NotFound) {
            return null
        }
        val position = answer.double("progress") ?: return null
        return SavedProgress(position, answer.double("duration") ?: 0.0, answer.bool("completed") == true)
    }

    override suspend fun autoplayNext(): Boolean? = call("GET", "/api/profile/playback").bool("autoplayNext")

    override suspend fun setAutoplayNext(on: Boolean) {
        call("PUT", "/api/profile/playback", body = buildJsonObject { put("autoplayNext", on) })
    }

    override suspend fun history(cursor: String?): LibraryPage {
        val answer = call("GET", "/api/watch-history", query = mapOf("limit" to "$PAGE", "cursor" to cursor, "sort" to "newest"))
        val items = answer.array("entries").mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            LibraryVideo(
                id = o.str("videoId") ?: return@mapNotNull null,
                title = o.str("videoTitle").orEmpty(),
                thumbnailUrl = o.str("videoThumbnail"),
                durationSeconds = o.long("videoDuration"),
                channelName = o.str("channelName"),
                progress = o.double("percentageWatched")?.let { (it / PERCENT).toFloat().coerceIn(0f, 1f) },
                atMs = o.str("lastWatchedAt")?.let(::epochMs),
                channelId = o.str("channelId"),
                channelAvatarUrl = o.str("channelAvatarUrl"),
                collaborators = collaborators(o)
            )
        }
        val next = answer.str("cursor")?.takeIf { answer.bool("hasMore") == true }
        return LibraryPage(items, next, answer.long("total")?.toInt())
    }

    override suspend fun removeFromHistory(videoId: String) {
        call("DELETE", "/api/watch-history/{id}", mapOf("id" to videoId))
    }

    override suspend fun clearHistory() {
        call("DELETE", "/api/watch-history")
    }

    override suspend fun historyPaused(): Boolean = call("GET", "/api/watch-history/settings").bool("paused") ?: false

    override suspend fun setHistoryPaused(paused: Boolean) {
        call("PUT", "/api/watch-history/settings", body = buildJsonObject { put("paused", paused) })
    }

    override suspend fun liked(cursor: String?): LibraryPage =
        videosPage(call("GET", "/api/library/liked", query = mapOf("limit" to "$PAGE", "cursor" to cursor)).result())

    override suspend fun watchLater(cursor: String?): LibraryPage =
        videosPage(call("GET", "/api/library/watch-later", query = mapOf("limit" to "$PAGE", "cursor" to cursor)).result())

    private fun videosPage(r: JsonObject): LibraryPage {
        val items = r.array("items").mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            LibraryVideo(
                id = o.str("id") ?: return@mapNotNull null,
                title = o.str("title").orEmpty(),
                thumbnailUrl = o.str("thumbnailUrl") ?: o.str("thumbnail"),
                durationSeconds = o.long("duration") ?: o.long("durationSeconds"),
                channelName = o.str("channelName") ?: o.obj("channel")?.str("name"),
                atMs = (o.str("likedAt") ?: o.str("addedAt"))?.let(::epochMs),
                views = o.long("views"),
                publishedAt = o.str("publishedAt")?.takeIf { it.isNotBlank() } ?: o.str("dateCreated"),
                channelId = o.str("channelId"),
                channelAvatarUrl = o.str("channelAvatarUrl"),
                collaborators = collaborators(o)
            )
        }
        return LibraryPage(items, r.str("nextCursor"), r.long("total")?.toInt())
    }

    /** The channels credited on a listed video; the ones that can't be read are left out. */
    private fun collaborators(video: JsonObject): List<VideoCollaborator> = video.array("collaborators").mapNotNull {
        runCatching { json.decodeFromJsonElement(VideoCollaborator.serializer(), it) }.getOrNull()
    }

    // --- Video comments ---

    override suspend fun comments(videoId: String, sort: CommentSort, cursor: String?): CommentsPage {
        val r = call(
            "GET",
            "/api/videos/{id}/comments",
            mapOf("id" to videoId),
            mapOf(
                "limit" to "$COMMENT_PAGE",
                "sort" to sort.apiValue,
                "cursor" to cursor
            )
        ).result()
        return CommentsPage(
            r.array("comments").mapNotNull(::videoComment),
            r.str("nextCursor"),
            r.long("total")?.toInt(),
            CommentSettings.from(r.str("commentSettings"))
        )
    }

    override suspend fun replies(videoId: String, commentId: String, cursor: String?): CommentsPage {
        val r = call(
            "GET",
            "/api/videos/{id}/comments/{cid}/replies",
            mapOf("id" to videoId, "cid" to commentId),
            mapOf(
                "limit" to "$COMMENT_PAGE",
                "cursor" to cursor
            )
        ).result()
        return CommentsPage(r.array("replies").mapNotNull(::videoComment), r.str("nextCursor"), r.long("total")?.toInt())
    }

    override suspend fun postComment(videoId: String, text: String, parentId: String?): ViewerComment {
        val body = buildJsonObject {
            put("text", text)
            if (parentId != null) put("parentCommentId", parentId)
        }
        val r = call("POST", "/api/videos/{id}/comments", mapOf("id" to videoId), body = body).result()
        return r["comment"]?.let(::videoComment) ?: throw CoreError.Decode(IOException("no comment"))
    }

    override suspend fun editComment(videoId: String, commentId: String, text: String): SavedCommentEdit {
        val answer = call(
            "PUT",
            "/api/videos/{id}/comments/{cid}",
            mapOf("id" to videoId, "cid" to commentId),
            body = buildJsonObject {
                put("text", text)
            }
        )
        return savedEdit(answer.result()["comment"]?.let(::videoComment), text)
    }

    /** The edit is saved, whatever the answer looks like. */
    private fun savedEdit(comment: ViewerComment?, text: String) =
        comment?.let { SavedCommentEdit(it.text.ifEmpty { text }, it.isEditHeld) } ?: SavedCommentEdit(text)

    override suspend fun deleteComment(videoId: String, commentId: String) {
        call("DELETE", "/api/videos/{id}/comments/{cid}", mapOf("id" to videoId, "cid" to commentId))
    }

    override suspend fun setCommentLiked(videoId: String, commentId: String, liked: Boolean): Long =
        call(if (liked) "POST" else "DELETE", "/api/videos/{id}/comments/{cid}/likes", mapOf("id" to videoId, "cid" to commentId))
            .result().long("likesCount") ?: 0

    override suspend fun approveComment(videoId: String, commentId: String, textVersion: String?) {
        call(
            "POST",
            "/api/videos/{id}/comments/{cid}/approve",
            mapOf("id" to videoId, "cid" to commentId),
            mapOf("textVersion" to textVersion)
        )
    }

    override suspend fun videoDownload(videoId: String): VideoDownloadLink {
        val r = call(
            "POST",
            "/api/v1/videos/{id}/downloads",
            mapOf("id" to videoId),
            body = buildJsonObject { put("disposition", "attachment") }
        ).result()
        val media = r.obj("media")
        val url = media?.str("url")?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
            ?: throw ViewerRejected("invalid_response", HTTP_BAD_GATEWAY)
        return VideoDownloadLink(url, media.long("bytes")?.takeIf { it > 0 })
    }

    private fun videoComment(e: JsonElement): ViewerComment? {
        val o = e as? JsonObject ?: return null
        return ViewerComment(
            id = o.str("id") ?: return null,
            text = o.str("text") ?: o.str("content").orEmpty(),
            author = videoCommentAuthor(o),
            createdAtMs = o.str("dateCreated")?.let(::epochMs) ?: 0,
            likesCount = o.long("likesCount") ?: 0,
            repliesCount = (o.long("repliesCount") ?: 0).toInt(),
            isLiked = o.bool("isLiked") ?: false,
            isEdited = o.bool("isEdited") ?: false,
            isPinned = o.bool("isPinned") ?: false,
            isHeld = o.bool("isHeld") ?: false,
            parentId = o.str("parentCommentId"),
            isEditHeld = o.bool("isEditHeld") ?: false,
            textVersion = o.str("textVersion"),
            authorRole = CommentAuthorRole.from(o.str("authorRole"))
        )
    }

    private fun videoCommentAuthor(comment: JsonObject): CommentAuthor {
        val a = comment.obj("author") ?: JsonObject(emptyMap())
        return CommentAuthor(
            a.str("userId") ?: comment.str("userId"),
            a.str("channelId") ?: comment.str("channelId"),
            a.str("displayName").orEmpty(),
            a.str("avatarUrl"),
            a.str("handle")
        )
    }

    // --- Live chat ---

    override suspend fun chatPermissions(streamId: String): ChatPermissions {
        val s = call("GET", "/api/live-streams/{id}/state", mapOf("id" to streamId)).let { it.obj("result") ?: it }
        val chat = s.obj("chat") ?: JsonObject(emptyMap())
        return ChatPermissions(
            enabled = chat.bool("enabled") ?: false,
            canPost = chat.bool("canPost") ?: false,
            canModerate = s.bool("canModerate") ?: false,
            slowModeSeconds = (chat.long("slowModeSeconds") ?: 0).toInt(),
            subscribersOnly = chat.bool("subscribersOnly") ?: false
        )
    }

    override suspend fun sendChat(streamId: String, text: String): SentChatMessage {
        val m = call("POST", "/api/live-streams/{id}/chat", mapOf("id" to streamId), body = buildJsonObject { put("text", text) })
            .result().obj("message") ?: throw CoreError.Decode(IOException("no message"))
        return SentChatMessage(
            m.str("id").orEmpty(),
            m.str("text") ?: text,
            m.long("offsetMs") ?: 0,
            m.str("authorName").orEmpty(),
            m.str("userId")
        )
    }

    override suspend fun moderateChat(streamId: String, messageId: String, action: ChatModeration) {
        call(
            "POST",
            "/api/live-streams/{id}/chat/{mid}/moderate",
            mapOf("id" to streamId, "mid" to messageId),
            body = buildJsonObject {
                put("action", action.apiValue)
            }
        )
    }

    // --- Community posts ---

    override suspend fun posts(channelId: String, page: Int): PostsPage {
        val answer = call(
            "GET",
            "/api/community/channels/{cid}/posts",
            mapOf("cid" to channelId),
            mapOf(
                "page" to "$page",
                "limit" to "$PAGE"
            )
        )
        val pagination = answer.obj("pagination") ?: JsonObject(emptyMap())
        return PostsPage(answer.array("posts").mapNotNull(::postOf), page, pagination.bool("hasNext") ?: false)
    }

    override suspend fun createTextPost(content: String): String {
        val channel = requireNotNull(actingChannelId)
        val answer = call(
            "POST",
            "/api/community/channels/{cid}/posts",
            mapOf("cid" to channel),
            body = buildJsonObject {
                put("type", "text")
                put("content", content)
            }
        )
        return answer.obj("post")?.str("id") ?: throw CoreError.Decode(IOException("no post"))
    }

    override suspend fun updatePostContent(postId: String, content: String) {
        call(
            "PUT",
            "/api/community/channels/{cid}/posts/{pid}",
            mapOf("cid" to requireNotNull(actingChannelId), "pid" to postId),
            body = buildJsonObject { put("content", content) }
        )
    }

    override suspend fun deletePost(postId: String) {
        call("DELETE", "/api/community/channels/{cid}/posts/{pid}", mapOf("cid" to requireNotNull(actingChannelId), "pid" to postId))
    }

    override suspend fun post(postId: String): CommunityPost {
        val ref = call("GET", "/api/community/posts/{id}", mapOf("id" to postId)).let { it.obj("result") ?: it }
        val channelId = ref.str("channelId") ?: throw CoreError.NotFound(postId)
        val full = call("GET", "/api/community/channels/{cid}/posts/{pid}", mapOf("cid" to channelId, "pid" to postId))
        return postOf(full.obj("post") ?: full.obj("result") ?: full) ?: throw CoreError.NotFound(postId)
    }

    override suspend fun setPostLiked(channelId: String, postId: String, liked: Boolean): Long =
        call(
            if (liked) "POST" else "DELETE",
            "/api/community/channels/{cid}/posts/{pid}/like",
            mapOf("cid" to channelId, "pid" to postId)
        ).long("totalLikes")
            ?: 0

    override suspend fun vote(channelId: String, postId: String, optionIds: Set<String>): Poll? {
        val body = buildJsonObject { put("optionIds", buildJsonArray { optionIds.sorted().forEach { add(JsonPrimitive(it)) } }) }
        val results = call(
            "POST",
            "/api/community/channels/{cid}/posts/{pid}/vote",
            mapOf("cid" to channelId, "pid" to postId),
            body = body
        ).obj("results")
        return results?.let { r ->
            Poll(
                question = "",
                options = r.array("options").mapNotNull {
                    (it as? JsonObject)?.let { o ->
                        PollOption(
                            o.str("id") ?: return@mapNotNull null,
                            o.str("text").orEmpty(),
                            o.long("votes") ?: 0,
                            o.double("percentage")
                        )
                    }
                },
                totalVotes = r.long("totalVotes") ?: 0,
                multipleChoice = false,
                showResults = true,
                endsAtMs = null,
                myVotes = optionIds
            )
        }
    }

    override suspend fun postComments(channelId: String, postId: String, sort: CommentSort, cursor: String?): CommentsPage {
        val answer = call(
            "GET",
            "/api/community/channels/{cid}/posts/{pid}/comments",
            mapOf("cid" to channelId, "pid" to postId),
            mapOf("limit" to "$COMMENT_PAGE", "sortBy" to sort.apiValue, "cursor" to cursor)
        )
        return postCommentsPage(answer)
    }

    override suspend fun postReplies(
        channelId: String,
        postId: String,
        commentId: String,
        cursor: String?
    ): CommentsPage = postCommentsPage(
        call(
            "GET",
            "/api/community/channels/{cid}/posts/{pid}/comments/{id}/replies",
            mapOf("cid" to channelId, "pid" to postId, "id" to commentId),
            mapOf("limit" to "$COMMENT_PAGE", "cursor" to cursor)
        )
    )

    private fun postCommentsPage(answer: JsonObject): CommentsPage {
        val pagination = answer.obj("pagination") ?: JsonObject(emptyMap())
        val next = pagination.str("cursor")?.takeIf { pagination.bool("hasNext") == true }
        return CommentsPage(answer.array("comments").mapNotNull(::postComment), next)
    }

    override suspend fun postPostComment(channelId: String, postId: String, text: String, parentId: String?): ViewerComment {
        val body = buildJsonObject {
            put("content", text)
            if (parentId != null) put("parentCommentId", parentId)
        }
        val answer =
            call("POST", "/api/community/channels/{cid}/posts/{pid}/comments", mapOf("cid" to channelId, "pid" to postId), body = body)
        return answer["comment"]?.let(::postComment) ?: throw CoreError.Decode(IOException("no comment"))
    }

    override suspend fun editPostComment(channelId: String, postId: String, commentId: String, text: String): SavedCommentEdit {
        val answer = call(
            "PUT",
            "/api/community/channels/{cid}/posts/{pid}/comments/{id}",
            mapOf("cid" to channelId, "pid" to postId, "id" to commentId),
            body = buildJsonObject { put("content", text) }
        )
        return savedEdit(answer["comment"]?.let(::postComment), text)
    }

    override suspend fun deletePostComment(channelId: String, postId: String, commentId: String) {
        call(
            "DELETE",
            "/api/community/channels/{cid}/posts/{pid}/comments/{id}",
            mapOf(
                "cid" to channelId,
                "pid" to postId,
                "id" to commentId
            )
        )
    }

    override suspend fun setPostCommentLiked(channelId: String, postId: String, commentId: String, liked: Boolean): Long = call(
        if (liked) "POST" else "DELETE",
        "/api/community/channels/{cid}/posts/{pid}/comments/{id}/like",
        mapOf("cid" to channelId, "pid" to postId, "id" to commentId)
    ).long("totalLikes") ?: 0

    private fun postComment(e: JsonElement): ViewerComment? {
        val o = e as? JsonObject ?: return null
        return ViewerComment(
            id = o.str("id") ?: return null,
            text = o.str("content").orEmpty(),
            author = CommentAuthor(
                o.str("userId"),
                o.str("channelId"),
                o.str("userDisplayName").orEmpty(),
                o.str("userAvatarUrl"),
                o.str("userHandle")
            ),
            createdAtMs = o.str("createdAt")?.let(::epochMs) ?: 0,
            likesCount = o.long("likes") ?: 0,
            repliesCount = (o.long("repliesCount") ?: 0).toInt(),
            isLiked = o.bool("isLikedByViewer") ?: false,
            isEdited = o.bool("isEdited") ?: false,
            isPinned = o.bool("isPinned") ?: false,
            isHeld = o.bool("isHeld") ?: false,
            isHearted = o.bool("isHeartedByCreator") ?: false,
            parentId = o.str("parentCommentId"),
            isEditHeld = o.bool("isEditHeld") ?: false
        )
    }

    private fun postOf(e: JsonElement): CommunityPost? {
        val o = e as? JsonObject ?: return null
        val poll = o.obj("poll")?.let { pollOf(it, o) }
        return CommunityPost(
            id = o.str("id") ?: return null,
            channelId = o.str("channelId").orEmpty(),
            channelName = o.str("channelName").orEmpty(),
            channelAvatar = o.str("channelAvatar"),
            type = runCatching { PostType.valueOf(o.str("type").orEmpty().uppercase()) }.getOrDefault(PostType.OTHER),
            text = o.str("content").orEmpty(),
            imageUrls = o.array("images").mapNotNull { (it as? JsonPrimitive)?.contentOrNull ?: (it as? JsonObject)?.str("url") },
            videoId = o.str("videoId"),
            poll = poll,
            likes = o.long("likes") ?: 0,
            comments = o.long("comments") ?: 0,
            createdAtMs = o.str("createdAt")?.let(::epochMs) ?: 0,
            pinned = o.bool("pinned") ?: false,
            commentsEnabled = o.bool("commentsEnabled") ?: true,
            likedByMe = o.bool("viewerHasLiked") ?: false
        )
    }

    /** A post's poll; [post] carries the viewer's own votes. */
    private fun pollOf(p: JsonObject, post: JsonObject) = Poll(
        question = p.str("question").orEmpty(),
        options = p.array("options").mapNotNull {
            (it as? JsonObject)?.let { x ->
                PollOption(
                    x.str("id") ?: return@mapNotNull null,
                    x.str("text").orEmpty(),
                    x.long("votes") ?: 0,
                    x.double("percentage")
                )
            }
        },
        totalVotes = p.long("totalVotes") ?: 0,
        multipleChoice = p.bool("multipleChoice") ?: false,
        showResults = p.bool("showResults") ?: true,
        endsAtMs = p.str("votingEndsAt")?.let(::epochMs),
        myVotes = post.array("viewerPollVote").mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet()
    )

    // --- Reports ---

    override suspend fun report(target: ReportTarget, id: String, reason: ReportReason, details: String?) {
        val body = buildJsonObject {
            put("entityType", target.apiValue)
            put("entityId", id)
            put("reason", reason.apiValue)
            if (!details.isNullOrBlank()) put("description", details.take(MAX_REPORT_DETAILS))
        }
        call("POST", "/api/moderation/reports", body = body)
    }

    // --- Profile and privacy ---

    override suspend fun createProfile(displayName: String) {
        val name = displayName.trim()
        require(name.isNotEmpty())
        val body = buildJsonObject {
            put("displayName", name)
            put("timezone", TimeZone.getDefault().id)
        }
        call("POST", "/api/profiles", body = body)
    }

    override suspend fun profile(): ViewerProfile = profileOf(call("GET", "/api/profile"))

    override suspend fun updateProfile(edit: ProfileEdit): ViewerProfile {
        val body = buildJsonObject {
            text("displayName", edit.displayName)
            text("firstName", edit.firstName)
            text("lastName", edit.lastName)
            text("bio", edit.bio)
            edit.timezone?.let { put("timezone", it) }
        }
        return profileOf(call("PUT", "/api/profile", body = body))
    }

    private fun JsonObjectBuilder.text(key: String, value: LocalText) {
        put(key, value.primary)
        put(
            "${key}Localized",
            buildJsonObject {
                put("en", value.en.trim())
                put("ar", value.ar.trim())
            }
        )
    }

    override suspend fun uploadImage(kind: ProfileImage, image: AvatarImage): ViewerProfile {
        require(image.mimeType in AvatarImage.TYPES && image.bytes.size <= AvatarImage.MAX_BYTES) { "image" }
        val uploader = upload ?: throw CoreError.Unavailable("image upload")
        val raw = uploader.upload(kind, image)
        val o = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: throw CoreError.Decode(IOException("image"))
        return profileOf(o)
    }

    override suspend fun removeImage(kind: ProfileImage): ViewerProfile =
        profileOf(call("PUT", "/api/profile", body = buildJsonObject { put(kind.field, "") }))

    private fun profileOf(answer: JsonObject): ViewerProfile {
        val p = answer.obj("result")?.obj("profile") ?: answer.obj("profile") ?: answer
        fun local(key: String) = LocalText.of(p.str(key), p.obj("${key}Localized")?.str("en"), p.obj("${key}Localized")?.str("ar"))
        return ViewerProfile(
            id = p.str("id").orEmpty(),
            displayName = p.str("resolvedDisplayName") ?: p.str("displayName").orEmpty(),
            firstName = p.str("firstName"),
            lastName = p.str("lastName"),
            handle = p.str("handle"),
            bio = p.str("bio"),
            avatarUrl = p.str("avatarUrl")?.takeIf { it.startsWith("https://") },
            email = p.str("email"),
            coverUrl = p.str("coverUrl")?.takeIf { it.startsWith("https://") },
            timezone = p.str("timezone")?.takeIf { it.isNotBlank() },
            displayNameText = local("displayName"),
            firstNameText = local("firstName"),
            lastNameText = local("lastName"),
            bioText = local("bio")
        )
    }

    override suspend fun exportData(): String {
        val parts = mutableListOf<JsonObject>()
        var resume: String? = null
        repeat(MAX_EXPORT_PASSES) {
            val part = call("GET", "/api/privacy/export", query = mapOf("resume" to resume))
            if (part.bool("restarted") == true) parts.clear()
            parts += part
            resume = part.str("resumeToken")
            if (part.bool("complete") == true || resume == null) return mergeExport(parts)
        }
        return mergeExport(parts)
    }

    /** The parts of a long export, one JSON document: array sections joined, the rest from the last part. */
    private fun mergeExport(parts: List<JsonObject>): String {
        val merged = linkedMapOf<String, JsonElement>()
        for (part in parts) {
            for ((key, value) in part) {
                if (key == "resumeToken" || key == "complete" || key == "restarted") continue
                val before = merged[key]
                merged[key] = if (before is JsonArray && value is JsonArray) JsonArray(before + value) else value
            }
        }
        return JsonObject(merged).toString()
    }

    override suspend fun eraseData(resumeToken: String?): ErasePass {
        val body = buildJsonObject {
            put("confirm", "DELETE")
            if (resumeToken != null) put("resumeToken", resumeToken)
        }
        val answer = call("DELETE", "/api/privacy/data", body = body).let { it.obj("result") ?: it }
        return ErasePass(answer.bool("complete") ?: true, answer.str("resumeToken"))
    }

    companion object {
        /** What a visitor reads on the website without an account: comments, community posts, live chat state. */
        val PUBLIC_READS = setOf(
            // The channel's subscriber count under its name on the watch page (the website reads it signed out too).
            "/api/channels/{id}/subscriptions/status",
            "/api/videos/{id}/comments",
            "/api/videos/{id}/comments/{cid}/replies",
            "/api/live-streams/{id}/state",
            "/api/community/channels/{cid}/posts",
            "/api/community/posts/{id}",
            "/api/community/channels/{cid}/posts/{pid}",
            "/api/community/channels/{cid}/posts/{pid}/comments",
            "/api/community/channels/{cid}/posts/{pid}/comments/{id}/replies"
        )
        private const val PAGE = 50
        private const val COMMENT_PAGE = 20
        private const val ROW_PAGE = 30
        private const val SUBSCRIPTIONS_PAGE = 24
        private const val MAX_PICKER_PAGES = 10
        private const val MAX_EXPORT_PASSES = 20
        private const val MAX_REPORT_DETAILS = 5000
        private const val PERCENT = 100.0
        private const val HTTP_NOT_FOUND = 404

        private fun isProofRequired(e: Throwable): Boolean = when (e) {
            is AunException.Forbidden -> e.code == NATIVE_PROOF_REQUIRED || e.detail.contains(NATIVE_PROOF_REQUIRED)
            is AunException.Api -> e.body.code == NATIVE_PROOF_REQUIRED
            else -> false
        }

        /** aun-core errors as the bridge's: a refusal with a code becomes [ViewerRejected]. */
        internal fun mapError(e: AunException): Throwable = when (e) {
            is AunException.Network -> CoreError.Network(IOException(e.detail))
            is AunException.Offline -> CoreError.Network(IOException("offline"))
            is AunException.Unauthorized -> CoreError.NotSignedIn()
            is AunException.NotFound -> if (e.code == ViewerRejected.FEATURE_OFF || e.detail.contains(ViewerRejected.FEATURE_OFF)) {
                ViewerRejected(ViewerRejected.FEATURE_OFF, HTTP_NOT_FOUND)
            } else {
                CoreError.NotFound(e.detail)
            }
            is AunException.RateLimited -> ViewerRejected(ViewerRejected.RATE_LIMITED, HTTP_TOO_MANY, e.retryAfterMs?.toLong())
            is AunException.Api -> {
                val status = e.status.toInt()
                if (status == HTTP_NOT_FOUND && e.body.code != ViewerRejected.FEATURE_OFF) {
                    CoreError.NotFound(e.body.code.orEmpty())
                } else {
                    ViewerRejected(
                        e.body.code.orEmpty().ifBlank { if (status == HTTP_TOO_MANY) ViewerRejected.RATE_LIMITED else "http" },
                        status,
                        e.body.retryAfter?.toLong()?.times(MS_PER_S)
                    )
                }
            }
            is AunException.Forbidden -> ViewerRejected(codeOf(e.code, e.detail, ViewerRejected.FORBIDDEN), HTTP_FORBIDDEN)
            is AunException.InvalidInput -> ViewerRejected(codeOf(e.code, e.detail, ViewerRejected.INVALID), HTTP_BAD_REQUEST)
            is AunException.Conflict -> ViewerRejected(codeOf(e.code, e.detail, "conflict"), HTTP_CONFLICT)
            is AunException.Http -> ViewerRejected(codeOf(e.code, e.detail, "http"), e.status.toInt())
            else -> CoreError.Http(0).also { it.initCause(e) }
        }

        /**
         * The server's code. aun-core keeps only the message of some refusals, and the videos API sends the code as
         * the message (`{code, error: "<code>"}`), so a one-word message is the code.
         */
        private fun codeOf(code: String?, detail: String?, fallback: String): String = code?.takeIf { it.isNotBlank() }
            ?: detail?.trim()?.takeIf { CODE.matches(it) }
            ?: fallback

        private val CODE = Regex("[a-z][a-z0-9_]{2,63}")

        private const val HTTP_BAD_REQUEST = 400
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_CONFLICT = 409
        private const val HTTP_TOO_MANY = 429
        private const val HTTP_BAD_GATEWAY = 502
        private const val MS_PER_S = 1000L
    }
}

/** Sends a profile picture as `multipart/form-data` (`photo`), which `request_path` does not do. Returns the response body. */
fun interface AvatarUploader {
    suspend fun upload(kind: ProfileImage, image: AvatarImage): String
}

/** [AvatarUploader] over OkHttp with the signed-in account's token (`PUT /api/profile/avatar` or `/cover`), with a native proof. */
class HttpAvatarUploader(
    private val apiBaseUrl: String,
    private val userAgent: String,
    private val clientHeader: String,
    private val accessToken: suspend () -> String?,
    private val proofs: NativeProofProvider = NoNativeProof,
    private val client: OkHttpClient = OkHttpClient()
) : AvatarUploader {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun upload(kind: ProfileImage, image: AvatarImage): String = withNativeProof(
        proofs,
        "PUT",
        isProofRequired = { it is ViewerRejected && it.code == NATIVE_PROOF_REQUIRED }
    ) { proofHeaders -> send(kind, image, proofHeaders) }

    private suspend fun send(kind: ProfileImage, image: AvatarImage, proofHeaders: Map<String, String>): String {
        val token = accessToken() ?: throw CoreError.NotSignedIn()
        val ext = image.mimeType.substringAfter('/')
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("photo", "${kind.name.lowercase()}.$ext", image.bytes.toRequestBody(image.mimeType.toMediaType()))
            .build()
        val request = Request.Builder().url(apiBaseUrl.trimEnd('/') + kind.path).put(body)
            .header("Authorization", "Bearer $token")
            .header("User-Agent", userAgent)
            .header(AunClient.HEADER, clientHeader)
            .apply { proofHeaders.forEach { (k, v) -> header(k, v) } }
            .build()
        return withContext(Dispatchers.IO) {
            try {
                client.newCall(request).execute().use { r -> bodyOf(r.code, r.isSuccessful, r.body.string()) }
            } catch (e: IOException) {
                throw CoreError.Network(e)
            }
        }
    }

    /** The response body, or the refusal it explains. */
    private fun bodyOf(status: Int, ok: Boolean, text: String): String = when {
        status == HTTP_UNAUTHORIZED -> throw CoreError.NotSignedIn()
        !ok -> throw ViewerRejected(codeIn(text), status)
        else -> text
    }

    private fun codeIn(body: String): String {
        val o = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
        return o?.str("code") ?: o?.str("error")?.takeIf { it.matches(Regex("[a-z_]{3,64}")) } ?: "http"
    }

    private companion object {
        const val HTTP_UNAUTHORIZED = 401
    }
}

// --- JSON helpers: tolerant reads, as the web's optional chaining. ---

private fun JsonObject.result(): JsonObject = obj("result") ?: this
private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
private fun JsonObject.array(key: String): List<JsonElement> = (this[key] as? JsonArray).orEmpty()
private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }
private fun JsonObject.double(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull

private fun epochMs(iso: String): Long? = runCatching { Instant.parse(iso).toEpochMilli() }.getOrNull()
