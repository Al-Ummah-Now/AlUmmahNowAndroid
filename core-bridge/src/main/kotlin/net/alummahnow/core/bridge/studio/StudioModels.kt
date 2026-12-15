package net.alummahnow.core.bridge.studio

/** A signed-in account on this device (no secrets). */
data class StudioAccount(
    val userId: String,
    val displayName: String?,
    val email: String?,
    val avatarUrl: String?,
    val activeChannelId: String?,
    /** The refresh token was rejected: the account must sign in again. */
    val needsReauth: Boolean
) {
    val label: String get() = displayName?.takeIf { it.isNotBlank() } ?: email ?: userId
}

/** A channel the active account owns or holds a role on (`GET /api/channels/access`). */
data class StudioChannel(
    val id: String,
    val name: String,
    val nameLocalized: Map<String, String> = emptyMap(),
    val handle: String? = null,
    val avatarUrl: String? = null,
    val role: ChannelRole = ChannelRole.OWNER,
    val capabilities: Set<String> = emptySet(),
    val isMain: Boolean = false,
    val isSuspended: Boolean = false
) {
    fun localizedName(language: String): String = nameLocalized[language]?.takeIf { it.isNotBlank() } ?: name
    fun can(capability: String): Boolean = role == ChannelRole.OWNER || capability in capabilities

    companion object {
        const val VIDEO_UPLOAD = "video.upload"
        const val VIDEO_VIEW_PRIVATE = "video.view_private"
        const val VIDEO_EDIT = "video.edit"
        const val VIDEO_DELETE = "video.delete"
        const val VIDEO_SCHEDULE = "video.schedule"
        const val PLAYLIST_MANAGE = "playlist.manage"
        const val COMMENT_MODERATE = "comment.moderate"
        const val ANALYTICS_VIEW = "analytics.view"
    }
}

enum class ChannelRole(val apiValue: String) {
    OWNER("owner"),
    ADMIN("admin"),
    EDITOR("editor"),
    MODERATOR("moderator"),

    /** Unrecognized or omitted role: grants nothing on its own (fail closed; only explicit capabilities apply). */
    UNKNOWN("");

    companion object {
        fun from(value: String?): ChannelRole = entries.firstOrNull { it != UNKNOWN && it.apiValue == value } ?: UNKNOWN
    }
}

/** Studio content tabs, the server's statuses in its order. [DELETED] lists soft-deleted videos that can still be restored. */
enum class ContentStatus(val apiValue: String) {
    PUBLISHED("published"),
    SCHEDULED("scheduled"),
    DRAFTS("drafts"),
    PROCESSING("processing"),

    /** Checked, or waiting for a person, before anyone but its team sees it. */
    IN_REVIEW("in_review"),

    /** A reviewer turned it down. */
    NOT_APPROVED("not_approved"),
    FAILED("failed"),
    DELETED("deleted");

    companion object {
        fun from(value: String?): ContentStatus? = entries.firstOrNull { it.apiValue == value }
    }
}

/** Where a video is in review. Statuses that change nothing for the creator (approved, checked afterwards) are none. */
enum class ReviewStep(val apiValue: String) {
    CHECKING("checking"),
    HELD("in_review"),
    APPEALED("appealed"),
    REJECTED("rejected");

    companion object {
        fun from(value: String?): ReviewStep? = entries.firstOrNull { it.apiValue == value }
    }
}

data class VideoReview(
    val step: ReviewStep,
    /** How long the automated check usually takes. */
    val etaMinutes: Int = DEFAULT_ETA_MINUTES,
    /** Why it was turned down: one of the server's reason codes. */
    val reason: String? = null,
    /** It can be appealed once. */
    val appealUsed: Boolean = false
) {
    companion object {
        const val DEFAULT_ETA_MINUTES = 5
    }
}

enum class VisibilityFilter(val apiValue: String) { ALL("all"), PUBLIC("public"), PRIVATE("private") }

enum class ContentSort(val apiValue: String) { NEWEST("newest"), OLDEST("oldest"), VIEWS("views"), TITLE("title") }

data class ContentQuery(
    val channelId: String,
    val status: ContentStatus = ContentStatus.PUBLISHED,
    val text: String = "",
    val visibility: VisibilityFilter = VisibilityFilter.ALL,
    val sort: ContentSort = ContentSort.NEWEST,
    val cursor: String? = null,
    val limit: Int = 30
)

/** Video visibility as the API models it: `isPublic` (+ `isDraft` once drafts ship). */
enum class Visibility { PUBLIC, PRIVATE }

data class StudioVideo(
    val id: String,
    val title: String,
    val description: String = "",
    val thumbnailUrl: String? = null,
    val isPublic: Boolean = true,
    val isDraft: Boolean = false,
    val status: ContentStatus? = null,
    val views: Long = 0,
    val likes: Long = 0,
    val comments: Long = 0,
    val durationSeconds: Double? = null,
    val category: String? = null,
    val language: String? = null,
    val tags: List<String> = emptyList(),
    val titleLocalized: Map<String, String> = emptyMap(),
    val descriptionLocalized: Map<String, String> = emptyMap(),
    /** ISO 8601. */
    val createdAt: String? = null,
    /** ISO 8601, for deleted videos. */
    val deletedAt: String? = null,
    /** ISO 8601: restore is possible until then (30 days after delete). */
    val restorableUntil: String? = null,
    val uploadFailureReason: String? = null,
    val review: VideoReview? = null
)

data class ContentPage(
    val items: List<StudioVideo>,
    val cursor: String?,
    /** How long a held video waits for a person now, when that is known. */
    val reviewQueueMinutes: Int? = null
)

data class ContentCounts(
    val published: Int = 0,
    val scheduled: Int = 0,
    val drafts: Int = 0,
    val processing: Int = 0,
    val failed: Int = 0,
    val inReview: Int = 0,
    val notApproved: Int = 0
)

/** A single-video edit (`PUT /api/videos/{id}`): only non-null fields change. */
data class VideoEdit(
    val title: String? = null,
    val description: String? = null,
    val titleLocalized: Map<String, String>? = null,
    val descriptionLocalized: Map<String, String>? = null,
    val isPublic: Boolean? = null,
    /** A category value, or [CLEAR] to remove it. */
    val category: String? = null,
    val language: String? = null,
    val tags: List<String>? = null
) {
    companion object {
        const val CLEAR = "\u0000clear"
    }
}

/** `POST /api/videos/bulk-update` changes (≤ [MAX_BULK] videos). */
data class BulkChanges(
    val isPublic: Boolean? = null,
    /** A category value, or [VideoEdit.CLEAR]. */
    val category: String? = null,
    val addTags: List<String> = emptyList(),
    val removeTags: List<String> = emptyList()
) {
    val isEmpty: Boolean get() = isPublic == null && category == null && addTags.isEmpty() && removeTags.isEmpty()

    companion object {
        const val MAX_BULK = 50
        const val MAX_TAGS = 30
        const val MAX_TAG_LENGTH = 50
    }
}

data class BulkItemResult(val videoId: String, val success: Boolean, val error: String? = null)

data class BulkResult(val items: List<BulkItemResult>) {
    val succeeded: Int get() = items.count { it.success }
    val failed: Int get() = items.count { !it.success }
    val failedIds: List<String> get() = items.filterNot { it.success }.map { it.videoId }
}

data class StudioPlaylist(
    val id: String,
    val title: String,
    val isPublic: Boolean,
    val titleLocalized: Map<String, String> = emptyMap(),
    val descriptionLocalized: Map<String, String> = emptyMap(),
    val description: String = ""
) {
    fun localizedTitle(language: String): String = localizedText(title, titleLocalized, language)

    fun localizedDescription(language: String): String = localizedText(description, descriptionLocalized, language)

    private fun localizedText(base: String, localized: Map<String, String>, language: String): String {
        val key = language.substringBefore('-').substringBefore('_').lowercase()
        return localized[key]?.trim()?.ifEmpty { null } ?: base
    }
}

data class CreatorAccess(
    val canUpload: Boolean,
    val canCreateChannel: Boolean,
    val tierName: String?,
    val termsAccepted: Boolean? = null,
    /** The version of the Terms to accept; null when the server gives none (the switch is off). */
    val termsVersion: String? = null
)

/** Comments on the channel's videos and posts (`GET /api/channels/{id}/comments?tab=held`): what is waiting for review. */
data class CommentsSummary(
    val held: Int,
    val inbox: Int,
    val items: List<HeldComment> = emptyList(),
    val nextCursor: String? = null
)

data class HeldComment(
    val id: String,
    val text: String,
    val authorName: String,
    val authorId: String?,
    val kind: String?,
    val targetId: String?,
    val platformHold: Boolean
) {
    val canModerate: Boolean get() = !platformHold && (kind == "video" || kind == "post") && targetId != null
}

enum class CommentModeration(val apiValue: String) {
    APPROVE("approve"),
    REMOVE("remove")
}

enum class CommentReportReason(val apiValue: String) {
    CHILD_SAFETY("child_safety"),
    INAPPROPRIATE("inappropriate"),
    SPAM("spam"),
    HARASSMENT("harassment"),
    COPYRIGHT("copyright"),
    MISINFORMATION("misinformation"),
    OTHER("other")
}

/**
 * Which user-facing features this person sees (api-videos `GET /api/me/features`, owner rule 2026-11-16).
 * A feature that is off, not configured or not in the tier is invisible: no tab, button or text about it.
 * Only keys the server answered `true` are on; a missing or unknown key is hidden (fail closed).
 */
data class UserFeatures(val enabled: Set<String>) {
    operator fun contains(key: String): Boolean = key in enabled

    val upload: Boolean get() = UPLOAD in enabled
    val eventCalendar: Boolean get() = EVENT_CALENDAR in enabled
    val quietHours: Boolean get() = QUIET_HOURS in enabled
    val listenMode: Boolean get() = LISTEN_MODE in enabled
    val offlineDownloads: Boolean get() = OFFLINE_DOWNLOADS in enabled
    val duplicates: Boolean get() = DUPLICATES in enabled
    val studioDuplicates: Boolean get() = STUDIO_DUPLICATES in enabled

    /** Suggested playlists and the picker's Suggested list (wiki AUN-PLAYLIST-SUGGEST): needs `playlist.manage`. */
    val playlistSuggestions: Boolean get() = PLAYLIST_SUGGESTIONS in enabled

    companion object {
        const val UPLOAD = "upload"
        const val EVENT_CALENDAR = "eventCalendar"
        const val QUIET_HOURS = "quietHours"
        const val LISTEN_MODE = "listenMode"
        const val OFFLINE_DOWNLOADS = "offlineDownloads"
        const val DUPLICATES = "duplicates"
        const val STUDIO_DUPLICATES = "studioDuplicates"
        const val PLAYLIST_SUGGESTIONS = "playlistSuggestions"

        /** Every feature hidden: what the app uses before it has read the answer. */
        val NONE = UserFeatures(emptySet())
    }
}

/** Analytics window. [days] null = all time. */
enum class AnalyticsRange(val days: Int?) { LAST_7(7), LAST_28(28), LAST_90(90), LAST_365(365) }

data class DailyMetric(
    val date: String,
    val views: Long,
    val likes: Long,
    val comments: Long,
    val subscribers: Long,
    val watchTimeSeconds: Long
)

data class VideoStat(
    val videoId: String,
    val title: String,
    val thumbnailUrl: String?,
    val views: Long,
    val likes: Long,
    val comments: Long,
    val watchTimeSeconds: Long,
    val avgViewDurationSeconds: Double,
    /** Per-language titles, shown like the Content list (`titleLocalized[language]`, else [title]). */
    val titleLocalized: Map<String, String> = emptyMap()
)

data class ChannelAnalytics(
    val totalViews: Long,
    val totalVideos: Long,
    val totalSubscribers: Long,
    val totalLikes: Long,
    val totalComments: Long,
    val avgViewsPerVideo: Double,
    val engagementRate: Double,
    val topVideos: List<VideoStat>,
    val daily: List<DailyMetric>
) {
    val watchTimeSeconds: Long get() = daily.sumOf { it.watchTimeSeconds }
}

/** Search-as-you-type suggestion from aun-search (`GET /api/search/suggestions`). */
data class StudioSuggestion(val text: String, val videoId: String?, val subtitle: String?)

/** The values the API accepts. Labels live in `:design` resources (`aun_category_*`). */
object VideoCategories {
    val all: List<String> = listOf(
        "quran_recitation", "quran_tafsir", "hadith_studies", "islamic_history", "fiqh", "aqeedah", "dawah",
        "khutbah", "islamic_lectures", "islamic_nasheed", "islamic_kids", "islamic_news", "hajj_umrah",
        "ramadan", "islamic_lifestyle"
    )
}

/** `language` values `PUT /api/videos/{id}` accepts. */
object VideoLanguages {
    val all: List<String> = listOf("ar", "en", "ur", "fr")
}
