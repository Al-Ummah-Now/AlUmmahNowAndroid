package net.alummahnow.core.bridge.catalog

import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.SafeInput
import net.alummahnow.core.bridge.internal.HomeDiscoveryEnvelope
import net.alummahnow.core.bridge.internal.ListEnvelope
import net.alummahnow.core.bridge.internal.ServerRowsSerializer
import net.alummahnow.core.bridge.internal.VideoDto
import net.alummahnow.core.bridge.internal.toDetail
import net.alummahnow.core.bridge.internal.toSummary
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.core.bridge.model.Rail
import net.alummahnow.core.bridge.model.RailKind
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.studio.UserFeatures
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Stand-in for `aun-api` until the Rust core AAR is published. Reads public endpoints; a channel's page is read as the viewer.
 * Replace by binding [CatalogRepository] to the UniFFI implementation in each app's container.
 */
class TemporaryCatalogRepository(
    baseUrl: String,
    private val client: OkHttpClient = OkHttpClient(),
    /** The signed-in viewer's token, for a channel's page: a private channel opens for its own team only. */
    private val accessToken: suspend () -> String? = { null }
) : CatalogRepository {
    private val base: HttpUrl = baseUrl.toHttpUrl()
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
    }

    override suspend fun homeRails(): List<Rail> = coroutineScope {
        val sections = listOf(
            RailKind.TRENDING to "trending",
            RailKind.RECOMMENDED to "recommended",
            RailKind.POPULAR to "popular",
            RailKind.RECENT to "recent"
        )
        val results = sections.map { (kind, path) ->
            async { kind to runCatching { list("api/videos/sections/$path", "limit" to "20") } }
        }.awaitAll()
        // A single failing rail must not blank the whole home; but if every rail fails, surface the error.
        if (results.all { it.second.isFailure }) throw results.first().second.exceptionOrNull()!!
        results.mapNotNull { (kind, result) ->
            result.onFailure { AunLog.w("catalog", "rail failed", "kind" to kind, "error" to it.message) }
            result.getOrNull()?.takeIf { it.isNotEmpty() }?.let { Rail(kind, it) }
        }
    }

    override suspend fun rankedHomeRails(language: String): List<Rail> {
        val url = base.newBuilder().addPathSegments("api/discovery/home")
            .addQueryParameter("limit", "12")
            .apply { if (language == "ar" || language == "en") addQueryParameter("language", language) }
            .build()
        return get<HomeDiscoveryEnvelope>(url, what = "api/discovery/home").data.rails.mapNotNull { rail ->
            val kind = when (rail.key) {
                "trending" -> RailKind.TRENDING
                "new" -> RailKind.RECENT
                "featured", "popular" -> RailKind.POPULAR
                "categories" -> RailKind.CATEGORY
                else -> return@mapNotNull null
            }
            Rail(
                kind = kind,
                videos = rail.data.map { it.toSummary() },
                key = "${rail.rail}:${rail.category.orEmpty()}",
                rankingLabel = rail.info.label,
                categoryLabel = rail.categoryLabel.takeIf { it.isNotEmpty() }
                    ?.let { LocalizedText(it["en"].orEmpty(), it) }
            )
        }.filter { it.videos.isNotEmpty() }
    }

    override suspend fun publicChannel(id: String, byHandle: Boolean): PublicChannel = coroutineScope {
        val key = SafeInput.requirePathSegment(id, "channel")
        val url = base.newBuilder().addPathSegments(if (byHandle) "api/channels/by-handle" else "api/channels")
            .addPathSegment(key)
            .build()
        val token = viewerToken()
        val channel = get<DiscoveryEntity>(url, what = "channel", token = token)
        val channelId = SafeInput.requirePathSegment(channel.id, "channelId")
        val channelUrl = base.newBuilder().addPathSegments("api/channels").addPathSegment(channelId).build()
        val config = async {
            val tabsUrl = channelUrl.newBuilder().addPathSegment("tabs").build()
            get<ChannelTabEnvelope>(tabsUrl, what = "channel tabs", token = token)
        }
        val sections = async {
            val sectionsUrl = channelUrl.newBuilder().addPathSegments("sections/populated").build()
            get<ChannelSectionEnvelope>(sectionsUrl, what = "channel sections", token = token).result.sections
        }
        val tabs = config.await()
        val populated = sections.await()
        val visible = tabs.tabs.filter { tab ->
            tab.visible &&
                when (tab.id) {
                    // What is live is the page's own read (LiveRepository.channelStreams): it hides the tab while there is none
                    "home", "videos", "about", "live" -> true
                    "channels" -> populated.any { it.populatedContent?.channels.orEmpty().isNotEmpty() }
                    "shorts", "playlists", "community" -> tabs.holds(tab.id)
                    else -> false
                }
        }.sortedBy { it.position }
        PublicChannel(channel, visible, tabs.defaultTab, populated)
    }

    override suspend fun publicChannelContent(channelId: String, tab: String, cursor: String?): PublicChannelPage {
        if (tab == "community") {
            val page = discoverySearch(DiscoveryQuery("", type = "post", channelId = channelId, sort = "date"), cursor)
            return PublicChannelPage(page.results.mapNotNull { it.post }, page.nextCursor)
        }
        val segment = when (tab) {
            "home", "videos" -> "videos"
            "shorts", "playlists" -> tab
            else -> return PublicChannelPage(emptyList())
        }
        val url = base.newBuilder().addPathSegments("api/channels")
            .addPathSegment(SafeInput.requirePathSegment(channelId, "channelId"))
            .addPathSegment(segment)
            .addQueryParameter("limit", "24")
            .apply { cursor?.let { addQueryParameter("cursor", it) } }
            .build()
        val page = get<ChannelContentEnvelope>(url, what = "channel content", token = viewerToken())
        return PublicChannelPage(page.data, page.cursor)
    }

    override suspend fun publicPlaylist(id: String): PublicPlaylist {
        val url = base.newBuilder().addPathSegments("api/playlists")
            .addPathSegment(SafeInput.requirePathSegment(id, "playlistId"))
            .addQueryParameter("includeVideos", "true")
            .build()
        val body = get<PlaylistDetails>(url, what = "playlist")
        val summary = DiscoveryEntity(
            id = body.id,
            title = body.title ?: body.name,
            description = body.description,
            titleLocalized = body.titleLocalized,
            descriptionLocalized = body.descriptionLocalized
        )
        return PublicPlaylist(summary, body.videos())
    }

    override suspend fun publicShorts(after: String?): VideoFeedPage {
        val url = base.newBuilder().addPathSegments("api/v1/shorts")
            .addQueryParameter("limit", "12")
            .apply { after?.let { addQueryParameter("after", it) } }
            .build()
        val body = get<ShortsEnvelope>(url, what = "shorts")
        return VideoFeedPage(
            body.items.map {
                VideoSummary(
                    id = it.id,
                    title = LocalizedText(it.title, it.titleLocalized),
                    thumbnailUrl = it.poster,
                    durationSeconds = it.durationSeconds?.toLong(),
                    views = it.views,
                    channelId = it.channelId,
                    channelName = it.channelName,
                    publishedAt = null,
                    category = null,
                    localizedChannelName = it.channelName?.let { name -> LocalizedText(name, it.channelNameLocalized) },
                    channelAvatarUrl = it.channelAvatarUrl?.takeIf { url -> url.isNotBlank() },
                    collaborators = it.collaborators,
                    madeForKids = it.madeForKids == true,
                    isShortFormat = true
                )
            },
            body.next,
            goodUntil = body.items.mapNotNull { item -> item.expiresAt?.let { runCatching { Instant.parse(it) }.getOrNull() } }.minOrNull()
        )
    }

    override suspend fun newestVideos(cursor: String?): VideoFeedPage {
        val url = base.newBuilder().addPathSegments("api/videos")
            .addQueryParameter("limit", "15")
            // Shorts have a row of their own on Home
            .addQueryParameter("format", "video")
            .apply { cursor?.let { addQueryParameter("cursor", it) } }
            .build()
        val page = get<ListEnvelope>(url, what = "api/videos")
        return VideoFeedPage(page.data.map { it.toSummary() }, page.cursor)
    }

    override suspend fun video(id: String): VideoDetail {
        val safeId = SafeInput.requirePathSegment(id, "videoId")
        val dto = get<VideoDto>(base.newBuilder().addPathSegments("api/videos").addPathSegment(safeId).build(), what = "video $safeId")
        return dto.toDetail()
    }

    override suspend fun audioStream(videoId: String, bearerToken: String?): AudioStream {
        val safeId = SafeInput.requirePathSegment(videoId, "videoId")
        // E14-D3: the route is signed-in only. Without a token the answer is a refusal, never a fallback.
        if (bearerToken.isNullOrBlank()) return AudioStream.Refused(status = 401, code = "unauthorized")
        val url = base.newBuilder()
            .addPathSegments("api/v1/videos")
            .addPathSegment(safeId)
            .addPathSegment("audio")
            .build()
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("Authorization", "Bearer $bearerToken")
            .build()
        return withContext(Dispatchers.IO) {
            client.newCall(req).execute().use { resp ->
                val body = resp.body.string()
                val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
                if (!resp.isSuccessful) {
                    return@use AudioStream.Refused(resp.code, (root?.get("code") as? JsonPrimitive)?.contentOrNull)
                }
                // Spec response: `{ videoId, format: "hls", url, contentType, trackId?, tracks }`.
                val streamUrl = (root?.get("url") as? JsonPrimitive)?.contentOrNull
                if (streamUrl.isNullOrBlank() || !SafeInput.isSafeBrowserUrl(streamUrl)) {
                    AudioStream.Refused(resp.code, "invalid_response")
                } else {
                    AudioStream.Available(streamUrl, (root["trackId"] as? JsonPrimitive)?.contentOrNull)
                }
            }
        }
    }

    override suspend fun viewerFeatures(bearerToken: String?): UserFeatures? = withContext(Dispatchers.IO) {
        val url = base.newBuilder().addPathSegments("api/me/features").build()
        val reqBuilder = Request.Builder().url(url).header("Accept", "application/json")
        if (!bearerToken.isNullOrBlank()) reqBuilder.header("Authorization", "Bearer $bearerToken")
        runCatching {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                when {
                    // The server answered "not for you": that is an answer (everything off), not a failure.
                    resp.code == 401 || resp.code == 403 -> UserFeatures.NONE
                    !resp.isSuccessful -> null
                    else -> parseFeatures(resp.body.string())
                }
            }
        }.onFailure { AunLog.w("catalog", "features fetch failed", "error" to it.message) }
            .getOrNull()
    }

    private fun parseFeatures(body: String): UserFeatures? {
        val root = json.parseToJsonElement(body) as? JsonObject ?: return null
        val container = (root["result"] as? JsonObject) ?: (root["data"] as? JsonObject) ?: root
        val flags = (container["features"] as? JsonObject) ?: return null
        val on = flags.entries
            .filter { (_, v) -> (v as? JsonPrimitive)?.booleanOrNull == true }
            .map { (k, _) -> k }
            .toSet()
        return UserFeatures(on)
    }

    /**
     * The website's related shelf: `GET /api/recommendations` for the video (a numbered series' next video first,
     * flagged `seriesNext`), then same-category and trending videos to fill it when that is short or fails.
     */
    override suspend fun related(video: VideoDetail, limit: Int): List<VideoSummary> {
        val recommended = runCatching {
            list("api/recommendations", "videoId" to video.id, "limit" to "$limit")
        }.getOrDefault(emptyList()).filterNot { it.id == video.id }
        if (recommended.size >= limit) return recommended.take(limit)
        return (recommended + similar(video, limit)).distinctBy { it.id }.take(limit)
    }

    private suspend fun similar(video: VideoDetail, limit: Int): List<VideoSummary> {
        val category = video.summary.category
        val sameCategory = if (category != null) {
            runCatching {
                val safeCategory = SafeInput.requirePathSegment(category, "category")
                val url = base.newBuilder()
                    .addPathSegments("api/videos/sections/by-category")
                    .addPathSegment(safeCategory)
                    .addQueryParameter("limit", "${limit + 1}")
                    .build()
                get<ListEnvelope>(url, what = "api/videos/sections/by-category").data.map { it.toSummary() }
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val trending = if (sameCategory.size <= limit) {
            runCatching { list("api/videos/sections/trending", "limit" to "${limit + 1}") }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        return (sameCategory + trending).distinctBy { it.id }.filterNot { it.id == video.id }.take(limit)
    }

    override suspend fun search(query: String, limit: Int): List<VideoSummary> =
        list("api/videos/search", "q" to query, "limit" to "$limit")

    override suspend fun discoverySearch(query: DiscoveryQuery, cursor: String?): DiscoveryPage {
        val url = base.newBuilder().addPathSegments("api/search").apply {
            query.parameters.forEach { (key, value) -> addQueryParameter(key, value) }
            addQueryParameter("limit", "20")
            cursor?.let { addQueryParameter("cursor", it) }
        }.build()
        return get(url, what = "api/search")
    }

    override suspend fun discoveryExplore(language: String?): DiscoveryExplore {
        val url = base.newBuilder().addPathSegments("api/explore").apply {
            language?.let { addQueryParameter("language", it) }
        }.build()
        return get(url, what = "api/explore")
    }

    override suspend fun exploreTrending(language: String?): ExploreTrending {
        val url = base.newBuilder().addPathSegments("api/trending")
            .addQueryParameter("period", "week")
            .addQueryParameter("limit", "12")
            .apply { language?.let { addQueryParameter("language", it) } }
            .build()
        val trending = try {
            get<ExploreTrendingEnvelope>(url, what = "api/trending")
        } catch (_: CoreError) {
            ExploreTrendingEnvelope()
        }
        if (trending.data.isNotEmpty()) return ExploreTrending(trending.data, trending.rail?.label)
        val fallback = DiscoveryQuery("", type = "video", date = "month", language = language, sort = "popular")
        val videos = discoverySearch(fallback, cursor = null).results.mapNotNull { it.video }.take(12)
        return ExploreTrending(videos, "popular_this_month")
    }

    override suspend fun discoveryCategories(): List<DiscoveryCategory> {
        val url = base.newBuilder().addPathSegments("api/categories").build()
        return get<DiscoveryCategoryEnvelope>(url, what = "api/categories").result.categories
    }

    override suspend fun discoverySuggestions(query: String): List<DiscoverySuggestion> = suggestions(query, null)

    override suspend fun discoveryChannelSuggestions(query: String): List<DiscoverySuggestion> = suggestions(query, "channel")

    private suspend fun suggestions(query: String, type: String?): List<DiscoverySuggestion> {
        val url = base.newBuilder().addPathSegments("api/search/suggestions")
            .addQueryParameter("q", query.trim().take(100))
            .addQueryParameter("limit", "8")
            .apply { type?.let { addQueryParameter("types", it) } }
            .build()
        val payload = get<kotlinx.serialization.json.JsonElement>(url, what = "api/search/suggestions")
        val items = (payload as? JsonObject)?.get("data") ?: payload
        return json.decodeFromJsonElement(
            ServerRowsSerializer(DiscoverySuggestion.serializer()),
            items
        )
    }

    private suspend fun list(path: String, vararg query: Pair<String, String>): List<VideoSummary> {
        val url = base.newBuilder().addPathSegments(path).apply { query.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        return get<ListEnvelope>(url, what = path).data.map { it.toSummary() }
    }

    /** A session that cannot be refreshed reads as a guest. */
    private suspend fun viewerToken(): String? = try {
        accessToken()?.ifBlank { null }
    } catch (e: CoreError) {
        AunLog.w("catalog", "no viewer token", "error" to e.message)
        null
    }

    private suspend inline fun <reified T> get(
        url: HttpUrl,
        what: String,
        token: String? = null
    ): T = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("Accept", "application/json")
            .apply { if (token != null) header("Authorization", "Bearer $token") }
            .build()
        val body = try {
            client.newCall(request).execute().use { response ->
                when {
                    response.code == 404 -> throw CoreError.NotFound(what)
                    !response.isSuccessful -> throw CoreError.Http(response.code)
                    else -> response.body.string()
                }
            }
        } catch (e: IOException) {
            AunLog.w("catalog", "network error", "path" to url.encodedPath, "error" to e.message)
            throw CoreError.Network(e)
        }
        try {
            json.decodeFromString<T>(body)
        } catch (e: SerializationException) {
            AunLog.e("catalog", "decode failed", e, "path" to url.encodedPath)
            throw CoreError.Decode(e)
        } catch (e: IllegalArgumentException) {
            throw CoreError.Decode(e)
        }
    }
}
