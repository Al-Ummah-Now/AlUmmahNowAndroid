package net.alummahnow.feature.studio.analytics

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.studio.AnalyticsRange
import net.alummahnow.core.bridge.studio.CollaborationRefusal
import net.alummahnow.core.bridge.studio.CollaborationsRepository
import net.alummahnow.core.bridge.studio.SharedAnalytics
import net.alummahnow.core.bridge.studio.StudioError
import net.alummahnow.feature.studio.attempt
import net.alummahnow.feature.studio.studioMessage

data class SharedAnalyticsUiState(
    val range: AnalyticsRange = AnalyticsRange.LAST_28,
    val data: SharedAnalytics? = null,
    @param:StringRes val error: Int? = null,
    /** The video's channel no longer shares its numbers, or this channel is no longer on the video. */
    val hasEnded: Boolean = false
)

/** The numbers of a video of another channel, shared with a channel credited on it. */
class SharedAnalyticsViewModel(private val repository: CollaborationsRepository, private val collaborationId: String) : ViewModel() {
    private val mutableState = MutableStateFlow(SharedAnalyticsUiState())
    val state: StateFlow<SharedAnalyticsUiState> = mutableState.asStateFlow()
    private var job: Job? = null

    /** Another period's numbers never stand under the chosen one. */
    fun setRange(range: AnalyticsRange) {
        if (range == mutableState.value.range) return
        mutableState.update { it.copy(range = range, data = null) }
        load()
    }

    /** Reads the numbers, or reads them again under the ones already shown. */
    fun load() {
        job?.cancel()
        mutableState.update { it.copy(error = null, hasEnded = false) }
        val range = mutableState.value.range
        job = viewModelScope.launch {
            attempt("collaborations", "shared analytics") { repository.analytics(collaborationId, range) }.fold(
                onSuccess = { data -> mutableState.update { it.copy(data = data) } },
                onFailure = { e ->
                    mutableState.update {
                        if (e.endsSharing()) it.copy(data = null, hasEnded = true) else it.copy(error = e.studioMessage())
                    }
                }
            )
        }
    }

    private fun Throwable.endsSharing() = this is StudioError.FeatureOff ||
        (this as? StudioError.CollaborationRefused)?.reason in setOf(CollaborationRefusal.FORBIDDEN, CollaborationRefusal.NOT_FOUND)
}
