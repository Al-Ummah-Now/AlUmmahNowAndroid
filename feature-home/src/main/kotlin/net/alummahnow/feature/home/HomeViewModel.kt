package net.alummahnow.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import java.time.Duration
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.model.Rail
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.design.components.ErrorKind

sealed interface HomeUiState {
    data object Loading : HomeUiState
    data class Content(val rails: List<Rail>, val isRefreshing: Boolean = false) : HomeUiState
    data class Error(val kind: ErrorKind) : HomeUiState
}

private val SHORTEST_USE = Duration.ofMinutes(1)

class HomeViewModel(private val catalog: CatalogRepository, private val language: String? = null) : ViewModel() {
    private val mutableState = MutableStateFlow<HomeUiState>(HomeUiState.Loading)
    val state: StateFlow<HomeUiState> = mutableState.asStateFlow()

    private val mutableShorts = MutableStateFlow(HomeShorts(isLoading = true))
    val shorts: StateFlow<HomeShorts> = mutableShorts.asStateFlow()

    init {
        load()
    }

    /** Pull-to-refresh keeps the current rails on screen; a first load or retry shows the loader. */
    fun load() {
        loadShorts()
        val current = mutableState.value
        mutableState.value = if (current is HomeUiState.Content) current.copy(isRefreshing = true) else HomeUiState.Loading
        viewModelScope.launch {
            mutableState.value = try {
                val rails = if (language == null) catalog.homeRails() else catalog.rankedHomeRails(language)
                AunLog.i("home", "loaded", "rails" to rails.size)
                // Shorts stand in their own row only
                HomeUiState.Content(rails.map { it.withoutShorts() }.filter { it.videos.isNotEmpty() })
            } catch (e: CancellationException) {
                throw e
            } catch (e: CoreError) {
                if (current is HomeUiState.Content) current.copy(isRefreshing = false) else HomeUiState.Error(e.toKind())
            }
        }
    }

    /** Apart from the rails: a list of Shorts that is slow or fails holds nothing back. */
    fun loadShorts() {
        mutableShorts.update { it.copy(isLoading = true) }
        viewModelScope.launch {
            val read = try {
                catalog.publicShorts(null)
            } catch (e: CoreError) {
                AunLog.w("home", "shorts not read", "type" to e.javaClass.simpleName)
                null
            }
            mutableShorts.update { old ->
                if (read == null) old.copy(isLoading = false) else HomeShorts(videos = read.videos, goodUntil = read.usableUntil())
            }
        }
    }

    private fun Rail.withoutShorts() = copy(videos = videos.filterNot(VideoSummary::isShortFormat))

    /** An answer that is over as it comes would be asked for again and again. */
    private fun VideoFeedPage.usableUntil() = goodUntil?.takeIf { it > Instant.now().plus(SHORTEST_USE) }

    class Factory(private val catalog: CatalogRepository, private val language: String? = null) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = HomeViewModel(catalog, language) as T
    }
}

internal fun CoreError.toKind(): ErrorKind = when (this) {
    is CoreError.Network -> ErrorKind.NETWORK
    is CoreError.NotFound -> ErrorKind.NOT_FOUND
    else -> ErrorKind.GENERIC
}
