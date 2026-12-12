package net.alummahnow.core.bridge.duplicates

/** Match confidence level (`exact | likely | possible`). */
enum class DuplicateConfidence(val apiValue: String) {
    EXACT("exact"),
    LIKELY("likely"),
    POSSIBLE("possible");

    companion object {
        fun from(value: String?): DuplicateConfidence? = entries.firstOrNull { it.apiValue == value }
    }
}

/** Evidence signal explaining why videos were grouped. */
enum class DuplicateSignal(val apiValue: String) {
    CONTENT_HASH("content_hash"),
    IMPORT_SOURCE("import_source"),
    UPLOAD_FINGERPRINT("upload_fingerprint"),
    TITLE_DURATION("title_duration"),
    THUMBNAIL_DURATION("thumbnail_duration"),
    KEYFRAME_DURATION("keyframe_duration"),
    RENDITION_DURATION("rendition_duration");

    companion object {
        fun from(value: String?): DuplicateSignal? = entries.firstOrNull { it.apiValue == value }
    }
}

enum class DuplicateFormat(val apiValue: String) {
    VIDEO("video"),
    SHORT("short");

    companion object {
        fun from(value: String?): DuplicateFormat = entries.firstOrNull { it.apiValue == value } ?: VIDEO
    }
}

enum class DuplicateVisibility(val apiValue: String) {
    PUBLIC("public"),
    UNLISTED("unlisted"),
    PRIVATE("private");

    companion object {
        fun from(value: String?): DuplicateVisibility = entries.firstOrNull { it.apiValue == value } ?: PRIVATE
    }
}

enum class DuplicatePlaylistCollectionType(val apiValue: String) {
    CHANNEL("channel"),
    PERSONAL("personal"),
    WATCH_LATER("watch_later");

    companion object {
        fun from(value: String?): DuplicatePlaylistCollectionType? = entries.firstOrNull { it.apiValue == value }
    }
}

data class DuplicateVideoPreview(
    val id: String,
    val title: String,
    val titleEn: String? = null,
    val titleAr: String? = null,
    val thumbnailUrl: String? = null,
    val durationSeconds: Long? = null
) {
    fun primaryTitle(language: String): String =
        when (language) {
            "ar" -> titleAr?.takeIf { it.isNotBlank() } ?: titleEn?.takeIf { it.isNotBlank() } ?: title
            else -> titleEn?.takeIf { it.isNotBlank() } ?: titleAr?.takeIf { it.isNotBlank() } ?: title
        }

    fun secondaryTitle(language: String): String? {
        val primary = primaryTitle(language)
        val other = if (language == "ar") titleEn?.takeIf { it.isNotBlank() } else titleAr?.takeIf { it.isNotBlank() }
        return other?.takeIf { it != primary }
    }

    /** True when the primary title being shown is in another language (e.g. English title in Arabic UI). */
    fun primaryTitleLanguage(language: String): String =
        when {
            language == "ar" && !titleAr.isNullOrBlank() -> "ar"
            language != "ar" && !titleEn.isNullOrBlank() -> "en"
            !titleAr.isNullOrBlank() && titleEn.isNullOrBlank() -> "ar"
            !titleEn.isNullOrBlank() && titleAr.isNullOrBlank() -> "en"
            else -> if (title.any { it in '\u0600'..'\u06FF' }) "ar" else "en"
        }
}

data class DuplicateChannelRef(
    val id: String,
    val name: String,
    val nameEn: String? = null,
    val nameAr: String? = null
) {
    fun displayName(language: String): String =
        when (language) {
            "ar" -> nameAr?.takeIf { it.isNotBlank() } ?: name
            else -> nameEn?.takeIf { it.isNotBlank() } ?: name
        }
}

data class DuplicatePlaylistRef(
    val id: String,
    val title: String,
    val titleEn: String? = null,
    val titleAr: String? = null
) {
    fun displayTitle(language: String): String =
        when (language) {
            "ar" -> titleAr?.takeIf { it.isNotBlank() } ?: title
            else -> titleEn?.takeIf { it.isNotBlank() } ?: title
        }
}

data class DuplicateVideoSummary(
    val id: String,
    val title: String,
    val titleEn: String? = null,
    val titleAr: String? = null,
    val thumbnailUrl: String? = null,
    val durationSeconds: Long? = null,
    val channelId: String,
    val channelName: String,
    val channelNameEn: String? = null,
    val channelNameAr: String? = null,
    val format: DuplicateFormat = DuplicateFormat.VIDEO,
    val sizeBytes: Long? = null,
    val views: Long = 0,
    val uploadedAt: String,
    val publishedAt: String? = null,
    val visibility: DuplicateVisibility = DuplicateVisibility.PUBLIC,
    val isDraft: Boolean = false,
    val scheduledPublishAt: String? = null,
    val hasChapters: Boolean = false,
    val canRemove: Boolean = true,
    val captionLanguages: List<String> = emptyList(),
    val playlists: List<DuplicatePlaylistRef> = emptyList()
) {
    val preview: DuplicateVideoPreview
        get() = DuplicateVideoPreview(id, title, titleEn, titleAr, thumbnailUrl, durationSeconds)

    fun displayChannelName(language: String): String =
        when (language) {
            "ar" -> channelNameAr?.takeIf { it.isNotBlank() } ?: channelName
            else -> channelNameEn?.takeIf { it.isNotBlank() } ?: channelName
        }
}

data class DuplicateMatch(
    val leftId: String,
    val rightId: String,
    val confidence: DuplicateConfidence,
    val signals: List<DuplicateSignal>
)

data class DuplicateGroupSummary(
    val id: String,
    val revision: String,
    val confidence: DuplicateConfidence,
    val signals: List<DuplicateSignal>,
    val suggestedKeeperId: String,
    val pinnedKeeperId: String? = null,
    val keeper: DuplicateVideoPreview,
    val channels: List<DuplicateChannelRef>,
    val memberCount: Int,
    val crossChannel: Boolean = false,
    val canRemove: Boolean = true
) {
    val effectiveKeeperId: String get() = pinnedKeeperId ?: suggestedKeeperId
}

data class DuplicateGroup(
    val id: String,
    val revision: String,
    val confidence: DuplicateConfidence,
    val signals: List<DuplicateSignal>,
    val suggestedKeeperId: String,
    val pinnedKeeperId: String? = null,
    val keeper: DuplicateVideoPreview,
    val channels: List<DuplicateChannelRef>,
    val memberCount: Int,
    val crossChannel: Boolean = false,
    val canRemove: Boolean = true,
    val members: List<DuplicateVideoSummary>,
    val matches: List<DuplicateMatch>
) {
    val effectiveKeeperId: String get() = pinnedKeeperId ?: suggestedKeeperId

    /** Member IDs that have direct pairwise evidence linking them to [keeperId]. */
    fun directlyMatchedTo(keeperId: String): Set<String> = buildSet {
        matches.forEach { m ->
            if (m.leftId == keeperId && m.rightId != keeperId) add(m.rightId)
            if (m.rightId == keeperId && m.leftId != keeperId) add(m.leftId)
        }
    }
}

enum class DuplicateJobKind(val apiValue: String) {
    SCAN("scan"),
    REMOVE("remove"),
    BULK_REMOVE("bulk_remove"),
    PLAYLIST_REMOVE("playlist_remove"),
    RESTORE("restore");

    companion object {
        fun from(value: String?): DuplicateJobKind? = entries.firstOrNull { it.apiValue == value }
    }
}

enum class DuplicateJobStatus(val apiValue: String) {
    QUEUED("queued"),
    RUNNING("running"),
    RETRYING("retrying"),
    SUCCEEDED("succeeded"),
    FAILED("failed"),
    CANCELLED("cancelled");

    val isActive: Boolean get() = this == QUEUED || this == RUNNING || this == RETRYING
    val isTerminal: Boolean get() = !isActive

    companion object {
        fun from(value: String?): DuplicateJobStatus? = entries.firstOrNull { it.apiValue == value }
    }
}

data class DuplicateJobError(
    val code: DuplicateErrorCode,
    val rawCode: String
)

data class DuplicateJob(
    val id: String,
    val kind: DuplicateJobKind,
    val status: DuplicateJobStatus,
    val channelId: String? = null,
    val targetId: String? = null,
    val createdAt: String,
    val startedAt: String? = null,
    val finishedAt: String? = null,
    val processed: Int = 0,
    val total: Int? = null,
    val attempt: Int = 1,
    val error: DuplicateJobError? = null
)

data class DuplicateGroupsPage(
    val items: List<DuplicateGroupSummary>,
    val nextCursor: String? = null,
    val lastScannedAt: String? = null,
    val activeJobs: List<DuplicateJob> = emptyList(),
    val canBulkRemove: Boolean = false
)

data class DuplicateBulkPreview(
    val previewId: String?,
    val groupCount: Int,
    val videoCount: Int,
    val expiresAt: String?
) {
    val hasMatches: Boolean get() = previewId != null && groupCount > 0 && videoCount > 0
}

data class DuplicateTrashItem(
    val video: DuplicateVideoSummary,
    val keeperId: String,
    val keeperTitle: String? = null,
    val keeperTitleEn: String? = null,
    val keeperTitleAr: String? = null,
    val keeperDeleted: Boolean = false,
    val removedAt: String,
    val restorableUntil: String,
    val canRestore: Boolean = true
) {
    fun displayKeeperTitle(language: String): String? =
        when (language) {
            "ar" -> keeperTitleAr?.takeIf { it.isNotBlank() } ?: keeperTitleEn?.takeIf { it.isNotBlank() } ?: keeperTitle
            else -> keeperTitleEn?.takeIf { it.isNotBlank() } ?: keeperTitleAr?.takeIf { it.isNotBlank() } ?: keeperTitle
        }?.takeIf { it.isNotBlank() }
}

data class DuplicateTrashPage(
    val items: List<DuplicateTrashItem>,
    val nextCursor: String? = null,
    val activeJobs: List<DuplicateJob> = emptyList()
)

data class PlaylistDuplicateEntry(
    val id: String,
    val position: Int,
    val addedAt: String? = null
)

data class PlaylistDuplicateGroup(
    val videoId: String,
    val available: Boolean,
    val video: DuplicateVideoPreview? = null,
    val suggestedKeeperEntryId: String,
    val entries: List<PlaylistDuplicateEntry>
)

data class PlaylistDuplicatesPage(
    val items: List<PlaylistDuplicateGroup>,
    val revision: String,
    val nextCursor: String? = null,
    val activeJobs: List<DuplicateJob> = emptyList()
)

data class PlaylistRemoveGroupSelection(
    val videoId: String,
    val keeperEntryId: String,
    val removeEntryIds: List<String>
)

/** Signed-in viewer library collection eligible for duplicate cleanup (personal playlists and Watch later only). */
data class ViewerLibraryCollection(
    val id: String,
    val type: DuplicatePlaylistCollectionType,
    val title: String,
    val titleEn: String? = null,
    val titleAr: String? = null,
    val itemCount: Int? = null
) {
    fun displayTitle(language: String): String =
        when (language) {
            "ar" -> titleAr?.takeIf { it.isNotBlank() } ?: title
            else -> titleEn?.takeIf { it.isNotBlank() } ?: title
        }
}
