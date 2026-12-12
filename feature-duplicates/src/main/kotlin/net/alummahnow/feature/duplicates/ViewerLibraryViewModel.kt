package net.alummahnow.feature.duplicates

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.duplicates.DuplicatePlaylistCollectionType
import net.alummahnow.core.bridge.duplicates.DuplicatesRepository
import net.alummahnow.core.bridge.duplicates.ViewerLibraryCollection

data class ViewerLibraryUiState(
    val featureEnabled: Boolean = false,
    val collections: List<ViewerLibraryCollection> = emptyList(),
    val loading: Boolean = false,
    @param:StringRes val errorRes: Int? = null
) {
    val watchLater: ViewerLibraryCollection?
        get() = collections.firstOrNull { it.type == DuplicatePlaylistCollectionType.WATCH_LATER }

    val personalPlaylists: List<ViewerLibraryCollection>
        get() = collections.filter { it.type == DuplicatePlaylistCollectionType.PERSONAL }
}

/**
 * Signed-in viewer library collections eligible for duplicate cleanup: Watch later and personal playlists.
 * Saved stores community posts under unique database keys and is never included here.
 */
class ViewerLibraryViewModel(
    private val repository: DuplicatesRepository,
    featureEnabled: Boolean = true,
    private val onFeatureOff: () -> Unit = {}
) : ViewModel() {
    private val mutableState = MutableStateFlow(ViewerLibraryUiState(featureEnabled = featureEnabled))
    val state: StateFlow<ViewerLibraryUiState> = mutableState.asStateFlow()
    private var loadJob: Job? = null

    init {
        if (featureEnabled) load()
    }

    fun setFeatureEnabled(enabled: Boolean) {
        if (mutableState.value.featureEnabled == enabled) return
        if (!enabled) {
            loadJob?.cancel()
            mutableState.update { it.copy(featureEnabled = false, collections = emptyList(), errorRes = null) }
        } else {
            mutableState.update { it.copy(featureEnabled = true) }
            load()
        }
    }

    fun load() {
        if (!mutableState.value.featureEnabled) return
        loadJob?.cancel()
        mutableState.update { it.copy(loading = true, errorRes = null) }
        loadJob = viewModelScope.launch {
            runCatching { repository.listViewerCollections() }.fold(
                onSuccess = { items ->
                    val eligible = items.filter {
                        it.type == DuplicatePlaylistCollectionType.WATCH_LATER ||
                            it.type == DuplicatePlaylistCollectionType.PERSONAL
                    }
                    mutableState.update { it.copy(collections = eligible, loading = false, errorRes = null) }
                },
                onFailure = { e ->
                    if (e is CancellationException) throw e
                    if (e.isFeatureOff()) {
                        setFeatureEnabled(false)
                        onFeatureOff()
                    } else {
                        AunLog.w("duplicates", "viewer library load failed", "type" to e.javaClass.simpleName)
                        mutableState.update { it.copy(loading = false, errorRes = e.duplicateErrorMessageRes()) }
                    }
                }
            )
        }
    }
}
