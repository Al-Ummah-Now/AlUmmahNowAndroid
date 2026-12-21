package net.alummahnow.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.duplicates.DuplicatePlaylistCollectionType
import net.alummahnow.core.bridge.viewer.ViewerPlaylist
import net.alummahnow.core.bridge.viewer.ViewerRejected
import net.alummahnow.design.format.countLabel
import net.alummahnow.feature.duplicates.PlaylistDuplicatesRoute
import net.alummahnow.feature.duplicates.PlaylistDuplicatesViewModel
import net.alummahnow.feature.viewer.R as ViewerR

@Composable
internal fun TvManagePlaylists(
    account: TvAccountContent,
    userId: String,
    onBack: () -> Unit,
    onPlaylist: (String) -> Unit,
    onWatchLater: () -> Unit,
    modifier: Modifier = Modifier
) {
    var playlists by remember(account) { mutableStateOf<List<ViewerPlaylist>?>(null) }
    var cleanupAvailable by remember(userId) { mutableStateOf(false) }
    var failed by remember(userId) { mutableStateOf(false) }
    var attempt by remember(userId) { mutableIntStateOf(0) }
    var selected by rememberSaveable(userId) { mutableStateOf<ArrayList<String>?>(null) }
    LaunchedEffect(account, attempt) {
        failed = false
        try {
            playlists = account.viewer.playlists().filter { it.channelId == null }
        } catch (_: CoreError) {
            failed = true
        } catch (_: ViewerRejected) {
            failed = true
        }
    }
    LaunchedEffect(account) {
        cleanupAvailable = try {
            account.features().duplicates
        } catch (_: CoreError) {
            false
        }
    }
    val watchLater = stringResource(ViewerR.string.viewer_watch_later)
    val pending = selected
    val close: () -> Unit = {
        selected = null
        attempt++
    }
    val firstCard = remember { FocusRequester() }
    BackHandler(enabled = pending != null, onBack = close)
    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            val exit = if (pending == null) onBack else close
            TvAction(
                stringResource(ViewerR.string.discovery_back),
                modifier = if (pending == null) Modifier.focusProperties { down = firstCard } else Modifier,
                initialFocus = true,
                onClick = exit
            )
            Text(stringResource(ViewerR.string.viewer_manage_playlists), style = MaterialTheme.typography.headlineLarge)
        }
        if (pending != null && cleanupAvailable) {
            val (type, id, title) = pending
            val vm: PlaylistDuplicatesViewModel = viewModel(key = "$userId:$type:$id") {
                PlaylistDuplicatesViewModel(
                    repository = account.duplicates,
                    collectionType = requireNotNull(DuplicatePlaylistCollectionType.from(type)),
                    collectionId = id,
                    collectionTitle = title,
                    featureEnabled = true,
                    onFeatureOff = {
                        selected = null
                        cleanupAvailable = false
                    }
                )
            }
            PlaylistDuplicatesRoute(vm, onBack = close, modifier = Modifier.weight(1f))
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    val preview by collectionPreview(account, null)
                    CollectionActions(
                        watchLater,
                        preview.thumbnail,
                        preview.count,
                        onWatchLater,
                        cleanupAvailable,
                        Modifier.focusRequester(firstCard)
                    ) {
                        selected = arrayListOf(DuplicatePlaylistCollectionType.WATCH_LATER.apiValue, "me", watchLater)
                    }
                }
                items(playlists.orEmpty(), key = { it.id }) { playlist ->
                    // The API's cover first, as on the phone and the website; else the first video's picture.
                    val preview by collectionPreview(account, playlist.id, fetch = playlist.thumbnailUrl == null)
                    CollectionActions(playlist.title, playlist.thumbnailUrl ?: preview.thumbnail, playlist.videosCount, {
                        onPlaylist(playlist.id)
                    }, cleanupAvailable) {
                        selected = arrayListOf(DuplicatePlaylistCollectionType.PERSONAL.apiValue, playlist.id, playlist.title)
                    }
                }
                item {
                    when {
                        failed -> TvAction(stringResource(R.string.tv_retry)) { attempt++ }
                        playlists == null -> CircularProgressIndicator()
                    }
                }
            }
        }
    }
}

private data class CollectionPreview(val thumbnail: String? = null, val count: Int? = null)

@Composable
private fun collectionPreview(account: TvAccountContent, id: String?, fetch: Boolean = true) =
    androidx.compose.runtime.produceState(CollectionPreview(), account, id, fetch) {
        if (!fetch) return@produceState
        value = try {
            if (id == null) {
                val page = account.viewer.watchLater(null)
                CollectionPreview(page.items.firstOrNull()?.thumbnailUrl, page.total)
            } else {
                CollectionPreview(account.viewer.personalPlaylistVideos(id).videos.firstOrNull()?.thumbnailUrl)
            }
        } catch (_: CoreError) {
            CollectionPreview()
        } catch (_: ViewerRejected) {
            CollectionPreview()
        }
    }

@Composable
private fun CollectionActions(
    title: String,
    thumbnail: String?,
    count: Int?,
    open: () -> Unit,
    cleanupAvailable: Boolean,
    cardModifier: Modifier = Modifier,
    cleanup: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceVariant) {
        Row(
            Modifier.fillMaxWidth().padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                onClick = open,
                modifier = cardModifier.weight(1f).focusProperties { canFocus = true },
                interactionSource = interaction,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(if (focused) 3.dp else 1.dp, if (focused) colors.primary else colors.outlineVariant)
            ) {
                Row(
                    Modifier.padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(112.dp, 63.dp).background(colors.secondaryContainer), contentAlignment = Alignment.Center) {
                        if (thumbnail == null) {
                            Text(title.trim().take(1), style = MaterialTheme.typography.headlineLarge)
                        } else {
                            AsyncImage(thumbnail, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                        }
                    }
                    Column {
                        Text(title, style = MaterialTheme.typography.titleLarge)
                        count?.let {
                            Text(countLabel(ViewerR.plurals.explore_video_count, it.toLong()))
                        }
                    }
                }
            }
            if (cleanupAvailable) {
                Column(Modifier.testTag("tv-cleanup-action")) {
                    TvAction(stringResource(ViewerR.string.viewer_remove_duplicates), onClick = cleanup)
                }
            }
        }
    }
}
