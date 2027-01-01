package net.alummahnow.feature.viewer.discovery

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.model.isBlockedBy
import net.alummahnow.design.components.ShortCard
import net.alummahnow.design.components.ShortsColumns
import net.alummahnow.design.components.VideoCardData
import net.alummahnow.feature.viewer.R

/** Cards left below the screen when more are asked for: about two rows of a phone. */
private const val NEAR_THE_END = 5

/** Every Short, newest first: "See all" of Home's row. More are read as the end comes near. */
@Composable
fun AllShortsScreen(
    catalog: CatalogRepository,
    card: (VideoSummary) -> VideoCardData,
    onShort: (String) -> Unit,
    isBlocked: (String?, String?) -> Boolean
) {
    val list = rememberPagedItems<VideoSummary>("all-shorts", catalog, key = { it.id }) { after ->
        catalog.publicShorts(after).let { it.videos to it.cursor }
    }
    val shown = list.items.filterNot { it.isBlockedBy(isBlocked) }
    val grid = rememberLazyGridState()
    val isEndNear by remember {
        derivedStateOf { grid.layoutInfo.run { (visibleItemsInfo.lastOrNull()?.index ?: 0) >= totalItemsCount - NEAR_THE_END } }
    }
    LaunchedEffect(isEndNear, list.items.size, shown.size, list.isLoading) {
        list.shows(shown.size)
        val isIdle = !list.isLoading && !list.hasFailed && !list.isPaused
        if (isEndNear && list.hasMore && isIdle) list.more()
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyVerticalGrid(
            state = grid,
            columns = ShortsColumns,
            modifier = Modifier.testTag("all-shorts"),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(shown, key = { it.id }) { ShortCard(card(it), onClick = { onShort(it.id) }, saysChannel = true) }
            item(span = { GridItemSpan(maxLineSpan) }) {
                when {
                    list.isLoading -> CircularProgressIndicator(Modifier.padding(16.dp))
                    list.hasFailed -> Button(list::retry, Modifier.padding(16.dp)) { Text(stringResource(R.string.discovery_retry)) }
                    list.isPaused -> Button(list::goOn, Modifier.padding(16.dp).testTag("all-shorts-more")) {
                        Text(stringResource(R.string.discovery_more))
                    }
                    shown.isEmpty() && !list.hasMore -> Text(stringResource(R.string.discovery_empty), Modifier.padding(16.dp))
                }
            }
        }
    }
}
