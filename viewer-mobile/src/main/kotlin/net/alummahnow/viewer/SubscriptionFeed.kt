package net.alummahnow.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.viewer.SubscribedChannel
import net.alummahnow.core.bridge.viewer.ViewerRejected
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.design.components.SectionHeader
import net.alummahnow.feature.home.rememberVideoFeed
import net.alummahnow.feature.home.videoFeed
import net.alummahnow.feature.viewer.library.LibraryList

@Composable
internal fun SubscriptionFeed(
    repository: ViewerRepository,
    userId: String,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onChannels: () -> Unit,
    onVideo: (String) -> Unit,
    filter: (List<VideoSummary>) -> List<VideoSummary>,
    onChannel: (String) -> Unit = {},
    channelBlocked: (String?, String?) -> Boolean = { _, _ -> false },
    header: @Composable () -> Unit = {
        BrowsingHeader(onBack, onSearch, title = stringResource(R.string.browse_subscriptions))
    }
) {
    val feed = rememberVideoFeed(userId, repository::subscriptionFeed)
    val channels by produceState(emptyList<SubscribedChannel>(), repository, userId) {
        value = try {
            repository.subscriptions(1)
        } catch (_: CoreError) {
            emptyList()
        } catch (_: ViewerRejected) {
            emptyList()
        }
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        header()
        BoxWithConstraints {
            val columns = (maxWidth / 300.dp).toInt().coerceAtLeast(1)
            LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                item {
                    val visible = channels.filterNot { channelBlocked(it.id, it.name) }
                    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp)) {
                        items(visible, key = { it.id }) { channel ->
                            TextButton(onClick = { onChannel(channel.id) }) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box(
                                        Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (channel.avatarUrl.isNullOrBlank()) {
                                            Text(channel.name.trim().take(1))
                                        } else {
                                            AsyncImage(
                                                channel.avatarUrl,
                                                null,
                                                Modifier.matchParentSize(),
                                                contentScale = ContentScale.Crop
                                            )
                                        }
                                    }
                                    Text(channel.name)
                                }
                            }
                        }
                    }
                    TextButton(onClick = onChannels) { Text(stringResource(R.string.browse_subscription_channels)) }
                }
                videoFeed(feed, filter(feed.videos), title = null, onVideo, R.string.browse_subscription_empty, columns)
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
