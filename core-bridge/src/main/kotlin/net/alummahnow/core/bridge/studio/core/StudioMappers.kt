package net.alummahnow.core.bridge.studio.core

import java.time.Duration
import java.time.Instant
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import net.alummahnow.core.bridge.studio.AttentionReason
import net.alummahnow.core.bridge.studio.BulkItemResult
import net.alummahnow.core.bridge.studio.BulkResult
import net.alummahnow.core.bridge.studio.ChannelAnalytics
import net.alummahnow.core.bridge.studio.ChannelRole
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.CreatorAccess
import net.alummahnow.core.bridge.studio.DailyMetric
import net.alummahnow.core.bridge.studio.ReviewStep
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.StudioPlaylist
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.core.bridge.studio.UpgradeMode
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.core.bridge.studio.VideoReview
import net.alummahnow.core.bridge.studio.VideoSchedule
import net.alummahnow.core.bridge.studio.VideoStat
import net.alummahnow.core.bridge.studio.widgets.WidgetAudience

/** JSON → model mapping, kept pure for unit tests. */
object StudioMappers {
    /**
     * `GET /api/me/features` → [UserFeatures]. Only a JSON `true` turns a key on; anything else (false, a string,
     * missing, an unreadable body) is hidden, like shared-types' `parseUserFeatures`.
     */
    fun features(body: String): UserFeatures {
        val root = runCatching { J.parse(body).obj() }.getOrNull() ?: return UserFeatures.NONE
        val map = root.o("features") ?: root.unwrap().obj()?.o("features") ?: return UserFeatures.NONE
        val on = map.filterValues { v -> (v as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull == true }.keys
        return UserFeatures(on)
    }

    fun channel(o: JsonObject): StudioChannel? {
        val id = o.s("id") ?: return null
        return StudioChannel(
            id = id,
            name = o.s("name") ?: o.s("handle") ?: id,
            nameLocalized = o.strMap("nameLocalized"),
            handle = o.s("handle"),
            avatarUrl = o.s("avatarUrl"),
            role = ChannelRole.from(o.s("role")),
            capabilities = o.strList("capabilities").toSet(),
            isMain = o.b("isMain") == true,
            isSuspended = o.b("isSuspended") == true
        )
    }

    /** `POST /api/channels` → the new channel. Its creator owns it; the answer has no role. */
    fun createdChannel(body: String): StudioChannel? {
        val result = J.parse(body).unwrap().obj() ?: return null
        return (result.o("channel") ?: result).let(::channel)?.copy(role = ChannelRole.OWNER)
    }

    fun channels(body: String): List<StudioChannel> {
        val root = J.parse(body)
        val list = root.unwrap().arr() ?: root.obj()?.a("data") ?: return emptyList()
        return list.mapNotNull { it.obj()?.let(::channel) }
    }

    /**
     * `GET /api/me/creator` → [CreatorAccess]. Only a JSON boolean counts as an answer about the Terms; a missing,
     * null or malformed `termsAccepted` is `null` (no gate), because the server itself refuses the upload.
     */
    fun creatorAccess(body: String): CreatorAccess {
        val r = J.parse(body).unwrap().obj() ?: JsonObject(emptyMap())
        val termsAccepted = (r["termsAccepted"] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull
        return CreatorAccess(
            canUpload = r.b("canUpload") == true,
            canCreateChannel = r.b("canCreateChannel") == true,
            tierName = r.o("tier")?.s("name"),
            termsAccepted = termsAccepted,
            termsVersion = (r["termsVersion"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.ifEmpty { null },
            tierHasChannels = r.o("tier")?.b("channels") == true,
            upgradeMode = UpgradeMode.from(r.s("upgradeMode")),
            pendingDeletion = r.b("pendingDeletion") == true
        )
    }

    /** Studio status from a video's fields (same order as the server's `studioStatusOf`). */
    fun deriveStatus(o: JsonObject): ContentStatus {
        val upload = o.s("uploadStatus")
        val processing = o.s("processingStatus")
        val schedule = o.s("scheduledPublishStatus")
        val review = ReviewStep.from(o.o("review")?.s("status"))
        return when {
            upload == "failed" || processing == "failed" || schedule == "failed" -> ContentStatus.FAILED
            upload in setOf("initiated", "uploading", "processing") ||
                processing in setOf("pending", "processing", "transcoding") -> ContentStatus.PROCESSING
            review == ReviewStep.REJECTED -> ContentStatus.NOT_APPROVED
            review != null -> ContentStatus.IN_REVIEW
            schedule in setOf("scheduled", "publishing") -> ContentStatus.SCHEDULED
            o.b("isDraft") == true -> ContentStatus.DRAFTS
            else -> ContentStatus.PUBLISHED
        }
    }

    fun video(o: JsonObject): StudioVideo? {
        val v = o.o("video") ?: o
        val id = v.s("id") ?: v.s("videoId") ?: return null
        return StudioVideo(
            id = id,
            title = v.s("title").orEmpty(),
            description = v.s("description").orEmpty(),
            thumbnailUrl = v.s("thumbnailUrl"),
            isPublic = v.b("isPublic") ?: true,
            isDraft = v.b("isDraft") == true,
            status = ContentStatus.from(v.s("studioStatus")) ?: deriveStatus(v),
            views = v.l("views"),
            likes = v.l("likesCount"),
            comments = v.l("commentsCount"),
            durationSeconds = v.d("duration"),
            category = v.s("category"),
            language = v.s("language"),
            tags = v.strList("tags"),
            titleLocalized = v.strMap("titleLocalized"),
            descriptionLocalized = v.strMap("descriptionLocalized"),
            createdAt = v.s("dateCreated"),
            deletedAt = o.s("deletedAt") ?: v.s("deletedAt"),
            restorableUntil = o.s("restorableUntil") ?: v.s("restorableUntil"),
            uploadFailureReason = v.s("uploadFailureReason") ?: v.s("processingIssueKind"),
            review = v.o("review")?.let(::review),
            attention = v.strList("attention").mapNotNull(AttentionReason::from).distinct().sortedBy { it.ordinal },
            duplicateGroupId = v.s("duplicateGroupId")?.ifEmpty { null },
            originalFilename = v.s("originalFilename")?.trim()?.ifEmpty { null },
            fileSize = v.l("fileSize").takeIf { it > 0 },
            failureKind = v.s("failureKind"),
            failureRecovery = v.o("processingFailure")?.s("recovery"),
            failureReason = v.o("processingFailure")?.s("reason"),
            channelId = v.s("channelId"),
            madeForKids = v.b("madeForKids") == true,
            schedule = schedule(v.s("scheduledPublishDate"), v.s("scheduledPublishStatus")),
            isHeldForPremiere = v.o("premiereHold")?.s("streamId") != null
        )
    }

    /** `GET /api/videos/{id}/schedule`: every video answers, one without a time with `isScheduled` false. */
    fun schedule(o: JsonObject): VideoSchedule? =
        if (o.b("isScheduled") == false) null else schedule(o.s("scheduledPublishDate"), o.s("status"))

    /** A canceled, failed or published schedule keeps its date on the video: only one still to come counts. */
    private fun schedule(at: String?, status: String?): VideoSchedule? = when {
        at.isNullOrBlank() -> null
        status == "publishing" -> VideoSchedule(at, isPublishing = true)
        status.isNullOrEmpty() || status == "scheduled" -> VideoSchedule(at)
        else -> null
    }

    private fun review(o: JsonObject): VideoReview? {
        val step = ReviewStep.from(o.s("status")) ?: return null
        val eta = runCatching { Duration.between(Instant.parse(o.s("since")), Instant.parse(o.s("etaAt"))) }.getOrNull()
        return VideoReview(
            step = step,
            etaMinutes = eta?.let { (it.seconds / SECONDS_PER_MINUTE).roundToInt() }?.takeIf { it > 0 } ?: VideoReview.DEFAULT_ETA_MINUTES,
            reason = o.s("reasonCode"),
            appealUsed = o.b("appealUsed") == true
        )
    }

    fun bulk(body: String, requested: List<String>): BulkResult {
        val root = J.parse(body).obj() ?: return BulkResult(requested.map { BulkItemResult(it, true) })
        val results = root.a("results").ifEmpty { root.o("result")?.a("results") ?: root.a("items") }
        if (results.isEmpty()) return BulkResult(requested.map { BulkItemResult(it, root.b("success") != false) })
        return BulkResult(
            results.mapNotNull { e ->
                e.obj()?.let { r -> r.s("videoId")?.let { BulkItemResult(it, r.b("success") == true, r.s("error")) } }
            }
        )
    }

    fun playlist(o: JsonObject): StudioPlaylist? {
        val id = o.s("id") ?: return null
        return StudioPlaylist(
            id = id,
            title = o.s("title").orEmpty(),
            isPublic = o.b("isPublic") ?: true,
            titleLocalized = o.playlistTextMap("titleLocalized"),
            descriptionLocalized = o.playlistTextMap("descriptionLocalized"),
            description = o.s("description").orEmpty(),
            videoIds = o.strList("videos")
        )
    }

    private fun JsonObject.playlistTextMap(key: String): Map<String, String> =
        o(key)?.mapNotNull { (language, value) ->
            (value as? JsonPrimitive)?.takeIf { it.isString }?.let { language to it.content }
        }?.toMap().orEmpty()

    private fun videoStat(v: JsonObject): VideoStat? = v.s("videoId")?.let {
        VideoStat(
            videoId = it,
            title = v.s("title").orEmpty(),
            thumbnailUrl = v.s("thumbnailUrl"),
            views = v.l("views"),
            likes = v.l("likes"),
            comments = v.l("comments"),
            watchTimeSeconds = v.l("watchTime"),
            avgViewDurationSeconds = v.d("avgViewDuration") ?: 0.0,
            titleLocalized = v.strMap("titleLocalized")
        )
    }

    /** `GET /api/channels/{id}/analytics/top-content`: the videos of a period by their views in it. */
    fun topContent(o: JsonObject): List<VideoStat> = o.a("items").mapNotNull { it.obj()?.let(::videoStat) }

    fun analytics(o: JsonObject): ChannelAnalytics = ChannelAnalytics(
        totalViews = o.l("totalViews"),
        totalVideos = o.l("totalVideos"),
        totalSubscribers = o.l("totalSubscribers"),
        totalLikes = o.l("totalLikes"),
        totalComments = o.l("totalComments"),
        avgViewsPerVideo = o.d("avgViewsPerVideo") ?: 0.0,
        engagementRate = o.d("avgEngagementRate") ?: o.d("engagementRate") ?: 0.0,
        topVideos = o.a("topPerformingVideos").mapNotNull { it.obj()?.let(::videoStat) },
        daily = daily(o)
    )

    /** `recentMetrics`, oldest first; a video's days have no subscribers. */
    fun daily(o: JsonObject): List<DailyMetric> = o.a("recentMetrics").mapNotNull { e ->
        e.obj()?.let { m ->
            m.s("date")?.let {
                DailyMetric(it, m.l("views"), m.l("likes"), m.l("comments"), m.l("subscribers"), m.l("watchTime"))
            }
        }
    }.sortedBy { it.date }

    fun audience(traffic: JsonObject) = WidgetAudience(
        traffic.l("totalViews"),
        traffic.countMap("sources"),
        traffic.countMap("countries"),
        traffic.countMap("devices")
    )

    private const val SECONDS_PER_MINUTE = 60.0
}
