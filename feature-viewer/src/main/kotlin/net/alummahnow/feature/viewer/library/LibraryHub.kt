package net.alummahnow.feature.viewer.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.viewer.LibraryPage
import net.alummahnow.core.bridge.viewer.LibraryVideo
import net.alummahnow.core.bridge.viewer.ViewerPlaylist
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.design.components.Thumbnail
import net.alummahnow.design.components.VideoCardText
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.countLabel
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.numberLabel
import net.alummahnow.design.format.videoCardMeta
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.feature.viewer.R
import net.alummahnow.feature.viewer.discovery.forCard

/** One section of You: its first items, its size when known, and whether it is loading or failed. */
data class HubSection<T>(
    val loading: Boolean = true,
    val failed: Boolean = false,
    val items: List<T> = emptyList(),
    val total: Int? = null
)

/** The website's You page (LibraryHub): History, Watch later, Liked videos and your playlists. */
data class LibraryHubState(
    val history: HubSection<LibraryVideo> = HubSection(),
    val watchLater: HubSection<LibraryVideo> = HubSection(),
    val liked: HubSection<LibraryVideo> = HubSection(),
    val playlists: HubSection<ViewerPlaylist> = HubSection()
)

/** Loads every section of You on its own, so one failing section shows its retry and the others still fill. */
class LibraryHubViewModel(private val repository: ViewerRepository) : ViewModel() {
    private val mutableState = MutableStateFlow(LibraryHubState())
    val state: StateFlow<LibraryHubState> = mutableState.asStateFlow()

    init {
        listOf(LibraryList.HISTORY, LibraryList.WATCH_LATER, LibraryList.LIKED, LibraryList.PLAYLISTS).forEach(::load)
    }

    fun load(list: LibraryList) {
        viewModelScope.launch {
            when (list) {
                LibraryList.PLAYLISTS -> {
                    mutableState.update { it.copy(playlists = HubSection()) }
                    val section = runCatching { repository.playlists() }
                        .map { HubSection(loading = false, items = it.take(PREVIEW), total = it.size) }
                        .getOrElse { failed(list, it) }
                    mutableState.update { it.copy(playlists = section) }
                }
                else -> {
                    update(list, HubSection())
                    val section = runCatching { page(list) }
                        .map { HubSection(loading = false, items = it.items.take(PREVIEW), total = it.size()) }
                        .getOrElse { failed(list, it) }
                    update(list, section)
                }
            }
        }
    }

    private suspend fun page(list: LibraryList): LibraryPage = when (list) {
        LibraryList.HISTORY -> repository.history(null)
        LibraryList.LIKED -> repository.liked(null)
        else -> repository.watchLater(null)
    }

    private fun update(list: LibraryList, section: HubSection<LibraryVideo>) = mutableState.update {
        when (list) {
            LibraryList.HISTORY -> it.copy(history = section)
            LibraryList.LIKED -> it.copy(liked = section)
            else -> it.copy(watchLater = section)
        }
    }

    private fun <T> failed(list: LibraryList, error: Throwable): HubSection<T> {
        AunLog.w("library", "you section failed", "list" to list.route, "type" to error.javaClass.simpleName)
        return HubSection(loading = false, failed = true)
    }

    private companion object {
        /** The website shows six of each list. */
        const val PREVIEW = 6
    }
}

/** The list's size: the server's total, or what one page holds when there is no next page. */
private fun LibraryPage.size(): Int? = total ?: items.size.takeIf { nextCursor == null }

/**
 * You, as the website draws it: each list as a titled row of its newest items with its size and "See all"; an empty
 * list says what will appear there. Playlists always offer "See all", which is Manage playlists (Watch later too).
 */
@Composable
fun LibraryHubScreen(
    state: LibraryHubState,
    onOpen: (LibraryList) -> Unit,
    onVideo: (String) -> Unit,
    onPlaylist: (ViewerPlaylist) -> Unit,
    onRetry: (LibraryList) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).testTag("library-hub"),
        contentPadding = PaddingValues(vertical = FanousTokens.Spacing.md),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg)
    ) {
        videoSection(LibraryList.HISTORY, Icons.Filled.History, state.history, R.string.viewer_hub_empty_history, onOpen, onVideo, onRetry)
        videoSection(
            LibraryList.WATCH_LATER,
            Icons.Filled.WatchLater,
            state.watchLater,
            R.string.viewer_hub_empty_watch_later,
            onOpen,
            onVideo,
            onRetry
        )
        videoSection(LibraryList.LIKED, Icons.Filled.ThumbUp, state.liked, R.string.viewer_hub_empty_liked, onOpen, onVideo, onRetry)
        item(key = "playlists") {
            HubSectionBlock(
                list = LibraryList.PLAYLISTS,
                title = stringResource(R.string.viewer_hub_playlists),
                icon = Icons.AutoMirrored.Filled.PlaylistPlay,
                section = state.playlists,
                empty = R.string.viewer_hub_empty_playlists,
                seeAllAlways = true,
                onOpen = onOpen,
                onRetry = onRetry
            ) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = FanousTokens.Spacing.lg),
                    horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
                ) {
                    items(state.playlists.items, key = { it.id }) { playlist -> PlaylistTile(playlist) { onPlaylist(playlist) } }
                }
            }
        }
    }
}

@Suppress("LongParameterList")
private fun androidx.compose.foundation.lazy.LazyListScope.videoSection(
    list: LibraryList,
    icon: ImageVector,
    section: HubSection<LibraryVideo>,
    empty: Int,
    onOpen: (LibraryList) -> Unit,
    onVideo: (String) -> Unit,
    onRetry: (LibraryList) -> Unit
) {
    item(key = list.route) {
        HubSectionBlock(list, stringResource(list.title), icon, section, empty, seeAllAlways = false, onOpen, onRetry) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = FanousTokens.Spacing.lg),
                horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
            ) {
                items(section.items, key = { it.id }) { video ->
                    VideoTile(video, showProgress = list == LibraryList.HISTORY) { onVideo(video.id) }
                }
            }
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun <T> HubSectionBlock(
    list: LibraryList,
    title: String,
    icon: ImageVector,
    section: HubSection<T>,
    empty: Int,
    seeAllAlways: Boolean,
    onOpen: (LibraryList) -> Unit,
    onRetry: (LibraryList) -> Unit,
    content: @Composable () -> Unit
) {
    Column(Modifier.fillMaxWidth().testTag("library-section-${list.route}")) {
        Row(
            Modifier.fillMaxWidth().padding(start = FanousTokens.Spacing.lg, end = FanousTokens.Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).semantics { heading() }
            )
            section.total?.takeIf { it > 0 }?.let {
                Text(
                    aunString(R.string.viewer_hub_count, numberLabel(it.toLong())),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Box(Modifier.weight(1f))
            if (seeAllAlways || (section.total ?: section.items.size) > 0) {
                TextButton(onClick = { onOpen(list) }, modifier = Modifier.testTag("library-${list.route}")) {
                    Text(stringResource(R.string.viewer_see_all))
                }
            } else {
                // Keeps every header the same height, with or without "See all".
                Box(Modifier.height(HEADER_MIN.dp))
            }
        }
        when {
            section.loading -> LoadingRow()
            section.failed -> Row(
                Modifier.padding(horizontal = FanousTokens.Spacing.lg),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.viewer_hub_failed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f, fill = false)
                )
                TextButton(onClick = { onRetry(list) }) { Text(stringResource(R.string.viewer_retry)) }
            }
            section.items.isEmpty() -> Text(
                stringResource(empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = FanousTokens.Spacing.lg).testTag("library-empty-${list.route}")
            )
            else -> content()
        }
    }
}

@Composable
private fun LoadingRow() {
    Row(
        Modifier.padding(horizontal = FanousTokens.Spacing.lg),
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
    ) {
        repeat(LOADING_TILES) {
            Box(
                Modifier.width(TILE_WIDTH.dp).aspectRatio(16f / 9f)
                    .background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.medium)
            )
        }
    }
}

@Composable
private fun VideoTile(video: LibraryVideo, showProgress: Boolean, onClick: () -> Unit) {
    Column(Modifier.width(TILE_WIDTH.dp).clickable(onClick = onClick).testTag("library-hub-video")) {
        Thumbnail(video.thumbnailUrl, video.durationSeconds)
        if (showProgress) {
            val watched = video.progress?.takeIf { it > 0f }
            // A video with no progress keeps the bar's room, so the titles along the row stay on one line.
            if (watched != null) WatchedBar(watched) else Spacer(Modifier.height((WATCHED_GAP + WATCHED_HEIGHT).dp))
        }
        VideoCardText(
            title = video.title,
            channel = video.channelName,
            // A history entry carries neither views nor a date, so its row keeps no line for them.
            meta = if (showProgress) null else videoCardMeta(video.views, video.publishedAt),
            modifier = Modifier.padding(top = FanousTokens.Spacing.xs),
            credit = video.credit(currentLocale().language).forCard()
        )
    }
}

/** "1.2K views · 3 days ago", as on every card; nothing for a history entry, which carries neither. */
@Composable
internal fun LibraryVideoMeta(video: LibraryVideo) {
    val meta = videoCardMeta(video.views, video.publishedAt)
    if (meta.isEmpty()) return
    Text(
        meta,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun PlaylistTile(playlist: ViewerPlaylist, onClick: () -> Unit) {
    Column(Modifier.width(TILE_WIDTH.dp).clickable(onClick = onClick).testTag("library-hub-playlist")) {
        Box(contentAlignment = Alignment.Center) {
            Thumbnail(playlist.thumbnailUrl, null)
            if (playlist.thumbnailUrl == null) {
                Icon(Icons.AutoMirrored.Filled.PlaylistPlay, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(
            playlist.title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = FanousTokens.Spacing.xs)
        )
        Text(
            countLabel(R.plurals.explore_video_count, playlist.videosCount.toLong()),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

/** The web's watched bar: one plain track with the watched part filled, no gap or end dot. */
@Composable
internal fun WatchedBar(progress: Float) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(top = WATCHED_GAP.dp)
            .height(WATCHED_HEIGHT.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape)
    ) {
        Box(
            Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .height(WATCHED_HEIGHT.dp)
                .background(MaterialTheme.colorScheme.primary, CircleShape)
        )
    }
}

private const val TILE_WIDTH = 168
private const val LOADING_TILES = 3
private const val HEADER_MIN = 48
private const val WATCHED_GAP = 2
private const val WATCHED_HEIGHT = 4
