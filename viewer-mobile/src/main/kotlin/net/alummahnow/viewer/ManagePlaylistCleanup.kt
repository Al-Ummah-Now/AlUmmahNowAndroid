package net.alummahnow.viewer

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import net.alummahnow.core.bridge.duplicates.DuplicatePlaylistCollectionType
import net.alummahnow.core.bridge.duplicates.DuplicatesRepository
import net.alummahnow.core.bridge.viewer.ViewerPlaylist
import net.alummahnow.feature.duplicates.PlaylistDuplicatesRoute
import net.alummahnow.feature.duplicates.PlaylistDuplicatesViewModel
import net.alummahnow.feature.viewer.R as ViewerR

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberPlaylistCleanup(
    repository: DuplicatesRepository?,
    userId: String,
    onFeatureOff: () -> Unit
): ((ViewerPlaylist?) -> Unit)? {
    var pending by rememberSaveable(userId) { mutableStateOf<ArrayList<String>?>(null) }
    if (repository == null) return null
    val watchLater = stringResource(ViewerR.string.viewer_watch_later)
    pending?.let { (kind, id, title) ->
        val type = requireNotNull(DuplicatePlaylistCollectionType.from(kind))
        val vm: PlaylistDuplicatesViewModel = viewModel(key = "cleanup-$userId-$kind-$id") {
            PlaylistDuplicatesViewModel(
                repository = repository,
                collectionType = type,
                collectionId = id,
                collectionTitle = title,
                featureEnabled = true,
                onFeatureOff = {
                    pending = null
                    onFeatureOff()
                }
            )
        }
        ModalBottomSheet(
            onDismissRequest = { pending = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            PlaylistDuplicatesRoute(vm, onBack = { pending = null })
        }
    }
    return { playlist ->
        val type = if (playlist == null) DuplicatePlaylistCollectionType.WATCH_LATER else DuplicatePlaylistCollectionType.PERSONAL
        pending = arrayListOf(type.apiValue, playlist?.id ?: "me", playlist?.title ?: watchLater)
    }
}
