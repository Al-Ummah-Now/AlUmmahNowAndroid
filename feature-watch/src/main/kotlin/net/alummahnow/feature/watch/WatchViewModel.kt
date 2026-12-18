package net.alummahnow.feature.watch

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

    /** [resumeAtMs] is where the viewer stopped last time, when the website's resume rules offer it. */
    data class Content(val video: VideoDetail, val related: List<VideoSummary>, val resumeAtMs: Long? = null) : WatchUiState
    data class Error(val kind: ErrorKind) : WatchUiState
}

/** Where the viewer stopped in a video: the account's saved position when signed in, the device's otherwise. */
fun interface SavedPositions {
    suspend fun of(videoId: String): SavedPosition?
}

data class SavedPosition(val positionSeconds: Double, val durationSeconds: Double, val completed: Boolean = false)

class WatchViewModel(
    private val catalog: CatalogRepository,
    private val videoId: String,
    private val savedPositions: SavedPositions? = null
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
                // Related is best-effort: the watch page still works if it fails.
                val related = async { runCatching { catalog.related(video) }.getOrDefault(emptyList()) }
                // Resume is best-effort too: without it the video starts from the beginning.
                val saved = async { savedPositions?.let { source -> runCatching { source.of(videoId) }.getOrNull() } }
                when {
                    !video.isReady -> WatchUiState.Error(ErrorKind.NOT_FOUND)
                    else -> WatchUiState.Content(video, related.await(), resumeAt(video, saved.await()))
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
        }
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
        private val savedPositions: SavedPositions? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = WatchViewModel(catalog, videoId, savedPositions) as T
    }

    private companion object {
        const val MS_PER_SECOND = 1000.0
    }
}
