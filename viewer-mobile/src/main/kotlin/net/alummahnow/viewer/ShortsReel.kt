package net.alummahnow.viewer

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Comment
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.credit
import net.alummahnow.core.bridge.model.isBlockedBy
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.format.compactCount
import net.alummahnow.design.format.currentLocale
import net.alummahnow.feature.home.rememberVideoFeed
import net.alummahnow.feature.viewer.R as ViewerR
import net.alummahnow.feature.viewer.comments.CommentThread
import net.alummahnow.feature.viewer.engage.EngagementViewModel
import net.alummahnow.player.MediaItems
import net.alummahnow.player.ui.PlayerPictureInPicture
import net.alummahnow.player.ui.ShortVideoSurface

@Composable
internal fun ShortsReel(
    repository: CatalogRepository,
    startId: String?,
    player: Player?,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    blocked: (String?, String?) -> Boolean,
    onChannel: ((String) -> Unit)? = null,
    viewer: ViewerRepository? = null,
    userId: String? = null,
    community: CommunityHooks? = null,
    onSignIn: () -> Unit = {},
    inPip: Boolean = false,
    pip: PlayerPictureInPicture? = null
) {
    val feed = rememberVideoFeed(repository to startId) { cursor -> repository.publicShorts(cursor ?: startId) }
    val ids = (listOfNotNull(startId) + feed.videos.filterNot { it.isBlockedBy(blocked) }.map { it.id }).distinct()
    val pager = rememberPagerState(pageCount = { ids.size })
    val id = ids.getOrNull(pager.settledPage)
    var retry by remember(id) { mutableIntStateOf(0) }
    val clip by produceState<Result<VideoDetail>?>(null, repository, id, retry) {
        value = null
        if (id != null) {
            value = try {
                val video = repository.video(id)
                if (video.playUrl.isNullOrBlank()) throw CoreError.NotFound("short playback")
                Result.success(video)
            } catch (error: CoreError) {
                Result.failure(error)
            }
        }
    }
    val active = clip?.getOrNull()?.takeUnless { it.summary.isBlockedBy(blocked) }
    val locale = currentLocale()
    LaunchedEffect(player, active?.id) {
        if (player != null && active != null) {
            player.setMediaItem(MediaItems.playable(active, locale))
            player.prepare()
            player.playWhenReady = true
        }
    }
    DisposableEffect(player, active?.id) {
        onDispose {
            if (active != null && player?.currentMediaItem?.mediaId == active.id) player.pause()
        }
    }
    LaunchedEffect(pager.settledPage, feed.cursor, ids.size) {
        if (feed.cursor != null && pager.settledPage >= (ids.size - 2).coerceAtLeast(0)) feed.loadMore()
    }

    // The small window shows the clip alone; the reel stays where it was for the way back.
    if (inPip && player != null && active != null) {
        ShortVideoSurface(player, active.summary.thumbnailUrl, Modifier.fillMaxSize(), pip)
        return
    }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
            BrowsingHeader(onBack, onSearch, title = stringResource(ViewerR.string.collection_shorts))
            if (ids.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    when {
                        feed.loading -> CircularProgressIndicator()
                        feed.failed -> Button(feed::retry) { Text(stringResource(DesignR.string.aun_retry)) }
                        else -> Text(stringResource(ViewerR.string.discovery_empty))
                    }
                }
            } else {
                VerticalPager(state = pager, modifier = Modifier.weight(1f).background(Color.Black), key = { ids[it] }) { page ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        if (page == pager.settledPage) {
                            when {
                                clip?.isFailure == true -> Button({ retry++ }) { Text(stringResource(DesignR.string.aun_retry)) }
                                clip != null && active == null -> Text(stringResource(ViewerR.string.collection_channel_hidden))
                                player != null && active != null -> Box(
                                    Modifier.aspectRatio(9f / 16f, matchHeightConstraintsFirst = true)
                                ) {
                                    ShortVideoSurface(player, active.summary.thumbnailUrl, Modifier.fillMaxSize(), pip)
                                    ShortOverlay(
                                        active,
                                        repository,
                                        viewer,
                                        userId,
                                        community,
                                        onSignIn,
                                        onChannel,
                                        modifier = Modifier.align(Alignment.BottomCenter)
                                    )
                                }
                                else -> CircularProgressIndicator()
                            }
                        }
                    }
                }
                if (feed.failed && feed.cursor != null) {
                    TextButton(onClick = feed::retry) { Text(stringResource(DesignR.string.aun_retry)) }
                }
            }
        }
    }
}

@Composable
private fun ShortOverlay(
    clip: VideoDetail,
    catalog: CatalogRepository,
    viewer: ViewerRepository?,
    userId: String?,
    community: CommunityHooks?,
    onSignIn: () -> Unit,
    onChannel: ((String) -> Unit)?,
    modifier: Modifier
) {
    val locale = currentLocale()
    val context = LocalContext.current
    val channelId = clip.summary.channelId
    val channel = clip.summary.channelLabel(locale.language)
    val avatar by produceState(clip.summary.channelAvatarUrl, catalog, channelId) {
        if (value != null) return@produceState
        value = try {
            channelId?.let { catalog.publicChannel(it, false).channel.avatarUrl }
        } catch (_: CoreError) {
            null
        }
    }
    val vm: EngagementViewModel = viewModel(key = "shorts-${clip.id}-${viewerIdentityKey(userId, viewer?.actingChannelId)}") {
        EngagementViewModel(viewer.takeIf { userId != null }, userId, clip.id, channelId, clip.likes)
    }
    val engagement by vm.state.collectAsStateWithLifecycle()
    val notices = rememberNotices(vm.notices, onSignIn)
    Row(
        modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .9f))))
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                clip.summary.title.resolve(locale),
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            val credit = clip.summary.credit(locale.language)
            if (credit != null) {
                val hooks = CreditHooks(viewer, userId, { community?.ownChannels.orEmpty() }, onSignIn, onChannel)
                VideoCreditBlock(clip.id, credit, hooks, nameColor = Color.White, restColor = Color.White)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    channel?.let {
                        Box(Modifier.size(28.dp).clip(CircleShape).background(Color.DarkGray), contentAlignment = Alignment.Center) {
                            if (avatar == null) {
                                Text(channel.trim().take(1), color = Color.White)
                            } else {
                                AsyncImage(avatar, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            }
                        }
                        Text(it, Modifier.weight(1f), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (engagement.canSubscribe && community?.hidesSubscription(userId, channelId) != true) {
                        Button(onClick = vm::toggleSubscribe, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                            val label = when {
                                engagement.subscribed -> ViewerR.string.collection_subscribed
                                else -> ViewerR.string.collection_subscribe
                            }
                            Text(stringResource(label))
                        }
                    }
                }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ShortAction(
                if (engagement.liked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                stringResource(if (engagement.liked) ViewerR.string.viewer_unlike else ViewerR.string.viewer_like),
                compactCount(engagement.likes),
                vm::toggleLike
            )
            if (viewer != null && community != null) {
                VideoComments(viewer, userId, CommentThread.Video(clip.id), community, onSignIn) { count, open ->
                    val label = stringResource(ViewerR.string.viewer_comments)
                    ShortAction(Icons.AutoMirrored.Outlined.Comment, label, count?.let { compactCount(it.toLong()) } ?: label, open)
                }
            }
            val shareLabel = stringResource(R.string.shorts_share)
            ShortAction(Icons.Outlined.Share, shareLabel, clip.sharesCount?.let { compactCount(it) } ?: shareLabel) {
                val url = "${BuildConfig.WEB_BASE_URL.trimEnd('/')}/${locale.language}/shorts/${android.net.Uri.encode(clip.id)}"
                val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url)
                context.startActivity(Intent.createChooser(share, null))
            }
        }
    }
    notices()
}

@Composable
private fun ShortAction(icon: ImageVector, label: String, caption: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(
            onClick = onClick,
            modifier = Modifier.size(48.dp).background(Color.Black.copy(alpha = .60f), CircleShape)
        ) {
            Icon(icon, contentDescription = label, tint = Color.White)
        }
        Text(caption, color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}
