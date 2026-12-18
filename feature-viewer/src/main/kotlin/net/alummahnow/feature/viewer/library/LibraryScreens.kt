package net.alummahnow.feature.viewer.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.alummahnow.core.bridge.viewer.LibraryVideo
import net.alummahnow.core.bridge.viewer.PlaylistVisibility
import net.alummahnow.core.bridge.viewer.SubscribedChannel
import net.alummahnow.core.bridge.viewer.ViewerPlaylist
import net.alummahnow.design.components.ConfirmDialog
import net.alummahnow.design.components.ErrorState
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FullScreenLoading
import net.alummahnow.design.components.Thumbnail
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.avatarInitial
import net.alummahnow.design.format.countLabel
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.percentLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.feature.viewer.R

/** The website's "You": one row per list. */
@Composable
fun LibraryHubScreen(
    onBack: () -> Unit,
    onOpen: (LibraryList) -> Unit,
    modifier: Modifier = Modifier,
    onSearch: (() -> Unit)? = null
) {
    LibraryScaffold(stringResource(R.string.viewer_library), onBack, modifier.testTag("library-hub"), onSearch = onSearch) {
        LazyColumn(Modifier.fillMaxSize()) {
            items(LibraryList.entries) { list ->
                HubRow(list.icon, stringResource(list.title), Modifier.testTag("library-" + list.route)) { onOpen(list) }
            }
        }
    }
}

private val LibraryList.icon: ImageVector get() = when (this) {
    LibraryList.HISTORY -> Icons.Filled.History
    LibraryList.WATCH_LATER -> Icons.Filled.WatchLater
    LibraryList.LIKED -> Icons.Filled.ThumbUp
    LibraryList.PLAYLISTS -> Icons.AutoMirrored.Filled.PlaylistPlay
    LibraryList.SUBSCRIPTIONS -> Icons.Filled.Subscriptions
}

val LibraryList.title: Int get() = when (this) {
    LibraryList.HISTORY -> R.string.viewer_history
    LibraryList.WATCH_LATER -> R.string.viewer_watch_later
    LibraryList.LIKED -> R.string.viewer_liked
    LibraryList.PLAYLISTS -> R.string.viewer_manage_playlists
    LibraryList.SUBSCRIPTIONS -> R.string.viewer_subscriptions
}

@Composable
private fun HubRow(icon: ImageVector, text: String, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg)
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
    }
}

/** What a list row opens: a video in the app, a playlist or a channel on the site. */
data class LibraryNavigation(
    val onVideo: (String) -> Unit,
    val onPlaylist: (ViewerPlaylist) -> Unit,
    val onChannel: (SubscribedChannel) -> Unit
)

@Composable
fun LibraryListScreen(
    state: LibraryState,
    onBack: () -> Unit,
    navigation: LibraryNavigation,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onRemove: (LibraryVideo) -> Unit,
    onClearHistory: () -> Unit,
    onPauseHistory: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onSearch: (() -> Unit)? = null,
    onWatchLater: (() -> Unit)? = null,
    onRemoveDuplicates: ((ViewerPlaylist?) -> Unit)? = null
) {
    val history = state.list == LibraryList.HISTORY
    LibraryScaffold(
        stringResource(state.list.title),
        onBack,
        modifier.testTag("library-list-" + state.list.route),
        onSearch = onSearch,
        actions = { if (history && !state.loading && !state.failed) HistoryMenu(state, onClearHistory, onPauseHistory) }
    ) {
        when {
            state.loading -> FullScreenLoading()
            state.failed -> ErrorState(stringResource(R.string.viewer_load_failed), onRetry)
            else -> LazyColumn(Modifier.fillMaxSize()) {
                if (history && state.historyPaused) {
                    item(key = "paused") {
                        Text(
                            stringResource(R.string.viewer_history_paused),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(FanousTokens.Spacing.lg)
                                .background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.medium)
                                .padding(FanousTokens.Spacing.md)
                                .testTag("history-paused")
                        )
                    }
                }
                if (state.list == LibraryList.PLAYLISTS && onWatchLater != null) {
                    item(key = "manage-watch-later") {
                        ManagedPlaylistRow(
                            title = stringResource(R.string.viewer_watch_later),
                            thumbnailUrl = state.watchLater?.thumbnailUrl,
                            count = state.watchLater?.count,
                            onClick = onWatchLater,
                            onRemoveDuplicates = onRemoveDuplicates?.let { { it(null) } },
                            id = "me"
                        )
                    }
                }
                if (state.isEmpty) {
                    item(key = "empty") {
                        Text(
                            stringResource(state.list.emptyText),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(FanousTokens.Spacing.xl).testTag("library-empty")
                        )
                    }
                }
                items(state.videos, key = { "v-" + it.id }) { video ->
                    VideoRow(video, state.list, onClick = { navigation.onVideo(video.id) }, onRemove = { onRemove(video) })
                }
                items(state.playlists, key = { "p-" + it.id }) { playlist ->
                    ManagedPlaylistRow(
                        title = playlist.title,
                        thumbnailUrl = playlist.thumbnailUrl,
                        count = playlist.videosCount,
                        visibility = playlist.visibility,
                        onClick = { navigation.onPlaylist(playlist) },
                        onRemoveDuplicates = onRemoveDuplicates?.takeIf { playlist.channelId == null }?.let { { it(playlist) } },
                        id = playlist.id
                    )
                }
                items(state.channels, key = { "c-" + it.id }) { channel ->
                    ChannelRow(channel) { navigation.onChannel(channel) }
                }
                if (state.hasMore) {
                    item(key = "more") {
                        Box(Modifier.fillMaxWidth().padding(FanousTokens.Spacing.md), contentAlignment = Alignment.Center) {
                            FanousButton(
                                stringResource(R.string.viewer_load_more),
                                onClick = onLoadMore,
                                kind = FanousButtonKind.Ghost,
                                enabled = !state.loadingMore,
                                modifier = Modifier.testTag("library-more")
                            )
                        }
                    }
                }
            }
        }
    }
}

private val LibraryList.emptyText: Int get() = when (this) {
    LibraryList.HISTORY -> R.string.viewer_empty_history
    LibraryList.WATCH_LATER -> R.string.viewer_empty_watch_later
    LibraryList.LIKED -> R.string.viewer_empty_liked
    LibraryList.PLAYLISTS -> R.string.viewer_no_playlists
    LibraryList.SUBSCRIPTIONS -> R.string.viewer_empty_subscriptions
}

@Composable
private fun HistoryMenu(state: LibraryState, onClear: () -> Unit, onPause: (Boolean) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag("history-menu")) {
            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.viewer_more_actions))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(if (state.historyPaused) R.string.viewer_history_resume else R.string.viewer_history_pause)) },
                modifier = Modifier.testTag("history-pause"),
                onClick = {
                    open = false
                    onPause(!state.historyPaused)
                }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.viewer_history_clear)) },
                enabled = state.videos.isNotEmpty(),
                modifier = Modifier.testTag("history-clear"),
                onClick = {
                    open = false
                    confirmClear = true
                }
            )
        }
    }
    if (confirmClear) {
        ConfirmDialog(
            title = stringResource(R.string.viewer_history_clear_title),
            message = stringResource(R.string.viewer_history_clear_body),
            confirmLabel = stringResource(R.string.viewer_history_clear_confirm),
            onConfirm = {
                confirmClear = false
                onClear()
            },
            onDismiss = { confirmClear = false }
        )
    }
}

@Composable
private fun VideoRow(video: LibraryVideo, list: LibraryList, onClick: () -> Unit, onRemove: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(
                start = FanousTokens.Spacing.lg,
                end = FanousTokens.Spacing.xs,
                top = FanousTokens.Spacing.sm,
                bottom = FanousTokens.Spacing.sm
            )
            .testTag("library-video"),
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md),
        verticalAlignment = Alignment.Top
    ) {
        Column(Modifier.width(THUMB_WIDTH.dp)) {
            Thumbnail(video.thumbnailUrl, video.durationSeconds)
            video.progress?.takeIf { it > 0f }?.let { p ->
                // The web's watched bar: one plain track with the watched part filled, no gap or end dot.
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp)
                        .height(PROGRESS_HEIGHT.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape)
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(p.coerceIn(0f, 1f))
                            .height(PROGRESS_HEIGHT.dp)
                            .background(MaterialTheme.colorScheme.primary, CircleShape)
                    )
                }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                video.title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            video.channelName?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            video.progress?.let { p ->
                Text(
                    if (p >=
                        DONE
                    ) {
                        stringResource(R.string.viewer_completed)
                    } else {
                        aunString(R.string.viewer_percent_watched, percentLabel(p.toDouble()))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        IconButton(onClick = onRemove, modifier = Modifier.testTag("library-remove")) {
            Icon(
                Icons.Outlined.Close,
                contentDescription = stringResource(
                    when (list) {
                        LibraryList.HISTORY -> R.string.viewer_history_remove
                        LibraryList.LIKED -> R.string.viewer_unlike_video
                        else -> R.string.viewer_remove_watch_later
                    }
                ),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * A list in Manage playlists, as the website's playlist manager draws it: the cover, the title, then the size and
 * (for a playlist) whether it is public or private, with the site's lock before "Private". Watch later has no
 * [visibility]. The ⋮ menu holds the duplicate cleanup, anchored to its button.
 */
@Composable
private fun ManagedPlaylistRow(
    title: String,
    thumbnailUrl: String?,
    count: Int?,
    onClick: () -> Unit,
    onRemoveDuplicates: (() -> Unit)?,
    id: String,
    visibility: PlaylistVisibility? = null
) {
    Row(
        Modifier.fillMaxWidth().padding(end = FanousTokens.Spacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            Modifier.weight(1f).clickable(onClick = onClick)
                .padding(
                    start = FanousTokens.Spacing.lg,
                    end = FanousTokens.Spacing.sm,
                    top = FanousTokens.Spacing.sm,
                    bottom = FanousTokens.Spacing.sm
                )
                .testTag(if (id == "me") "manage-watch-later-row" else "library-playlist"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
        ) {
            Box(Modifier.width(COVER_WIDTH.dp), contentAlignment = Alignment.Center) {
                Thumbnail(thumbnailUrl, null)
                if (thumbnailUrl == null) {
                    Icon(
                        Icons.AutoMirrored.Filled.PlaylistPlay,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                PlaylistDetails(count, visibility)
            }
        }
        if (onRemoveDuplicates != null) {
            var open by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { open = true }, modifier = Modifier.testTag("manage-actions-$id")) {
                    Icon(Icons.Filled.MoreVert, contentDescription = aunString(R.string.viewer_playlist_actions, title))
                }
                // Drops from its ⋮ button with its own edge, so it reads as this row's menu over the rows below.
                DropdownMenu(
                    expanded = open,
                    onDismissRequest = { open = false },
                    shape = MaterialTheme.shapes.medium,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.viewer_remove_duplicates)) },
                        modifier = Modifier.testTag("viewer-remove-dup-$id"),
                        onClick = {
                            open = false
                            onRemoveDuplicates()
                        }
                    )
                }
            }
        }
    }
}

/** "6 videos · 🔒 Private": the size, then the visibility in words, as on the website. */
@Composable
private fun PlaylistDetails(count: Int?, visibility: PlaylistVisibility?) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val style = MaterialTheme.typography.bodySmall
    val size = count?.let { countLabel(R.plurals.explore_video_count, it.toLong()) }
    val shown = visibility?.let { if (it == PlaylistVisibility.PRIVATE) R.string.viewer_private else R.string.viewer_public }
    if (size == null && shown == null) return
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.testTag("playlist-details")) {
        size?.let { Text(it, style = style, color = muted, maxLines = 1) }
        if (shown != null) {
            if (size != null) Text(AunFormat.separator(currentLocale()), style = style, color = muted)
            if (visibility == PlaylistVisibility.PRIVATE) {
                Icon(
                    Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = muted,
                    modifier = Modifier.padding(end = FanousTokens.Spacing.xs).size(LOCK.dp)
                )
            }
            Text(stringResource(shown), style = style, color = muted, maxLines = 1)
        }
    }
}

@Composable
private fun ChannelRow(channel: SubscribedChannel, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.md)
            .testTag("library-channel"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
    ) {
        Box(
            Modifier.size(AVATAR.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                avatarInitial(channel.name),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
        Text(
            channel.name,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun LibraryScaffold(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier,
    actions: @Composable () -> Unit = {},
    onSearch: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Surface(modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars), color = MaterialTheme.colorScheme.background) {
        // A readable column on tablets, not rows stretched across the screen.
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = MAX_WIDTH.dp).fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = FanousTokens.Spacing.sm, vertical = FanousTokens.Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("library-back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.viewer_back))
                    }
                    Text(
                        title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.weight(1f).padding(start = FanousTokens.Spacing.sm).semantics { heading() }
                    )
                    if (onSearch != null) {
                        IconButton(onClick = onSearch) {
                            Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.discovery_search))
                        }
                    }
                    actions()
                }
                Box(Modifier.weight(1f)) { content() }
            }
        }
    }
}

private const val THUMB_WIDTH = 160
private const val AVATAR = 40
private const val DONE = 0.95f
private const val PROGRESS_HEIGHT = 4
private const val MAX_WIDTH = 720
private const val COVER_WIDTH = 120
private const val LOCK = 14
