package net.alummahnow.core.bridge.catalog

import kotlinx.serialization.Serializable

@Serializable
data class DiscoveryExplore(
    val categories: List<DiscoveryCategory> = emptyList(),
    val newChannels: List<DiscoveryEntity> = emptyList(),
    val seasonal: List<DiscoverySeasonalRail> = emptyList()
)

@Serializable
data class DiscoverySeasonalRail(
    val id: String,
    val title: Map<String, String>,
    val subtitle: Map<String, String> = emptyMap(),
    val endsAt: String,
    val videos: List<DiscoveryEntity>
)

data class ExploreTrending(val videos: List<DiscoveryEntity>, val label: String?)

@Serializable
internal data class ExploreTrendingEnvelope(
    val data: List<DiscoveryEntity> = emptyList(),
    val rail: ExploreTrendingMetadata? = null
)

@Serializable
internal data class ExploreTrendingMetadata(val label: String? = null)
