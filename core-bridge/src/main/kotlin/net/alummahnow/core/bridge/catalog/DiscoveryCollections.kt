package net.alummahnow.core.bridge.catalog

import kotlinx.serialization.Serializable
import net.alummahnow.core.bridge.model.VideoSummary

data class PublicPlaylist(val playlist: DiscoveryEntity, val videos: List<VideoSummary>)

data class PublicChannel(
    val channel: DiscoveryEntity,
    val tabs: List<PublicChannelTab>,
    val defaultTab: String,
    val sections: List<PublicChannelSection>
)

@Serializable
data class PublicChannelTab(
    val id: String,
    val name: String,
    val nameLocalized: Map<String, String> = emptyMap(),
    val visible: Boolean = true,
    val position: Int = 0
)

@Serializable
data class PublicChannelSection(
    val id: String,
    val type: String,
    val title: String? = null,
    val sort: String? = null,
    val liveFilter: String? = null,
    val populatedContent: PublicChannelSectionContent? = null
)

@Serializable
data class PublicChannelSectionContent(
    val videos: List<DiscoveryEntity> = emptyList(),
    val playlist: DiscoveryEntity? = null,
    val playlists: List<DiscoveryEntity> = emptyList(),
    val channels: List<DiscoveryEntity> = emptyList(),
    val streams: List<DiscoveryEntity> = emptyList(),
    val posts: List<DiscoveryEntity> = emptyList(),
    val spotlight: PublicChannelSpotlight? = null
)

@Serializable
data class PublicChannelSpotlight(val trailer: DiscoveryEntity? = null, val returning: DiscoveryEntity? = null)

data class PublicChannelPage(val items: List<DiscoveryEntity>, val cursor: String? = null)

@Serializable
internal data class ChannelTabEnvelope(
    val tabs: List<PublicChannelTab> = emptyList(),
    val counts: Map<String, Int> = emptyMap(),
    val defaultTab: String = "home"
)

@Serializable
internal data class ChannelSectionEnvelope(val result: ChannelSectionResult)

@Serializable
internal data class ChannelSectionResult(val sections: List<PublicChannelSection>)

@Serializable
internal data class ChannelContentEnvelope(val data: List<DiscoveryEntity> = emptyList(), val cursor: String? = null)

@Serializable
internal data class PlaylistDetails(
    val id: String,
    val title: String? = null,
    val name: String? = null,
    val description: String? = null,
    val titleLocalized: Map<String, String> = emptyMap(),
    val descriptionLocalized: Map<String, String> = emptyMap(),
    val videoItems: List<net.alummahnow.core.bridge.internal.VideoDto> = emptyList()
)

@Serializable
internal data class ShortsEnvelope(val items: List<ShortsItem>, val next: String? = null)

@Serializable
internal data class ShortsItem(
    val id: String,
    val title: String,
    val channelId: String? = null,
    val channelName: String? = null,
    val channelNameLocalized: Map<String, String> = emptyMap(),
    val durationSeconds: Double? = null,
    val poster: String? = null
)
