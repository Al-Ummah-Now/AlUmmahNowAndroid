package net.alummahnow.core.bridge.catalog

import kotlinx.serialization.Serializable
import net.alummahnow.core.bridge.internal.ServerRowsSerializer

@Serializable
data class DiscoveryExplore(
    @Serializable(ServerRowsSerializer::class) val categories: List<DiscoveryCategory> = emptyList(),
    @Serializable(ServerRowsSerializer::class) val newChannels: List<DiscoveryEntity> = emptyList(),
    @Serializable(ServerRowsSerializer::class) val seasonal: List<DiscoverySeasonalRail> = emptyList()
)

@Serializable
data class DiscoverySeasonalRail(
    val id: String,
    val title: Map<String, String>,
    val subtitle: Map<String, String> = emptyMap(),
    val endsAt: String,
    @Serializable(ServerRowsSerializer::class) val videos: List<DiscoveryEntity>
)

data class ExploreTrending(val videos: List<DiscoveryEntity>, val label: String?)

@Serializable
internal data class ExploreTrendingEnvelope(
    @Serializable(ServerRowsSerializer::class) val data: List<DiscoveryEntity> = emptyList(),
    val rail: ExploreTrendingMetadata? = null
)

@Serializable
internal data class ExploreTrendingMetadata(val label: String? = null)
