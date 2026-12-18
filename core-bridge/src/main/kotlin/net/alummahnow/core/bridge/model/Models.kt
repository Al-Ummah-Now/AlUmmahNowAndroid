package net.alummahnow.core.bridge.model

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
    val channelVerified: Boolean = false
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

data class SubtitleTrack(val language: String, val label: String, val url: String, val isDefault: Boolean)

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
    val commentsCount: Long = 0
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

data class VideoFeedPage(val videos: List<VideoSummary>, val cursor: String? = null)

enum class RailKind { CONTINUE_WATCHING, TRENDING, RECOMMENDED, POPULAR, RECENT, CATEGORY }
