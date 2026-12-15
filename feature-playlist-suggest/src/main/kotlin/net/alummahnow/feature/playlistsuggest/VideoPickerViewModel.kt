package net.alummahnow.feature.playlistsuggest

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.playlistsuggest.PlaylistSuggestRepository
import net.alummahnow.core.bridge.playlistsuggest.SuggestVideoPreview
import net.alummahnow.core.bridge.playlistsuggest.SuggestVisibility
import net.alummahnow.core.bridge.playlistsuggest.SuggestedVideo
import net.alummahnow.core.bridge.playlistsuggest.SuggestionMember
import net.alummahnow.core.bridge.studio.ContentPage
import net.alummahnow.core.bridge.studio.StudioVideo

data class VideoPickerUiState(
    val playlistTitle: String,
    val loading: Boolean = true,
    @param:StringRes val loadError: Int? = null,
    /** Already in the playlist: shown ticked and locked. */
    val existing: Set<String> = emptySet(),
    /** The Suggested list (up to 12); empty when the switch is off or it failed to load: picking still works. */
    val suggested: List<SuggestedVideo> = emptyList(),
    val videos: List<SuggestionMember> = emptyList(),
    val cursor: String? = null,
    val loadingMore: Boolean = false,
    /** Picked videos in the order they were ticked: the order they are added in. */
    val picked: List<String> = emptyList(),
    val adding: Boolean = false,
    @param:StringRes val addError: Int? = null,
    val added: Boolean = false
)

/**
 * Choose videos for a channel playlist, with the Suggested list above the channel's videos (wiki AUN-PLAYLIST-SUGGEST
 * § Screens: picker). Ticking a suggested row selects the video exactly like ticking it in the list below.
 */
class VideoPickerViewModel(
    private val repository: PlaylistSuggestRepository,
    private val channelId: String,
    private val playlistId: String,
    playlistTitle: String,
    private val suggestionsEnabled: Boolean,
    private val channelVideos: suspend (cursor: String?) -> ContentPage
) : ViewModel() {
    private val mutable = MutableStateFlow(VideoPickerUiState(playlistTitle))
    val state: StateFlow<VideoPickerUiState> = mutable.asStateFlow()

    init {
        load()
    }

    fun retry() = load()

    private fun load() {
        mutable.update { it.copy(loading = true, loadError = null) }
        viewModelScope.launch {
            val suggested = async {
                if (!suggestionsEnabled) {
                    emptyList()
                } else {
                    runCatching { repository.suggestedVideos(channelId, playlistId = playlistId) }
                        .onFailure { e ->
                            if (e is CancellationException) throw e
                            // A failed Suggested list never blocks picking (spec): it is just not shown.
                            AunLog.w(TAG, "suggested videos failed", "type" to e.javaClass.simpleName)
                        }
                        .getOrDefault(emptyList())
                }
            }
            val result = runCatching {
                val existing = repository.playlistVideoIds(playlistId, channelId).toSet()
                existing to channelVideos(null)
            }
            result
                .onSuccess { (existing, page) ->
                    mutable.update {
                        it.copy(
                            loading = false,
                            existing = existing,
                            videos = page.items.map(::toMember),
                            cursor = page.cursor,
                            suggested = suggested.await().filterNot { s -> s.member.id in existing }
                        )
                    }
                }
                .onFailure { e ->
                    if (e is CancellationException) throw e
                    AunLog.w(TAG, "picker load failed", "type" to e.javaClass.simpleName)
                    suggested.cancel()
                    mutable.update { it.copy(loading = false, loadError = e.suggestMessageRes(R.string.pls_picker_load_failed)) }
                }
        }
    }

    fun loadMore() {
        val s = mutable.value
        val cursor = s.cursor ?: return
        if (s.loadingMore) return
        mutable.update { it.copy(loadingMore = true) }
        viewModelScope.launch {
            runCatching { channelVideos(cursor) }
                .onSuccess { page ->
                    mutable.update { st ->
                        val known = st.videos.map { it.id }.toSet()
                        st.copy(
                            videos = st.videos + page.items.map(::toMember).filter {
                                it.id !in known
                            },
                            cursor = page.cursor,
                            loadingMore = false
                        )
                    }
                }
                .onFailure { e ->
                    if (e is CancellationException) throw e
                    mutable.update { it.copy(loadingMore = false, addError = e.suggestMessageRes(R.string.pls_picker_load_failed)) }
                }
        }
    }

    fun toggle(videoId: String) {
        mutable.update { s ->
            if (s.adding || videoId in s.existing) {
                s
            } else {
                s.copy(picked = if (videoId in s.picked) s.picked - videoId else s.picked + videoId, addError = null)
            }
        }
    }

    fun add() {
        val s = mutable.value
        if (s.adding || s.picked.isEmpty()) return
        mutable.update { it.copy(adding = true, addError = null) }
        viewModelScope.launch {
            runCatching { repository.addToPlaylist(playlistId, channelId, s.picked) }
                .onSuccess {
                    mutable.update { it.copy(adding = false, added = true, existing = it.existing + it.picked, picked = emptyList()) }
                }
                .onFailure { e ->
                    if (e is CancellationException) throw e
                    AunLog.w(TAG, "add failed", "type" to e.javaClass.simpleName)
                    mutable.update { it.copy(adding = false, addError = e.suggestMessageRes(R.string.pls_picker_add_failed)) }
                }
        }
    }

    private companion object {
        const val TAG = "playlist-picker"
    }
}

/** A channel video as a picker row, with the same badges as a suggestion's member. */
fun toMember(video: StudioVideo): SuggestionMember = SuggestionMember(
    preview = SuggestVideoPreview(
        id = video.id,
        title = video.title,
        titleEn = video.titleLocalized["en"],
        titleAr = video.titleLocalized["ar"],
        thumbnailUrl = video.thumbnailUrl,
        durationSeconds = video.durationSeconds
    ),
    visibility = if (video.isPublic) SuggestVisibility.PUBLIC else SuggestVisibility.PRIVATE,
    isDraft = video.isDraft
)
