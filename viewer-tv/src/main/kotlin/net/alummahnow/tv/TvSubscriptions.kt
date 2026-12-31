package net.alummahnow.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.alummahnow.core.bridge.safety.ViewerBlockStore
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.feature.home.rememberVideoFeed
import net.alummahnow.feature.home.videoFeed
import net.alummahnow.feature.viewer.R as ViewerR
import net.alummahnow.feature.viewer.subscriptions.AllSubscriptions
import net.alummahnow.feature.viewer.subscriptions.NoSubscriptions
import net.alummahnow.feature.viewer.subscriptions.SubscriptionRow
import net.alummahnow.feature.viewer.subscriptions.SubscriptionRowActions
import net.alummahnow.feature.viewer.subscriptions.noVideosText
import net.alummahnow.feature.viewer.subscriptions.rememberSubscriptionRow
import net.alummahnow.feature.viewer.subscriptions.rememberSubscriptions

/** The subscribed channels and their newest videos. Back from a channel, the focus is on that channel again. */
@Composable
internal fun TvSubscriptions(
    viewer: ViewerRepository,
    userId: String,
    onBack: () -> Unit,
    onAll: () -> Unit,
    onFindChannels: () -> Unit,
    onChannel: (String) -> Unit,
    onVideo: (String) -> Unit,
    modifier: Modifier,
    blocks: ViewerBlockStore = remember { ViewerBlockStore() }
) {
    val feed = rememberVideoFeed(viewer, load = viewer::subscriptionFeed)
    val row = rememberSubscriptionRow(viewer, userId)
    val channels by row.state.collectAsStateWithLifecycle()
    val blocked by blocks.entries.collectAsStateWithLifecycle()
    val videos = remember(feed.videos, blocked) { blocks.filterVideos(feed.videos) }
    val returnTo = remember(row) { row.returnTo }
    LaunchedEffect(row) { row.opened = null }
    val actions = SubscriptionRowActions(
        onChannel = {
            row.opened = it.id
            onChannel(it.id)
        },
        onAll = onAll,
        onRetry = row::refresh,
        onMore = row::loadMore
    )
    TvAction(stringResource(ViewerR.string.discovery_back), initialFocus = returnTo == null, onClick = onBack)
    Text(stringResource(R.string.tv_subscriptions), style = MaterialTheme.typography.headlineLarge)
    LazyColumn(modifier.testTag("subscriptions"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item("channels") { SubscriptionRow(channels, actions, returnTo = returnTo, isBlocked = blocks::isChannelBlocked) }
        if (channels.none && feed.isEmpty) item("none") { NoSubscriptions(onFindChannels) }
        videoFeed(feed, videos, title = null, onVideo, noVideosText(channels), columns = 3)
    }
}

@Composable
internal fun TvAllSubscriptions(
    viewer: ViewerRepository,
    userId: String,
    onBack: () -> Unit,
    onFindChannels: () -> Unit,
    onChannel: (String) -> Unit,
    modifier: Modifier
) {
    val channels = rememberSubscriptions(viewer, userId)
    val returns = remember(channels) { channels.returns }
    TvAction(stringResource(ViewerR.string.discovery_back), initialFocus = !returns, onClick = onBack)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(ViewerR.string.subs_all), style = MaterialTheme.typography.headlineLarge)
        AllSubscriptions(channels, onChannel = { onChannel(it.id) }, onFindChannels = onFindChannels)
    }
}
