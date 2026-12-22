package net.alummahnow.viewer

import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.DiscoveryExplore
import net.alummahnow.core.bridge.catalog.DiscoveryHit
import net.alummahnow.core.bridge.catalog.DiscoveryPage
import net.alummahnow.core.bridge.catalog.DiscoveryQuery
import net.alummahnow.core.bridge.catalog.DiscoverySuggestion
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository

/** A search that finds nothing unless [found] says so, and Explore's lists (or its failure) behind it. */
internal class EmptySearchFixture(
    private val found: (DiscoveryQuery) -> Boolean = { false },
    private val explore: () -> DiscoveryExplore = { DiscoveryExplore(DiscoveryFixture.categories, DiscoveryFixture.channels) }
) : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
    val searches = mutableListOf<DiscoveryQuery>()
    var exploreLoads = 0
        private set
    var searchFails = false

    override suspend fun discoverySuggestions(query: String) = emptyList<DiscoverySuggestion>()

    override suspend fun discoverySearch(query: DiscoveryQuery, cursor: String?): DiscoveryPage {
        searches += query
        if (searchFails) throw CoreError.NotFound("search")
        val video = DiscoveryFixture.videos.first()
        return DiscoveryPage(if (found(query)) listOf(DiscoveryHit("video", video.id, video = video)) else emptyList())
    }

    override suspend fun discoveryExplore(language: String?): DiscoveryExplore {
        exploreLoads++
        return explore()
    }
}
