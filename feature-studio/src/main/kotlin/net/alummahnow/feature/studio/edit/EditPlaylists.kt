package net.alummahnow.feature.studio.edit

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.StudioPlaylist
import net.alummahnow.core.bridge.studio.StudioRepository
import net.alummahnow.feature.studio.R
import net.alummahnow.feature.studio.attempt

/** The channel's playlists on the edit page, ticked where the video is in them. */
data class PlaylistsInput(
    /** Null until they are read. */
    val playlists: List<StudioPlaylist>? = null,
    val loadFailed: Boolean = false,
    val newName: String = "",
    val busy: Boolean = false,
    val note: EditNote? = null
)

/** Puts the video into playlists and takes it out. Each acts at once, apart from the page's Save. */
class EditPlaylists internal constructor(
    private val repository: StudioRepository,
    private val channelId: String,
    internal val videoId: String,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<VideoEditUiState>
) {
    fun load() {
        state.update { it.copy(playlists = PlaylistsInput()) }
        scope.launch {
            val read = attempt("studio", "playlists") { repository.playlists(channelId) }
            change { it.copy(playlists = read.getOrNull(), loadFailed = read.isFailure) }
        }
    }

    fun toggle(id: String) {
        val playlist = state.value.playlists?.playlists?.firstOrNull { it.id == id } ?: return
        val isIn = videoId in playlist.videoIds
        act(R.string.studio_playlists_save_failed) {
            if (isIn) remove(id) else repository.addToPlaylist(id, channelId, videoId)
            val ids = if (isIn) playlist.videoIds - videoId else playlist.videoIds + videoId
            change { input -> input.copy(playlists = input.playlists?.map { if (it.id == id) it.copy(videoIds = ids) else it }) }
            EditNote(if (isIn) R.string.studio_playlists_removed else R.string.studio_playlists_added, playlist = playlist)
        }
    }

    /** One it is not in any more counts as removed: the answer to the first try was lost, or it was done elsewhere. */
    private suspend fun remove(id: String) {
        try {
            repository.removeFromPlaylist(id, channelId, videoId)
        } catch (e: CoreError.NotFound) {
            val now = repository.playlists(channelId)
            if (now.none { it.id == id } || now.any { it.id == id && videoId in it.videoIds }) throw e
        }
    }

    fun name(text: String) = change { it.copy(newName = text, note = null) }

    fun create() {
        val name = state.value.playlists?.newName.orEmpty().trim().replace(Regex("\\s+"), " ")
        if (name.isEmpty()) {
            change { it.copy(note = EditNote(R.string.studio_playlists_name_required, isError = true)) }
            return
        }
        act(R.string.studio_playlists_create_failed) {
            val created = repository.createPlaylist(channelId, name, videoId)
            change { input -> input.copy(playlists = listOf(created) + input.playlists.orEmpty(), newName = "") }
            if (videoId in created.videoIds) {
                EditNote(R.string.studio_playlists_added, playlist = created)
            } else {
                EditNote(R.string.studio_playlists_save_failed, isError = true)
            }
        }
    }

    private fun act(failure: Int, block: suspend () -> EditNote) {
        if (state.value.playlists?.busy != false) return
        change { it.copy(busy = true, note = null) }
        scope.launch {
            val note = attempt("studio", "video playlists") { block() }.getOrElse { EditNote(failure, isError = true) }
            change { it.copy(busy = false, note = note) }
        }
    }

    private fun change(transform: (PlaylistsInput) -> PlaylistsInput) =
        state.update { it.copy(playlists = it.playlists?.let(transform)) }
}
