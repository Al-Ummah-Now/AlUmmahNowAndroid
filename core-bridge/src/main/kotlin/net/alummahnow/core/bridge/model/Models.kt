package net.alummahnow.core.bridge.model

import java.time.Instant
import java.util.Locale

/**
 * Text that the API provides per language (e.g. `titleLocalized: {en, ar}`), with a fallback when a
 * translation is missing. Mirrors how the web app picks localised fields.
 */
data class LocalizedText(val fallback: String, val translations: Map<String, String> = emptyMap()) {
    fun resolve(locale: Locale = Locale.getDefault()): String =
        translations[locale.language]?.takeIf { it.isNotBlank() } ?: fallback

    companion object {
        fun of(text: String) = LocalizedText(text)
    }
}

data class VideoSummary(
    val id: String,
    val title: LocalizedText,
    val thumbnailUrl: String?,
    val durationSeconds: Long?,
    val views: Long,
    val channelId: String?,
    val channelName: String?,
    val publishedAt: String?,
    val category: String?,
    val localizedChannelName: LocalizedText? = null,
    /** The channel's logo; null when it has none (the UI then shows the name's first letter). */
    val channelAvatarUrl: String? = null,
    /** The channel carries the scholar / institution badge (API `channelIsVerified`). */
    val channelVerified: Boolean = false,
    /** A Short (the shared `isShortOrFlag` rule): Up next keeps a long video with long videos and a Short with Shorts. */
    val isShortFormat: Boolean = false,
    /** Recommendations only: the next video of the seed's numbered series, which plays next (API `seriesNext`). */
    val seriesNext: Boolean = false,
    /** The other channels credited on the video, in the owner's order; empty for a video of one channel. */
    val collaborators: List<VideoCollaborator> = emptyList(),
    /** Made for kids: its channels are named without links or Subscribe. */
    val madeForKids: Boolean = false
) {
    /**
     * The channel name to show in [language], as the website's `channelLabel` picks it: the name in that language,
     * else the default name, else any other language's name; null when the video names no channel.
     */
    fun channelLabel(language: String): String? {
        val names = localizedChannelName?.translations.orEmpty()
        names[language]?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        channelName?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        localizedChannelName?.fallback?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        return names.values.firstNotNullOfOrNull { it.trim().takeIf { name -> name.isNotEmpty() } }
    }
}

data class Chapter(val id: String, val startSeconds: Double, val endSeconds: Double?, val title: LocalizedText)

/**
 * A served caption track. [note] marks a machine track (shared-types `subtitleTrackNote`); [labelLocalized] is the
 * server's en/ar name for a language the apps don't know; [hasQuranText] carries Quran text credited to its source.
 */
data class SubtitleTrack(
    val language: String,
    val label: String,
    val url: String,
    val isDefault: Boolean,
    val note: CaptionNote? = null,
    val labelLocalized: Map<String, String> = emptyMap(),
    val hasQuranText: Boolean = false
)

/** What a viewer reads after a machine track's language: "(auto-translated)" or "(auto-generated)". */
enum class CaptionNote { AUTO_TRANSLATED, AUTO_GENERATED }

/** One of a video's audio tracks (API `audioTracks`, wiki AUN-MULTI-AUDIO), in the creator's order. */
data class AudioTrackInfo(val id: String, val language: String, val label: String, val kind: AudioTrackKind, val isDefault: Boolean)

enum class AudioTrackKind(val wire: String) {
    ORIGINAL("original"),
    DUB("dub"),
    COMMENTARY("commentary"),
    DESCRIPTION("description");

    companion object {
        fun fromWire(value: String?): AudioTrackKind? = entries.firstOrNull { it.wire == value }
    }
}

data class VideoDetail(
    val summary: VideoSummary,
    val description: LocalizedText,
    val playUrl: String?,
    val availableResolutions: List<String>,
    val chapters: List<Chapter>,
    val subtitles: List<SubtitleTrack>,
    val likes: Long,
    val tags: List<String>,
    val isLive: Boolean,
    val isReady: Boolean,
    val isPrivate: Boolean = false,
    val isShort: Boolean = false,
    val sharesCount: Long? = null,
    /** The account that owns the video's channel: the owner sees no Subscribe on their own videos. */
    val ownerUserId: String? = null,
    val commentsCount: Long = 0,
    /** Two or more audio tracks (one language each), else empty: the player then offers no picker. */
    val audioTracks: List<AudioTrackInfo> = emptyList(),
    /**
     * The website's `isWatchDownloadAvailable`: the creator allows downloads, the video is public (not unlisted, not
     * live) and its plain MP4 is ready. The `offlineDownloads` switch and sign-in are checked by the app.
     */
    val downloadable: Boolean = false,
    /** Uploaded, and not ready to play yet. */
    val isProcessing: Boolean = false,
    /** The server lets an ad stand beside this video. Only its own page asks; missing means no. */
    val adsAllowed: Boolean = false
) {
    val id: String get() = summary.id
}

/** A home rail. [kind] drives the localised heading in the UI; the core never returns display strings. */
data class Rail(
    val kind: RailKind,
    val videos: List<VideoSummary>,
    val key: String = kind.name,
    val rankingLabel: String? = null,
    val categoryLabel: LocalizedText? = null
)

/** One page of videos. After [goodUntil], when there is one, the addresses of its pictures stop working: read it again. */
data class VideoFeedPage(val videos: List<VideoSummary>, val cursor: String? = null, val goodUntil: Instant? = null)

enum class RailKind { CONTINUE_WATCHING, TRENDING, RECOMMENDED, POPULAR, RECENT, CATEGORY }
