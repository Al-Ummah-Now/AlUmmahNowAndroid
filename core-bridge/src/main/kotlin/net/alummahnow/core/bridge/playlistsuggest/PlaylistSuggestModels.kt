package net.alummahnow.core.bridge.playlistsuggest

/**
 * Suggested playlists and suggested videos in Studio (wiki AUN-PLAYLIST-SUGGEST, `/api/playlist-suggestions`).
 * App-side models, so features never touch aun-core types.
 */
enum class SuggestionKind { SERIES, TOPIC, UNKNOWN }

/** A member's own visibility (its badge), and the visibility chosen for a new playlist. */
enum class SuggestVisibility { PUBLIC, UNLISTED, PRIVATE, UNKNOWN }

enum class SuggestJobStatus {
    QUEUED,
    RUNNING,
    RETRYING,
    SUCCEEDED,
    FAILED,
    CANCELLED,
    UNKNOWN;

    val isActive: Boolean get() = this == QUEUED || this == RUNNING || this == RETRYING
}

enum class SuggestedVideoReason { NEXT_IN_SERIES, MISSING_IN_SERIES, RELATED, UNKNOWN }

/** Which list the Suggested playlists page shows: open suggestions, or those set aside with "Not now". */
enum class SuggestionStatus { OPEN, DISMISSED }

data class SuggestPlaylistRef(val id: String, val title: String)

data class SuggestVideoPreview(
    val id: String,
    val title: String,
    val titleEn: String? = null,
    val titleAr: String? = null,
    val thumbnailUrl: String? = null,
    val durationSeconds: Double? = null
) {
    /** The title in the UI [language] when the video has one, else its default title. */
    fun titleIn(language: String): String = localizedTitle(title, titleEn, titleAr, language)
}

data class SuggestionMember(
    val preview: SuggestVideoPreview,
    val number: Long? = null,
    val isShort: Boolean = false,
    val visibility: SuggestVisibility = SuggestVisibility.PUBLIC,
    val isDraft: Boolean = false,
    val scheduledPublishAt: String? = null,
    val playlists: List<SuggestPlaylistRef> = emptyList()
) {
    val id: String get() = preview.id
}

data class SuggestionNumbers(val first: Long, val last: Long)

data class SuggestionSummary(
    val id: String,
    val revision: String,
    val kind: SuggestionKind,
    val title: String,
    val titleEn: String? = null,
    val titleAr: String? = null,
    val memberCount: Long,
    val numbers: SuggestionNumbers? = null,
    val previews: List<SuggestVideoPreview> = emptyList(),
    val dismissed: Boolean = false
) {
    fun titleIn(language: String): String = localizedTitle(title, titleEn, titleAr, language)

    /** The title in the other language, shown on its own line; null when it is missing or the same. */
    fun otherTitle(language: String): String? {
        val other = if (language == "ar") titleEn else titleAr
        return other?.trim()?.takeIf { it.isNotEmpty() && it != titleIn(language) }
    }
}

data class Suggestion(
    val summary: SuggestionSummary,
    val members: List<SuggestionMember>,
    /** Members past the first 1,000 ("and N more"); they can be added from the picker. */
    val moreCount: Long = 0
)

data class SuggestionsPage(
    val items: List<SuggestionSummary>,
    val nextCursor: String? = null,
    val lastScannedAt: String? = null,
    val activeJob: SuggestJob? = null
)

data class SuggestJob(
    val id: String,
    val status: SuggestJobStatus,
    val createdAt: String = "",
    val finishedAt: String? = null,
    val processed: Long = 0,
    val errorCode: String? = null
)

data class SuggestedVideo(
    val member: SuggestionMember,
    val reason: SuggestedVideoReason,
    val number: Long? = null
)

/** A playlist made from a suggestion: its id and the name it was created with. */
data class CreatedPlaylist(val id: String, val title: String)

/** The `ApiErrorBody` codes these routes answer with (spec § API contract). */
enum class PlaylistSuggestErrorCode(val apiValue: String) {
    INVALID_REQUEST("invalid_request"),
    INVALID_CURSOR("invalid_cursor"),
    UNAUTHORIZED("unauthorized"),
    FORBIDDEN("forbidden"),
    NOT_FOUND("not_found"),
    FEATURE_OFF("feature_off"),
    STALE_REVISION("stale_revision"),
    RATE_LIMITED("rate_limited"),
    SERVICE_UNAVAILABLE("service_unavailable"),
    UNKNOWN("unknown");

    companion object {
        fun from(value: String?): PlaylistSuggestErrorCode =
            entries.firstOrNull { it != UNKNOWN && it.apiValue == value } ?: UNKNOWN
    }
}

class PlaylistSuggestException(val code: PlaylistSuggestErrorCode, val httpStatus: Int? = null) : Exception(code.apiValue)

private fun localizedTitle(title: String, titleEn: String?, titleAr: String?, language: String): String {
    val key = language.substringBefore('-').substringBefore('_').lowercase()
    val pick = when (key) {
        "ar" -> titleAr
        "en" -> titleEn
        else -> null
    }
    return pick?.trim()?.takeIf { it.isNotEmpty() } ?: title
}
