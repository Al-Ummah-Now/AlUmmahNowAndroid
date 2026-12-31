package net.alummahnow.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.design.components.VideoRail
import net.alummahnow.design.format.currentLocale
import net.alummahnow.feature.home.HomeUiState
import net.alummahnow.feature.home.HomeViewModel
import net.alummahnow.feature.home.R as HomeR
import net.alummahnow.feature.home.displayTitle
import net.alummahnow.feature.home.rememberVideoFeed
import net.alummahnow.feature.home.toCard
import net.alummahnow.feature.home.videoFeed

@Composable
internal fun TvHomeFeed(catalog: CatalogRepository, modifier: Modifier = Modifier, onVideo: (String) -> Unit) {
    val locale = currentLocale()
    val vm: HomeViewModel = viewModel(factory = HomeViewModel.Factory(catalog, locale.language))
    val state by vm.state.collectAsStateWithLifecycle()
    val timeline = rememberVideoFeed(catalog, load = catalog::newestVideos)
    LazyColumn(modifier.background(MaterialTheme.colorScheme.background)) {
        items((state as? HomeUiState.Content)?.rails.orEmpty(), key = { it.key }) { rail ->
            VideoRail(
                rail.displayTitle(locale),
                rail.videos.map { it.toCard(locale) },
                onItemClick = { onVideo(it.id) },
                cardWidth = 260.dp
            )
        }
        videoFeed(timeline, timeline.videos, HomeR.string.feed_latest, onVideo, columns = 3)
    }
}
