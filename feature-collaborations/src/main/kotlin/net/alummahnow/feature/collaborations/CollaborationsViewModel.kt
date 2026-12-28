package net.alummahnow.feature.collaborations

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.studio.Collaboration
import net.alummahnow.core.bridge.studio.CollaborationPreview
import net.alummahnow.core.bridge.studio.CollaborationRefusal
import net.alummahnow.core.bridge.studio.CollaborationState
import net.alummahnow.core.bridge.studio.CollaborationsRepository
import net.alummahnow.core.bridge.studio.CollaborationsView
import net.alummahnow.core.bridge.studio.StudioError

/** What came of an answer; [about] is the invitation whose title the text names. */
data class CollaborationNotice(@param:StringRes val text: Int, val isError: Boolean, val about: Collaboration? = null)

/** The preview of one invitation. */
sealed interface PreviewState {
    data object Loading : PreviewState
    data object Failed : PreviewState

    /** [captions]: each track as text, by language. */
    data class Loaded(val preview: CollaborationPreview, val captions: Map<String, String>) : PreviewState
}

data class CollaborationsUiState(
    val view: CollaborationsView = CollaborationsView.INVITATIONS,
    val status: Status = Status.LOADING,
    val items: List<Collaboration> = emptyList(),
    val cursor: String? = null,
    /** Invitations nobody answered yet. */
    val waiting: Int = 0,
    val isLoadingMore: Boolean = false,
    /** The one waiting for the server. */
    val busy: String? = null,
    val notice: CollaborationNotice? = null,
    val opened: Collaboration? = null,
    val preview: PreviewState = PreviewState.Loading
) {
    enum class Status { LOADING, READY, FAILED }
}

/** A channel's invitations to collaborate, and the videos it joined. */
class CollaborationsViewModel(private val repository: CollaborationsRepository, private val channelId: String) : ViewModel() {
    private val mutableState = MutableStateFlow(CollaborationsUiState())
    val state: StateFlow<CollaborationsUiState> = mutableState.asStateFlow()
    private var loadJob: Job? = null
    private var previewJob: Job? = null

    /** Reads the list again without hiding what is there. */
    fun refresh() {
        if (loadJob?.isActive == true || mutableState.value.busy != null) return
        load(quietly = mutableState.value.status == CollaborationsUiState.Status.READY)
    }

    fun show(view: CollaborationsView) {
        if (view == mutableState.value.view) return
        mutableState.update { it.copy(view = view, items = emptyList(), cursor = null, notice = null) }
        load()
    }

    fun load() = load(quietly = false)

    private fun load(quietly: Boolean) {
        loadJob?.cancel()
        mutableState.update {
            it.copy(status = if (quietly) it.status else CollaborationsUiState.Status.LOADING, isLoadingMore = false)
        }
        loadJob = viewModelScope.launch {
            val view = mutableState.value.view
            attempt("collaborations") { repository.list(channelId, view) }.fold(
                onSuccess = { page ->
                    mutableState.update {
                        it.copy(
                            status = CollaborationsUiState.Status.READY,
                            items = page.items,
                            cursor = page.cursor,
                            waiting = page.waiting
                        )
                    }
                },
                onFailure = { if (!quietly) mutableState.update { it.copy(status = CollaborationsUiState.Status.FAILED) } }
            )
        }
    }

    fun loadMore() {
        val now = mutableState.value
        val cursor = now.cursor ?: return
        if (now.isLoadingMore) return
        mutableState.update { it.copy(isLoadingMore = true) }
        loadJob = viewModelScope.launch {
            attempt("more collaborations") { repository.list(channelId, now.view, cursor) }.fold(
                onSuccess = { page ->
                    mutableState.update {
                        it.copy(items = (it.items + page.items).distinctBy(Collaboration::id), cursor = page.cursor, isLoadingMore = false)
                    }
                },
                onFailure = {
                    mutableState.update {
                        it.copy(isLoadingMore = false, notice = CollaborationNotice(R.string.collab_load_failed, isError = true))
                    }
                }
            )
        }
    }

    /** Opens what a notice or a shared link is about: the preview of an open invitation, or the list it is in now. */
    fun openLinked(id: String) {
        viewModelScope.launch {
            val found = attempt("collaboration") { repository.collaboration(id) }.getOrNull()
            when (found?.state) {
                CollaborationState.WAITING -> {
                    show(CollaborationsView.INVITATIONS)
                    open(found)
                }
                CollaborationState.ACCEPTED -> show(CollaborationsView.JOINED)
                else -> mutableState.update { it.copy(notice = CollaborationNotice(R.string.collab_invitation_closed, isError = true)) }
            }
        }
    }

    fun open(item: Collaboration) {
        previewJob?.cancel()
        mutableState.update { it.copy(opened = item, preview = PreviewState.Loading) }
        previewJob = viewModelScope.launch {
            attempt("preview") { repository.preview(item.id) }.fold(
                onSuccess = { preview ->
                    // A track that can't be read leaves the video watchable without it.
                    val captions = preview.captions.mapNotNull { track ->
                        attempt("preview captions") { repository.captions(item.id, track.language) }.getOrNull()
                            ?.let { track.language to it }
                    }.toMap()
                    mutableState.update { it.copy(preview = PreviewState.Loaded(preview, captions)) }
                },
                onFailure = { mutableState.update { it.copy(preview = PreviewState.Failed) } }
            )
        }
    }

    fun close() {
        previewJob?.cancel()
        mutableState.update { it.copy(opened = null) }
    }

    fun accept(item: Collaboration) = answer(item, R.string.collab_accepted_notice) { repository.accept(item.id) }

    fun decline(item: Collaboration, refuseChannel: Boolean) =
        answer(item, R.string.collab_declined_notice) { repository.decline(item.id, refuseChannel) }

    fun leave(item: Collaboration) = answer(item, R.string.collab_left_notice) { repository.leave(item.id) }

    private fun answer(item: Collaboration, @StringRes done: Int, send: suspend () -> Unit) {
        if (mutableState.value.busy != null) return
        val isInvitation = item.state == CollaborationState.WAITING
        mutableState.update { it.copy(busy = item.id, notice = null) }
        viewModelScope.launch {
            attempt("answer", send).fold(
                onSuccess = {
                    close()
                    mutableState.update {
                        it.copy(
                            busy = null,
                            items = it.items.filterNot { row -> row.id == item.id },
                            waiting = if (isInvitation) (it.waiting - 1).coerceAtLeast(0) else it.waiting,
                            notice = CollaborationNotice(done, isError = false, about = item)
                        )
                    }
                },
                onFailure = { e ->
                    close()
                    mutableState.update { it.copy(busy = null, notice = CollaborationNotice(refusalText(e), isError = true)) }
                    load()
                }
            )
        }
    }

    private fun refusalText(e: Throwable): Int {
        val reason = (e as? StudioError.CollaborationRefused)?.reason
        return when {
            reason?.isNotReady == true -> R.string.collab_not_ready_to_join
            reason in CLOSED -> R.string.collab_invitation_closed
            else -> R.string.collab_action_failed
        }
    }

    private companion object {
        val CLOSED = setOf(CollaborationRefusal.INVITATION_CLOSED, CollaborationRefusal.NOT_FOUND)
    }
}
