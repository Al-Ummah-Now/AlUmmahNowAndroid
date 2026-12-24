package net.alummahnow.feature.studio.channels

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.studio.AccountSession
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.StudioRepository
import net.alummahnow.feature.studio.attempt
import net.alummahnow.feature.studio.studioMessage

sealed interface ChannelsUiState {
    data object Loading : ChannelsUiState
    data class Content(val channels: List<StudioChannel>, val selectedId: String?) : ChannelsUiState {
        val selected: StudioChannel? get() = channels.firstOrNull { it.id == selectedId }
    }
    data class Error(@param:StringRes val message: Int) : ChannelsUiState
}

/** The active account's channels and the selected one (remembered per account in aun-auth). */
class ChannelsViewModel(
    private val session: AccountSession,
    private val repository: StudioRepository,
    private val accountUserId: String? = null
) : ViewModel() {
    private val mutableState = MutableStateFlow<ChannelsUiState>(ChannelsUiState.Loading)
    val state: StateFlow<ChannelsUiState> = mutableState.asStateFlow()
    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            session.active.distinctUntilChangedBy { it?.userId }.collect { account ->
                val expected = accountUserId
                if (account != null && (expected == null || account.userId == expected)) {
                    load()
                } else {
                    loadJob?.cancel()
                    mutableState.value = ChannelsUiState.Loading
                }
            }
        }
    }

    fun load() {
        loadJob?.cancel()
        val startedUserId = accountUserId ?: session.active.value?.userId ?: return
        if (session.active.value?.userId != startedUserId) return
        mutableState.value = ChannelsUiState.Loading
        loadJob = viewModelScope.launch {
            val result = attempt("studio", "channels") { repository.channels() }
            val active = session.active.value
            if (active?.userId != startedUserId) return@launch
            mutableState.value = result.fold(
                onSuccess = { channels ->
                    val remembered = active.activeChannelId
                    // The remembered channel; with a single channel, that one; otherwise ask.
                    val selected = channels.firstOrNull { it.id == remembered }?.id
                        ?: if (channels.size == 1) channels.first().id else null
                    if (selected != null && selected != remembered) runCatching { session.setActiveChannel(selected) }
                    AunLog.i("studio", "channels loaded", "count" to channels.size)
                    ChannelsUiState.Content(channels, selected)
                },
                onFailure = { ChannelsUiState.Error(it.studioMessage()) }
            )
        }
    }

    /** Channels found or created since [load] said there were none; [openId] opens at once. */
    fun show(channels: List<StudioChannel>, openId: String?) {
        if (accountUserId != null && session.active.value?.userId != accountUserId) return
        loadJob?.cancel()
        mutableState.value = ChannelsUiState.Content(channels, null)
        if (openId != null) select(openId)
    }

    /**
     * Reads the channels again behind the page: a role changed, an invitation was accepted or a channel left. The current
     * channel stays, with its new role; when it is gone the person picks another. A failed read changes nothing.
     */
    fun refresh() {
        val startedUserId = accountUserId ?: session.active.value?.userId ?: return
        if (session.active.value?.userId != startedUserId) return
        if (mutableState.value !is ChannelsUiState.Content) return load()
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val channels = attempt("studio", "channels again") { repository.channels() }.getOrNull() ?: return@launch
            if (session.active.value?.userId == startedUserId) replace(channels)
        }
    }

    /** [channelId] left this account: it goes from the list at once, whatever the next read says. */
    fun left(channelId: String) {
        val s = mutableState.value as? ChannelsUiState.Content ?: return
        replace(s.channels.filter { it.id != channelId })
        refresh()
    }

    private fun replace(channels: List<StudioChannel>) {
        val before = (mutableState.value as? ChannelsUiState.Content)?.selectedId
        val selected = before?.takeIf { id -> channels.any { it.id == id } }
        mutableState.value = ChannelsUiState.Content(channels, selected)
        // Gone, with one channel left: that one opens, as at the start.
        if (before != null && selected == null) channels.singleOrNull()?.let { select(it.id) }
    }

    fun select(channelId: String) {
        if (accountUserId != null && session.active.value?.userId != accountUserId) return
        val s = mutableState.value as? ChannelsUiState.Content ?: return
        runCatching { session.setActiveChannel(channelId) }.onFailure { AunLog.e("studio", "remember channel failed", it) }
        mutableState.value = s.copy(selectedId = channelId)
    }

    /** Back to the picker (keeps the list). */
    fun clearSelection() {
        val s = mutableState.value as? ChannelsUiState.Content ?: return
        mutableState.value = s.copy(selectedId = null)
    }

    class Factory(
        private val session: AccountSession,
        private val repository: StudioRepository,
        private val accountUserId: String? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = ChannelsViewModel(session, repository, accountUserId) as T
    }
}
