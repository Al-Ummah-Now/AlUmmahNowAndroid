package net.alummahnow.feature.watch

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.design.components.ErrorKind
import net.alummahnow.player.ResumeRules

sealed interface WatchUiState {
    data object Loading : WatchUiState

    /**
     * [resumeAtMs] is where the viewer stopped last time, when the website's resume rules offer it. [relatedStatus] is
     * the related list's own state (the page shows without it); [playlist] is the list watched from (`?list=`).
     */
    data class Content(
        val video: VideoDetail,
        val related: List<VideoSummary>,
        val resumeAtMs: Long? = null,
        val relatedStatus: RelatedStatus = RelatedStatus.LOADED,
        val playlist: PlaylistLoad? = null
    ) : WatchUiState
    data class Error(val kind: ErrorKind) : WatchUiState
}

/** The related list beside or under the video: loading, failed (with Try again) or loaded (the website's states). */
enum class RelatedStatus { LOADING, FAILED, LOADED }

/** Where the viewer stopped in a video: the account's saved position when signed in, the device's otherwise. */
fun interface SavedPositions {
    suspend fun of(videoId: String): SavedPosition?
}

data class SavedPosition(val positionSeconds: Double, val durationSeconds: Double, val completed: Boolean = false)

/** The Shorts player says itself that a Short is not ready yet. */
private val VideoDetail.isShortInTheWorks get() = isProcessing && (isShort || summary.isShortFormat)

class WatchViewModel(
    private val catalog: CatalogRepository,
    private val videoId: String,
    private val savedPositions: SavedPositions? = null,
    /** The public playlist the video is watched from, when the link carries one. */
    private val listId: String? = null
) : ViewModel() {
    private val mutableState = MutableStateFlow<WatchUiState>(WatchUiState.Loading)
    val state: StateFlow<WatchUiState> = mutableState.asStateFlow()

    init {
        load()
    }

    fun load() {
        mutableState.value = WatchUiState.Loading
        viewModelScope.launch {
            mutableState.value = try {
                val video = catalog.video(videoId)
                // Resume is best-effort: without it the video starts from the beginning.
                val saved = async { savedPositions?.let { source -> runCatching { source.of(videoId) }.getOrNull() } }
                when {
                    !video.isReady && !video.isShortInTheWorks -> WatchUiState.Error(ErrorKind.NOT_FOUND)
                    else -> WatchUiState.Content(
                        video,
                        emptyList(),
                        resumeAt(video, saved.await()),
                        relatedStatus = RelatedStatus.LOADING,
                        playlist = listId?.let { PlaylistLoad.Loading }
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: CoreError) {
                AunLog.w("watch", "load failed", "id" to videoId, "error" to e.message)
                WatchUiState.Error(
                    when (e) {
                        is CoreError.Network -> ErrorKind.NETWORK
                        is CoreError.NotFound -> ErrorKind.NOT_FOUND
                        else -> ErrorKind.GENERIC
                    }
                )
            }
            // Related and the playlist come after the video, each on its own: the page works without them.
            (mutableState.value as? WatchUiState.Content)?.let { content ->
                launch { loadRelated(content.video) }
                if (listId != null) launch { loadPlaylist(listId) }
            }
        }
    }

    /** Try again on the related list's failure. */
    fun retryRelated() {
        val content = mutableState.value as? WatchUiState.Content ?: return
        viewModelScope.launch { loadRelated(content.video) }
    }

    /** Try again on the playlist pane's failure. */
    fun retryPlaylist() {
        val list = listId ?: return
        viewModelScope.launch { loadPlaylist(list) }
    }

    private suspend fun loadRelated(video: VideoDetail) {
        updateContent { it.copy(relatedStatus = RelatedStatus.LOADING) }
        val related = try {
            catalog.related(video)
        } catch (e: CancellationException) {
            throw e
        } catch (e: CoreError) {
            AunLog.w("watch", "related failed", "id" to videoId, "error" to e.message)
            null
        }
        updateContent {
            if (related ==
                null
            ) {
                it.copy(relatedStatus = RelatedStatus.FAILED)
            } else {
                it.copy(related = related, relatedStatus = RelatedStatus.LOADED)
            }
        }
    }

    private suspend fun loadPlaylist(id: String) {
        updateContent { it.copy(playlist = PlaylistLoad.Loading) }
        val result = try {
            catalog.publicPlaylist(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: CoreError) {
            AunLog.w("watch", "playlist failed", "list" to id, "error" to e.message)
            null
        }
        updateContent { content ->
            content.copy(
                playlist = result?.let { p ->
                    PlaylistLoad.Ready(
                        title = p.playlist.title.orEmpty(),
                        owner = p.playlist.channelName,
                        videos = p.videos,
                        titles = p.playlist.titleLocalized,
                        owners = p.playlist.channelNameLocalized
                    )
                } ?: PlaylistLoad.Failed
            )
        }
    }

    private fun updateContent(change: (WatchUiState.Content) -> WatchUiState.Content) {
        mutableState.update { s -> if (s is WatchUiState.Content) change(s) else s }
    }

    private fun resumeAt(video: VideoDetail, saved: SavedPosition?): Long? =
        ResumeRules.resumePosition(
            positionSeconds = saved?.positionSeconds,
            durationSeconds = saved?.durationSeconds?.takeIf { it > 0 } ?: video.summary.durationSeconds?.toDouble(),
            completed = saved?.completed == true,
            isLive = video.isLive,
            isShort = video.isShort
        )?.let { (it * MS_PER_SECOND).toLong() }

    class Factory(
        private val catalog: CatalogRepository,
        private val videoId: String,
        private val savedPositions: SavedPositions? = null,
        private val listId: String? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = WatchViewModel(catalog, videoId, savedPositions, listId) as T
    }

    private companion object {
        const val MS_PER_SECOND = 1000.0
    }
}
