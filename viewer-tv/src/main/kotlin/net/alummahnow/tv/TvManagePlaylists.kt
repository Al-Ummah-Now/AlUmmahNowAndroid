package net.alummahnow.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.duplicates.DuplicatePlaylistCollectionType
import net.alummahnow.core.bridge.viewer.ViewerPlaylist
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
    BackHandler(enabled = pending != null, onBack = close)
    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            val exit = if (pending == null) onBack else close
            TvAction(stringResource(ViewerR.string.discovery_back), initialFocus = true, onClick = exit)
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
                    CollectionActions(watchLater, onWatchLater, cleanupAvailable) {
                        selected = arrayListOf(DuplicatePlaylistCollectionType.WATCH_LATER.apiValue, "me", watchLater)
                    }
                }
                items(playlists.orEmpty(), key = { it.id }) { playlist ->
                    CollectionActions(playlist.title, { onPlaylist(playlist.id) }, cleanupAvailable) {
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

@Composable
private fun CollectionActions(title: String, open: () -> Unit, cleanupAvailable: Boolean, cleanup: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            TvAction(title, onClick = open)
        }
        if (cleanupAvailable) {
            Column(Modifier.testTag("tv-cleanup-action")) {
                TvAction(stringResource(ViewerR.string.viewer_remove_duplicates), onClick = cleanup)
            }
        }
    }
}
