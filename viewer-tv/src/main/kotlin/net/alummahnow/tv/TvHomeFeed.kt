package net.alummahnow.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.safety.ViewerBlockStore
import net.alummahnow.design.components.VideoRail
import net.alummahnow.design.format.currentLocale
import net.alummahnow.feature.home.HomeUiState
import net.alummahnow.feature.home.HomeViewModel
import net.alummahnow.feature.home.KeepShortsFresh
import net.alummahnow.feature.home.R as HomeR
import net.alummahnow.feature.home.ShortsRowSize
import net.alummahnow.feature.home.displayTitle
import net.alummahnow.feature.home.firstRowOfVideos
import net.alummahnow.feature.home.homeShorts
import net.alummahnow.feature.home.rememberVideoFeed
import net.alummahnow.feature.home.toCard
import net.alummahnow.feature.home.videoFeed

@Composable
internal fun TvHomeFeed(
    catalog: CatalogRepository,
    modifier: Modifier = Modifier,
    blocks: ViewerBlockStore = remember { ViewerBlockStore() },
    onAllShorts: () -> Unit = {},
    onShort: (String) -> Unit = {},
    onVideo: (String) -> Unit
) {
    val locale = currentLocale()
    val vm: HomeViewModel = viewModel(factory = HomeViewModel.Factory(catalog, locale.language))
    val state by vm.state.collectAsStateWithLifecycle()
    val allShorts by vm.shorts.collectAsStateWithLifecycle()
    KeepShortsFresh(allShorts, vm::loadShorts)
    val blocked by blocks.entries.collectAsStateWithLifecycle()
    val shorts = remember(allShorts, blocked) { allShorts.copy(videos = blocks.filterVideos(allShorts.videos)) }
    val timeline = rememberVideoFeed(catalog, load = catalog::newestVideos)
    val latest = remember(timeline.videos, blocked) { blocks.filterVideos(timeline.videos) }
    val rails = remember(state, blocked) { blocks.filterRails((state as? HomeUiState.Content)?.rails.orEmpty()) }
    val firstRow = rails.firstRowOfVideos()
    val shortsRow: LazyListScope.() -> Unit = { homeShorts(shorts, ShortsRowSize.TV, onShort, onAllShorts) }
    LazyColumn(modifier.background(MaterialTheme.colorScheme.background)) {
        rails.forEach { rail ->
            item(key = rail.key) {
                VideoRail(
                    rail.displayTitle(locale),
                    rail.videos.map { it.toCard(locale) },
                    onItemClick = { onVideo(it.id) },
                    cardWidth = 260.dp
                )
            }
            if (rail === firstRow) shortsRow()
        }
        if (firstRow == null && latest.isNotEmpty()) shortsRow()
        videoFeed(timeline, latest, HomeR.string.feed_latest, onVideo, columns = 3)
    }
}
