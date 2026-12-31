package net.alummahnow.core.bridge.catalog

import kotlinx.serialization.Serializable
import net.alummahnow.core.bridge.internal.ServerRowsSerializer
import net.alummahnow.core.bridge.internal.toSummary
import net.alummahnow.core.bridge.live.LiveStream
import net.alummahnow.core.bridge.model.VideoCollaborator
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
    /** The words the server gives a type that older apps have none for. */
    val titleLocalized: Map<String, String> = emptyMap(),
    val sort: String? = null,
    val liveFilter: String? = null,
    val populatedContent: PublicChannelSectionContent? = null
)

@Serializable
data class PublicChannelSectionContent(
    @Serializable(ServerRowsSerializer::class) val videos: List<DiscoveryEntity> = emptyList(),
    val playlist: DiscoveryEntity? = null,
    @Serializable(ServerRowsSerializer::class) val playlists: List<DiscoveryEntity> = emptyList(),
    @Serializable(ServerRowsSerializer::class) val channels: List<DiscoveryEntity> = emptyList(),
    @Serializable(ServerRowsSerializer::class) val streams: List<LiveStream> = emptyList(),
    @Serializable(ServerRowsSerializer::class) val posts: List<DiscoveryEntity> = emptyList(),
    val spotlight: PublicChannelSpotlight? = null
)

@Serializable
data class PublicChannelSpotlight(val trailer: DiscoveryEntity? = null, val returning: DiscoveryEntity? = null)

data class PublicChannelPage(val items: List<DiscoveryEntity>, val cursor: String? = null)

@Serializable
internal data class ChannelTabEnvelope(
    @Serializable(ServerRowsSerializer::class) val tabs: List<PublicChannelTab> = emptyList(),
    val counts: Map<String, Int> = emptyMap(),
    /** Which tabs also hold videos of other channels that credit this one: such a tab shows although its count is 0. */
    val hasCollaborations: Map<String, Boolean> = emptyMap(),
    val defaultTab: String = "home"
) {
    fun holds(tab: String): Boolean = (counts[tab] ?: 0) > 0 || hasCollaborations[tab] == true
}

@Serializable
internal data class ChannelSectionEnvelope(val result: ChannelSectionResult)

@Serializable
internal data class ChannelSectionResult(@Serializable(ServerRowsSerializer::class) val sections: List<PublicChannelSection>)

@Serializable
internal data class ChannelContentEnvelope(
    @Serializable(ServerRowsSerializer::class) val data: List<DiscoveryEntity> = emptyList(),
    val cursor: String? = null
)

@Serializable
internal data class PlaylistDetails(
    val id: String,
    val title: String? = null,
    val name: String? = null,
    val description: String? = null,
    val titleLocalized: Map<String, String> = emptyMap(),
    val descriptionLocalized: Map<String, String> = emptyMap(),
    val channelId: String? = null,
    val channelName: String? = null,
    val channelNameLocalized: Map<String, String> = emptyMap(),
    @Serializable(ServerRowsSerializer::class) val videoItems: List<net.alummahnow.core.bridge.internal.VideoDto> = emptyList()
) {
    /** The server names the channel once, on the playlist: its videos carry a blank `channelName`. */
    fun videos(): List<VideoSummary> = videoItems.map { video ->
        when {
            !video.channelName.isNullOrBlank() -> video
            channelId != null && video.channelId == channelId ->
                video.copy(channelName = channelName?.takeIf { it.isNotBlank() }, channelNameLocalized = channelNameLocalized)
            else -> video.copy(channelName = null)
        }.toSummary()
    }
}

@Serializable
internal data class ShortsEnvelope(@Serializable(ServerRowsSerializer::class) val items: List<ShortsItem>, val next: String? = null)

@Serializable
internal data class ShortsItem(
    val id: String,
    val title: String,
    // These two are new (AlUmmahNow #3053): a server without them still answers
    val titleLocalized: Map<String, String> = emptyMap(),
    val views: Long = 0,
    val channelId: String? = null,
    val channelName: String? = null,
    val channelNameLocalized: Map<String, String> = emptyMap(),
    val durationSeconds: Double? = null,
    val poster: String? = null,
    val channelAvatarUrl: String? = null,
    @Serializable(ServerRowsSerializer::class) val collaborators: List<VideoCollaborator> = emptyList(),
    val madeForKids: Boolean? = null,
    /** When the signed addresses in this answer stop working. */
    val expiresAt: String? = null
)
