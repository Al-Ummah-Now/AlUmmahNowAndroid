package net.alummahnow.viewer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.viewer.SubscriptionChanges
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.design.components.SectionHeader
import net.alummahnow.feature.home.rememberVideoFeed
import net.alummahnow.feature.home.videoFeed
import net.alummahnow.feature.viewer.library.LibraryList
import net.alummahnow.feature.viewer.subscriptions.NoSubscriptions
import net.alummahnow.feature.viewer.subscriptions.SubscriptionRow
import net.alummahnow.feature.viewer.subscriptions.SubscriptionRowActions
import net.alummahnow.feature.viewer.subscriptions.noVideosText
import net.alummahnow.feature.viewer.subscriptions.rememberSubscriptionRow

/** The newest videos of the subscribed channels, under those channels. The two load, fail and are empty on their own. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SubscriptionFeed(
    repository: ViewerRepository,
    userId: String,
    onAllSubscriptions: () -> Unit,
    onFindChannels: () -> Unit,
    onVideo: (String) -> Unit,
    filter: (List<VideoSummary>) -> List<VideoSummary>,
    onChannel: (String) -> Unit,
    channelBlocked: (String?, String?) -> Boolean,
    header: @Composable () -> Unit
) {
    // Another account or channel of it, or a channel that came or went: another list
    val round by SubscriptionChanges.round.collectAsStateWithLifecycle()
    val feed = rememberVideoFeed(Triple(userId, repository.actingChannelId, round), isKept = true, repository::subscriptionFeed)
    val row = rememberSubscriptionRow(repository, userId)
    val channels by row.state.collectAsStateWithLifecycle()
    val videos = filter(feed.videos)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column {
            header()
            BoxWithConstraints {
                val columns = (maxWidth / 300.dp).toInt().coerceAtLeast(1)
                PullToRefreshBox(
                    isRefreshing = feed.isRefreshing,
                    onRefresh = {
                        feed.refresh()
                        row.refresh()
                    }
                ) {
                    LazyColumn(Modifier.fillMaxSize().testTag("subscriptions")) {
                        item("channels") {
                            SubscriptionRow(
                                channels,
                                SubscriptionRowActions({ onChannel(it.id) }, onAllSubscriptions, row::refresh, row::loadMore),
                                isBlocked = channelBlocked
                            )
                        }
                        if (channels.none && feed.isEmpty) item("none") { NoSubscriptions(onFindChannels) }
                        videoFeed(feed, videos, title = null, onVideo, noVideosText(channels), columns)
                    }
                }
            }
        }
    }
}

@Composable
internal fun HomeLibraryLinks(onOpen: (LibraryList) -> Unit) {
    Column {
        SectionHeader(stringResource(R.string.browse_library))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(
                listOf(
                    LibraryList.HISTORY to R.string.browse_continue,
                    LibraryList.WATCH_LATER to R.string.browse_watch_later,
                    LibraryList.LIKED to R.string.browse_liked
                )
            ) { (list, label) ->
                OutlinedButton(onClick = { onOpen(list) }) { Text(stringResource(label)) }
            }
        }
    }
}
