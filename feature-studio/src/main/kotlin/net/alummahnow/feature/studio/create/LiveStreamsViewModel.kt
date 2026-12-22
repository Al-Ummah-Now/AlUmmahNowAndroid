package net.alummahnow.feature.studio.create

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.studio.StudioLiveRepository
import net.alummahnow.core.bridge.studio.StudioLiveStream
import net.alummahnow.feature.studio.attempt

sealed interface LiveStreamsState {
    data object Loading : LiveStreamsState
    data object Failed : LiveStreamsState
    data class Content(val streams: List<StudioLiveStream>) : LiveStreamsState
}

/** The channel's live streams on the Create page. A failed refresh keeps the list that is there. */
class LiveStreamsViewModel(private val repository: StudioLiveRepository, private val channelId: String) : ViewModel() {
    private val mutableState = MutableStateFlow<LiveStreamsState>(LiveStreamsState.Loading)
    val state: StateFlow<LiveStreamsState> = mutableState.asStateFlow()
    private var job: Job? = null

    fun load() {
        if (job?.isActive == true) return
        if (state.value is LiveStreamsState.Failed) mutableState.value = LiveStreamsState.Loading
        job = viewModelScope.launch {
            attempt("studio.live", "live streams") { repository.liveStreams(channelId) }.fold(
                onSuccess = { mutableState.value = LiveStreamsState.Content(it) },
                onFailure = { if (state.value !is LiveStreamsState.Content) mutableState.value = LiveStreamsState.Failed }
            )
        }
    }
}
