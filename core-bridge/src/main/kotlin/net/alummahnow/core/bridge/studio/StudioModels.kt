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
        const val LIVE_MANAGE = "live.manage"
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
    /** Every video of the channel but the deleted ones, whatever its status: the list's default where the server has it. */
    ALL("all"),
    PUBLISHED("published"),
    SCHEDULED("scheduled"),
    DRAFTS("drafts"),
    PROCESSING("processing"),

    /** Checked, or waiting for a person, before anyone but its team sees it. */
    IN_REVIEW("in_review"),

    /** A reviewer turned it down. */
    NOT_APPROVED("not_approved"),
    FAILED("failed"),

    /**
     * Not a status of a video: every video of the channel with a problem the creator can act on, whatever its own status,
     * each with its [AttentionReason]s (AlUmmahNow `docs/studio/VIDEO-FILTERS.md`). Offered only where the server counts it.
     */
    NEEDS_ATTENTION("needs_attention"),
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

/** Why a video needs attention, in the order a row lists them (the most blocking first): the server's codes. */
enum class AttentionReason(val apiValue: String) {
    FAILED("failed"),
    NOT_APPROVED("not_approved"),
    STUCK("stuck"),
    DELIVERY("delivery"),
    CAPTION_FAILED("caption_failed"),
    PLACEHOLDER_TITLE("placeholder_title"),
    MISSING_THUMBNAIL("missing_thumbnail"),
    THUMBNAIL_MISMATCH("thumbnail_mismatch"),
    DUPLICATE("duplicate");

    companion object {
        fun from(value: String?): AttentionReason? = entries.firstOrNull { it.apiValue == value }
    }
}

enum class VisibilityFilter(val apiValue: String) { ALL("all"), PUBLIC("public"), PRIVATE("private") }

enum class ContentSort(val apiValue: String) { NEWEST("newest"), OLDEST("oldest"), VIEWS("views"), TITLE("title") }

/** Videos or Shorts (`type`). */
enum class ContentTypeFilter(val apiValue: String) { ALL("all"), VIDEOS("videos"), SHORTS("shorts") }

/** `duration`: under [MEDIUM_MINUTES], [MEDIUM_MINUTES] to [LONG_MINUTES], over [LONG_MINUTES] minutes. */
enum class DurationFilter(val apiValue: String) {
    ALL("all"),
    SHORT("short"),
    MEDIUM("medium"),
    LONG("long");

    companion object {
        const val MEDIUM_MINUTES = 4
        const val LONG_MINUTES = 20
    }
}

/** `uploaded`: within the last N days. */
enum class UploadedFilter(val apiValue: String) { ALL("all"), DAYS_7("7d"), DAYS_30("30d"), DAYS_90("90d"), DAYS_365("365d") }

/**
 * The Videos list's filters (`GET /api/channels/{id}/content`, the web's params). A filter at its default is not set and
 * is not sent. Sort is not a filter: it orders whatever the filters leave.
 */
data class VideoFilters(
    val visibility: VisibilityFilter = VisibilityFilter.ALL,
    val type: ContentTypeFilter = ContentTypeFilter.ALL,
    val duration: DurationFilter = DurationFilter.ALL,
    val uploaded: UploadedFilter = UploadedFilter.ALL,
    val category: String = "",
    val language: String = "",
    val hasTitleSuggestion: Boolean = false,
    /** Only videos in an open duplicate group of the channel (the server's duplicates review). */
    val hasDuplicates: Boolean = false
) {
    /** The query parameters of the filters that are set. */
    fun params(): Map<String, String> = buildMap {
        if (visibility != VisibilityFilter.ALL) put("visibility", visibility.apiValue)
        if (type != ContentTypeFilter.ALL) put("type", type.apiValue)
        if (duration != DurationFilter.ALL) put("duration", duration.apiValue)
        if (uploaded != UploadedFilter.ALL) put("uploaded", uploaded.apiValue)
        if (category.isNotEmpty()) put("category", category)
        if (language.isNotEmpty()) put("language", language)
        if (hasTitleSuggestion) put("hasTitleSuggestion", "true")
        if (hasDuplicates) put(HAS_DUPLICATES_PARAM, "true")
    }

    companion object {
        const val HAS_DUPLICATES_PARAM = "duplicates"
    }
}

data class ContentQuery(
    val channelId: String,
    val status: ContentStatus = ContentStatus.PUBLISHED,
    val text: String = "",
    val filters: VideoFilters = VideoFilters(),
    val sort: ContentSort = ContentSort.NEWEST,
    val cursor: String? = null,
    val limit: Int = 30
) {
    val visibility: VisibilityFilter get() = filters.visibility
}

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
    val review: VideoReview? = null,
    /** Why it needs attention (empty when nothing does, or the server predates it). */
    val attention: List<AttentionReason> = emptyList(),
    /** Its open duplicate group, when it is in one: the Possible duplicate chip opens that group. */
    val duplicateGroupId: String? = null,
    /** The name of the file it was first uploaded with, when the API keeps it ("Look for" when uploading it again). */
    val originalFilename: String? = null,
    /** That file's size in bytes, when the API keeps it (a picked file is compared with it). */
    val fileSize: Long? = null,
    /** Failed list only: "upload" or "publish" (the web's failureKind). */
    val failureKind: String? = null,
    /** What fixes a failed video: "process_again", "upload_again" or "contact_team". */
    val failureRecovery: String? = null,
    /** Why it failed, the web's reason code; a newer server can send one this app doesn't know. */
    val failureReason: String? = null,
    val channelId: String? = null,
    /** Its collaborators are shown to viewers as names only. */
    val madeForKids: Boolean = false,
    /** The time it publishes itself, while one is set. */
    val schedule: VideoSchedule? = null,
    /** It opens with its premiere (wiki E17): it has no publish time of its own. */
    val isHeldForPremiere: Boolean = false
) {
    /** What a failed video can be asked to do again without its file. */
    val failureRetry: FailureRetry?
        get() = when {
            status != ContentStatus.FAILED -> null
            failureKind == "publish" -> FailureRetry.PUBLISH_AGAIN
            failureKind == "upload" && failureRecovery == "process_again" -> FailureRetry.PROCESS_AGAIN
            else -> null
        }

    /** A failed upload whose only fix is sending the file again (Studio's "Upload again", as on the web and Desktop). */
    val needsUploadAgain: Boolean
        get() = failureKind == "upload" && failureRecovery == "upload_again" && (status ?: ContentStatus.FAILED) == ContentStatus.FAILED
}

enum class FailureRetry { PROCESS_AGAIN, PUBLISH_AGAIN }

/** What the server did when asked to process a failed video again. */
enum class ReprocessOutcome(val wire: String) {
    QUEUED("queued"),
    COOLDOWN("cooldown"),
    TEAM_REVIEW("team_review"),
    UPLOAD_AGAIN("upload_again"),
    SKIPPED("skipped"),
    UNAVAILABLE("unavailable");

    companion object {
        /** One this app doesn't know reads as a video the server could not take. */
        fun from(wire: String?): ReprocessOutcome = entries.firstOrNull { it.wire == wire } ?: SKIPPED
    }
}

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
    val notApproved: Int = 0,
    /** Null where the server predates Needs attention: then neither it nor the Uploaded filter is offered. */
    val needsAttention: Int? = null,
    /** Videos in an open duplicate group; null where the server predates the Has duplicates filter (then not offered). */
    val duplicates: Int? = null,
    /** Every video but the deleted; null where the server predates the All list (then Published is the default). */
    val all: Int? = null
) {
    /** How many there are with [status]; null for the lists the server does not count (Recently deleted). */
    fun of(status: ContentStatus): Int? = when (status) {
        ContentStatus.ALL -> all
        ContentStatus.PUBLISHED -> published
        ContentStatus.SCHEDULED -> scheduled
        ContentStatus.DRAFTS -> drafts
        ContentStatus.PROCESSING -> processing
        ContentStatus.IN_REVIEW -> inReview
        ContentStatus.NOT_APPROVED -> notApproved
        ContentStatus.FAILED -> failed
        ContentStatus.NEEDS_ATTENTION -> needsAttention
        ContentStatus.DELETED -> null
    }
}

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
    }
}

data class BulkItemResult(val videoId: String, val success: Boolean, val error: String? = null)

data class BulkResult(val items: List<BulkItemResult>) {
    val succeeded: Int get() = items.count { it.success }
    val failed: Int get() = items.count { !it.success }
    val failedIds: List<String> get() = items.filterNot { it.success }.map { it.videoId }
}

/** The time a private video publishes itself. */
data class VideoSchedule(
    /** ISO 8601. */
    val at: String,
    /** The server is publishing it now. */
    val isPublishing: Boolean = false
)

data class StudioPlaylist(
    val id: String,
    val title: String,
    val isPublic: Boolean,
    val titleLocalized: Map<String, String> = emptyMap(),
    val descriptionLocalized: Map<String, String> = emptyMap(),
    val description: String = "",
    val videoIds: List<String> = emptyList()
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
    val termsVersion: String? = null,
    /** The tier includes channels, whether or not another one may be created now. */
    val tierHasChannels: Boolean = canCreateChannel,
    /** What the website's upgrade page offers; null when the server gives none, and then it is never mentioned. */
    val upgradeMode: UpgradeMode? = null,
    /** The account's videos data is scheduled for deletion: nothing can be created. */
    val pendingDeletion: Boolean = false
)

/** What the website's upgrade page does (shared-types `UPGRADE_MODES`). Closed: the page is not there. */
enum class UpgradeMode(val apiValue: String) {
    REQUEST("request"),
    PAY("pay"),
    CLOSED("closed");

    companion object {
        fun from(value: String?): UpgradeMode? = entries.firstOrNull { it.apiValue == value }
    }
}

/** Whether the videos site restricts an account. */
enum class AccountStanding { GOOD, NO_PROFILE, SUSPENDED, PENDING_DELETION }

/** Why the server did not create a channel. */
enum class ChannelRefusal {
    /** The account's tier has no channels (`uploads_by_invitation`). */
    NOT_ALLOWED,

    /** The account can't own another one (`channel_limit`). */
    NO_MORE,
    TERMS_REQUIRED,

    /** The account already has a channel with this name (409). */
    NAME_TAKEN,
    NAME_INVALID,

    /** The account has no videos profile yet (404). */
    NO_PROFILE,
    SUSPENDED,
    PENDING_DELETION
}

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
    val platformHold: Boolean,
    /** Names [text]: a decision counts only for the text it was made on. */
    val textVersion: String? = null,
    /** The comment is up and only its new [text] waits: what everyone sees now. */
    val publicText: String? = null
) {
    val canModerate: Boolean get() = !platformHold && (kind == "video" || kind == "post") && targetId != null
}

enum class CommentModeration(val apiValue: String) {
    APPROVE("approve"),
    REMOVE("remove"),

    /** Refuses the waiting new text; the comment stays up with [HeldComment.publicText]. */
    KEEP_TEXT("discard_edit")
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
data class UserFeatures(val enabled: Set<String>, val disabled: Set<String> = emptySet()) {
    operator fun contains(key: String): Boolean = key in enabled

    /** The Quran Foundation credit in the player: shown unless the answer says `false` (the website's `!== false`). */
    val playerCredits: Boolean get() = PLAYER_CREDITS !in disabled

    /** "Download captions" in the player's Captions menu. */
    val viewerCaptionDownload: Boolean get() = VIEWER_CAPTION_DOWNLOAD in enabled

    val upload: Boolean get() = UPLOAD in enabled

    /** Going live, for this channel: the site's switch and the channel owner's tier together. */
    val live: Boolean get() = LIVE in enabled
    val eventCalendar: Boolean get() = EVENT_CALENDAR in enabled
    val quietHours: Boolean get() = QUIET_HOURS in enabled
    val listenMode: Boolean get() = LISTEN_MODE in enabled
    val offlineDownloads: Boolean get() = OFFLINE_DOWNLOADS in enabled
    val duplicates: Boolean get() = DUPLICATES in enabled
    val studioDuplicates: Boolean get() = STUDIO_DUPLICATES in enabled

    /** Suggested playlists and the picker's Suggested list (wiki AUN-PLAYLIST-SUGGEST): needs `playlist.manage`. */
    val playlistSuggestions: Boolean get() = PLAYLIST_SUGGESTIONS in enabled

    /** Naming other channels on a video, invitations and joined videos (wiki AUN-958). */
    val collaborations: Boolean get() = COLLABORATIONS in enabled

    /** Our own ads for this person: never for a paying member. Read only through `OwnAds`. */
    val ads: Boolean get() = ADS in enabled

    companion object {
        const val ADS = "ads"
        const val UPLOAD = "upload"
        const val LIVE = "live"
        const val EVENT_CALENDAR = "eventCalendar"
        const val QUIET_HOURS = "quietHours"
        const val LISTEN_MODE = "listenMode"
        const val OFFLINE_DOWNLOADS = "offlineDownloads"
        const val DUPLICATES = "duplicates"
        const val STUDIO_DUPLICATES = "studioDuplicates"
        const val PLAYLIST_SUGGESTIONS = "playlistSuggestions"
        const val COLLABORATIONS = "collaborations"
        const val PLAYER_CREDITS = "playerCredits"
        const val VIEWER_CAPTION_DOWNLOAD = "viewerCaptionDownload"

        /** Every feature hidden: what the app uses before it has read the answer. */
        val NONE = UserFeatures(emptySet())
    }
}

/** Analytics window. [days] null = all time. */
enum class AnalyticsRange(val days: Int) { LAST_7(7), LAST_28(28), LAST_90(90), LAST_365(365) }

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

    /** What the period's days add up to: the totals above are since the channel began. */
    val periodViews: Long get() = daily.sumOf { it.views }
    val periodLikes: Long get() = daily.sumOf { it.likes }
    val periodComments: Long get() = daily.sumOf { it.comments }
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
