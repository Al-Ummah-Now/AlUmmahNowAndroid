package net.alummahnow.core.bridge.studio.core

import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import net.alummahnow.core.PathCall
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.AnalyticsWindow
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.widgets.ChannelDays
import net.alummahnow.core.bridge.studio.widgets.WidgetAudience
import net.alummahnow.core.bridge.studio.widgets.WidgetChannel
import net.alummahnow.core.bridge.studio.widgets.WidgetDay
import net.alummahnow.core.bridge.studio.widgets.WidgetLatest
import net.alummahnow.core.bridge.studio.widgets.WidgetLive
import net.alummahnow.core.bridge.studio.widgets.WidgetSource
import net.alummahnow.core.bridge.studio.widgets.WidgetStream
import net.alummahnow.core.bridge.studio.widgets.WidgetVideo

/** [WidgetSource] over aun-core. [execute] acts as one account, whoever is active. Reads only: it never writes to the server. */
class CoreWidgetSource(
    private val now: () -> Instant = Instant::now,
    private val execute: suspend (PathCall) -> String
) : WidgetSource {

    private suspend fun get(path: String, params: Map<String, String>, query: Map<String, String>, channelId: String? = null): JsonElement =
        withContext(Dispatchers.IO) {
            val body = coreCall {
                execute(
                    PathCall(
                        method = "GET",
                        pathTemplate = path,
                        pathParams = params,
                        query = query,
                        headers = channelId?.let { mapOf("channelId" to it) }.orEmpty(),
                        bodyJson = null,
                        idempotencyKey = null,
                        authRequired = true
                    )
                )
            }
            try {
                J.parse(body).unwrap()
            } catch (e: kotlinx.serialization.SerializationException) {
                throw CoreError.Decode(e)
            }
        }

    private fun JsonElement.needed(): JsonObject = obj() ?: throw CoreError.Decode(IllegalStateException("Not an object"))

    override suspend fun channels(): List<WidgetChannel> {
        val list = get("/api/channels/access", emptyMap(), emptyMap())
        val rows = list.arr() ?: list.obj()?.a("channels") ?: throw CoreError.Decode(IllegalStateException("No channel list"))
        return rows.mapNotNull { it.obj()?.let(StudioMappers::channel) }.map {
            WidgetChannel(
                id = it.id,
                name = it.name,
                nameLocalized = it.nameLocalized,
                avatarUrl = it.avatarUrl,
                seesAnalytics = it.can(StudioChannel.ANALYTICS_VIEW),
                seesLive = it.can(LIVE_MANAGE)
            )
        }
    }

    private suspend fun analytics(channelId: String, window: AnalyticsWindow, lifetime: Boolean): JsonObject = get(
        "/api/analytics/channels/{channelId}",
        mapOf("channelId" to channelId),
        window.params() + ("includeLifetime" to lifetime.toString())
    ).needed()

    override suspend fun days(channelId: String, window: AnalyticsWindow, lifetime: Boolean): ChannelDays {
        val o = analytics(channelId, window, lifetime)
        return ChannelDays(
            days = days(o),
            totalViews = o.l("totalViews"),
            totalSubscribers = o.l("totalSubscribers"),
            totalVideos = o.l("totalVideos"),
            countedAt = o.s("totalsUpdatedAt")?.let(::epochMs)
        )
    }

    override suspend fun audience(channelId: String, window: AnalyticsWindow): WidgetAudience {
        val t = analytics(channelId, window, lifetime = false).o("traffic") ?: return WidgetAudience()
        return WidgetAudience(t.l("totalViews"), counts(t, "sources"), counts(t, "countries"), counts(t, "devices"))
    }

    private fun counts(o: JsonObject, key: String): Map<String, Long> =
        o.o(key)?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 }?.let { k to it } }?.toMap().orEmpty()

    override suspend fun top(channelId: String, window: AnalyticsWindow, limit: Int): List<WidgetVideo> = get(
        "/api/channels/{id}/analytics/top-content",
        mapOf("id" to channelId),
        window.params() + ("limit" to limit.toString())
    ).needed().a("items").mapNotNull { it.obj() }.mapNotNull { v ->
        val id = v.s("videoId") ?: return@mapNotNull null
        shown(
            WidgetVideo(
                id = id,
                title = v.s("title").orEmpty(),
                titleLocalized = v.strMap("titleLocalized"),
                thumbnailUrl = v.s("thumbnailUrl"),
                isPublic = v.b("isPublic") == true,
                views = v.l("views"),
                averageViewSeconds = v.d("avgViewDuration") ?: 0.0
            )
        )
    }

    /** A private video leaves its title and picture on the server. */
    private fun shown(v: WidgetVideo): WidgetVideo =
        if (v.isPublic) v else v.copy(title = "", titleLocalized = emptyMap(), thumbnailUrl = null)

    override suspend fun latest(channelId: String, window: AnalyticsWindow): WidgetLatest {
        val page = get(
            "/api/channels/{id}/content",
            mapOf("id" to channelId),
            mapOf("status" to "published", "visibility" to "public", "sort" to "newest", "limit" to "1")
        ).needed()
        val video = page.a("items").firstNotNullOfOrNull { it.obj()?.let(StudioMappers::video) }?.takeIf { it.isPublic }
            ?: return WidgetLatest() // Only public videos were asked for.
        val o = get("/api/analytics/videos/{videoId}", mapOf("videoId" to video.id), window.params()).needed()
        val all = days(o)
        // The chart starts on the day it was published: zeros from before that say nothing about the video.
        val published = video.createdAt?.let(::epochMs)?.let { Instant.ofEpochMilli(it).atZone(window.zone).toLocalDate().toString() }
        val days = if (published == null) all else all.filter { it.date >= published }
        return WidgetLatest(
            video = WidgetVideo(video.id, video.title, video.titleLocalized, video.thumbnailUrl, isPublic = true),
            publishedAt = video.createdAt,
            views = o.l("views"),
            likes = o.l("likes"),
            comments = o.l("comments"),
            days = days,
            watchSeconds = o.l("watchTime"),
            averageViewSeconds = o.d("avgViewDuration") ?: 0.0
        )
    }

    override suspend fun live(channelId: String): WidgetLive {
        val answer = get(
            "/api/live-streams",
            emptyMap(),
            mapOf("channelId" to channelId, "kind" to "live", "limit" to LIVE_ROWS.toString()),
            channelId
        )
        val rows = (answer.arr() ?: answer.obj()?.a("data") ?: answer.obj()?.a("items")).orEmpty().mapNotNull { it.obj() }
        val onAir = rows.filter { it.s("status") == "live" }.maxByOrNull { it.s("actualStartTime").orEmpty() }?.let(::stream)
        if (onAir != null) return WidgetLive(onAir = onAir.copy(viewers = viewers(channelId, onAir.id)))
        val from = now().minusMillis(LATE_START_MS).toEpochMilli()
        val next = rows.filter { it.s("status") == "scheduled" }.mapNotNull(::stream)
            .mapNotNull { s -> s.startsAt?.let(::epochMs)?.takeIf { it >= from }?.let { it to s } }
            .minByOrNull { it.first }?.second
        return WidgetLive(next = next)
    }

    private fun stream(o: JsonObject): WidgetStream? {
        val private = o.b("isPrivate") != false || o.b("isHidden") == true
        return WidgetStream(
            id = o.s("id") ?: return null,
            title = if (private) "" else o.s("title").orEmpty(),
            isPrivate = private,
            startsAt = o.s("scheduledStartTime"),
            startedAt = o.s("actualStartTime")
        )
    }

    private suspend fun viewers(channelId: String, streamId: String): Long? {
        val state = get("/api/live-streams/{id}/state", mapOf("id" to streamId), emptyMap(), channelId).needed()
        return (state["viewers"] as? JsonPrimitive)?.longOrNull
    }

    private fun days(o: JsonObject): List<WidgetDay> = o.a("recentMetrics").mapNotNull { it.obj() }.mapNotNull { m ->
        m.s("date")?.let {
            WidgetDay(it.take(DATE_CHARS), m.l("views"), m.l("likes"), m.l("comments"), m.l("subscribers"), m.l("watchTime"))
        }
    }.sortedBy { it.date }

    private fun epochMs(iso: String): Long? = runCatching { Instant.parse(iso).toEpochMilli() }.getOrNull()

    private companion object {
        const val LIVE_MANAGE = "live.manage"
        const val DATE_CHARS = 10
        const val LIVE_ROWS = 30

        /** A scheduled stream that has not begun stays "next" for this long after its time. */
        const val LATE_START_MS = 60 * 60 * 1000L
    }
}
