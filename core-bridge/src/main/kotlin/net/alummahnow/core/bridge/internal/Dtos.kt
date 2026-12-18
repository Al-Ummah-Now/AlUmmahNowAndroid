package net.alummahnow.core.bridge.internal

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
internal data class ListEnvelope(val data: List<VideoDto> = emptyList(), val cursor: String? = null)

@Serializable
internal data class VideoDto(
    val id: String,
    val title: String = "",
    val titleLocalized: Map<String, String> = emptyMap(),
    val description: String = "",
    val descriptionLocalized: Map<String, String> = emptyMap(),
    val thumbnailUrl: String? = null,
    val playUrl: String? = null,
    val duration: Double? = null,
    val views: Long = 0,
    val channelId: String? = null,
    val channelName: String? = null,
    val channelNameLocalized: Map<String, String> = emptyMap(),
    val channelAvatarUrl: String? = null,
    val channelIsVerified: Boolean? = null,
    val userId: String? = null,
    val dateCreated: String? = null,
    val publishedAt: String? = null,
    val category: String? = null,
    val availableResolutions: List<String> = emptyList(),
    val chapters: ChaptersDto? = null,
    val subtitles: List<SubtitleDto> = emptyList(),
    val likesCount: Long = 0,
    val commentsCount: Long = 0,
    val sharesCount: Long? = null,
    val tags: List<String> = emptyList(),
    val isLive: Boolean = false,
    val isPublic: Boolean? = null,
    val isUnlisted: Boolean? = null,
    val isShort: Boolean? = null,
    val uploadStatus: String? = null
)

@Serializable
internal data class ChaptersDto(val chapters: List<ChapterDto> = emptyList())

@Serializable
internal data class ChapterDto(
    val id: String,
    val startTime: Double,
    val endTime: Double? = null,
    val title: String = "",
    val titleLocalized: Map<String, String> = emptyMap()
)

@Serializable
internal data class SubtitleDto(
    val language: String,
    val label: String = "",
    val url: String,
    val status: String? = null,
    val isDefault: Boolean = false,
    val kind: String? = null,
    val extra: JsonElement? = null
)

@Serializable
internal data class HomeDiscoveryEnvelope(val data: HomeDiscoveryData)

@Serializable
internal data class HomeDiscoveryData(val rails: List<HomeRailDto>)

@Serializable
internal data class HomeRailDto(
    val key: String,
    val rail: String,
    val category: String? = null,
    val categoryLabel: Map<String, String> = emptyMap(),
    val info: HomeRailInfo,
    val data: List<VideoDto>
)

@Serializable
internal data class HomeRailInfo(val label: String)
