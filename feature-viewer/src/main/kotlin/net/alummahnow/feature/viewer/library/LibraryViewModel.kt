package net.alummahnow.feature.viewer.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.viewer.LibraryPage
import net.alummahnow.core.bridge.viewer.LibraryVideo
import net.alummahnow.core.bridge.viewer.SubscribedChannel
import net.alummahnow.core.bridge.viewer.ViewerPlaylist
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.feature.viewer.R
import net.alummahnow.feature.viewer.ViewerNotice
import net.alummahnow.feature.viewer.noticeFor

/** The lists under "You", as on the website's library. */
enum class LibraryList(val route: String) {
    HISTORY("history"),
    WATCH_LATER("watch-later"),
    LIKED("liked"),
    PLAYLISTS("playlists"),
    SUBSCRIPTIONS("subscriptions");

    companion object {
        fun from(route: String?) = entries.firstOrNull { it.route == route }
    }
}

/** A list's cover and size, for its row in Manage playlists: the first video's picture and how many it holds. */
data class LibraryPreview(val thumbnailUrl: String?, val count: Int?)

data class LibraryState(
    val list: LibraryList,
    val loading: Boolean = true,
    val failed: Boolean = false,
    val videos: List<LibraryVideo> = emptyList(),
    val playlists: List<ViewerPlaylist> = emptyList(),
    val channels: List<SubscribedChannel> = emptyList(),
    val nextCursor: String? = null,
    val nextPage: Int? = null,
    val loadingMore: Boolean = false,
    val historyPaused: Boolean = false,
    val watchLater: LibraryPreview? = null
) {
    val isEmpty: Boolean get() = !loading && !failed && videos.isEmpty() && playlists.isEmpty() && channels.isEmpty()
    val hasMore: Boolean get() = nextCursor != null || nextPage != null
}

/** One library list: first page, more pages, and the history's remove, clear and pause. */
class LibraryViewModel(private val repository: ViewerRepository, val list: LibraryList) : ViewModel() {
    private val mutableState = MutableStateFlow(LibraryState(list))
    val state: StateFlow<LibraryState> = mutableState.asStateFlow()
    private val noticeChannel = Channel<ViewerNotice>(Channel.BUFFERED)
    val notices: Flow<ViewerNotice> = noticeChannel.receiveAsFlow()

    init {
        load()
    }

    fun load() {
        mutableState.value = LibraryState(list)
        viewModelScope.launch {
            runCatching {
                when (list) {
                    LibraryList.PLAYLISTS -> {
                        val playlists = repository.playlists()
                        // Watch later's row shows its cover and size too; a failure here leaves the row plain.
                        val watchLater = runCatching { repository.watchLater(null) }.getOrNull()?.let { page ->
                            LibraryPreview(
                                page.items.firstOrNull { v -> !v.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl,
                                page.total ?: page.items.size.takeIf { page.nextCursor == null }
                            )
                        }
                        mutableState.update { it.copy(playlists = playlists, watchLater = watchLater) }
                    }
                    LibraryList.SUBSCRIPTIONS -> {
                        val page = repository.subscriptions(1)
                        mutableState.update { it.copy(channels = page, nextPage = if (page.size >= PAGE) 2 else null) }
                    }
                    else -> {
                        val page = videos(null)
                        val paused = if (list ==
                            LibraryList.HISTORY
                        ) {
                            runCatching { repository.historyPaused() }.getOrDefault(false)
                        } else {
                            false
                        }
                        mutableState.update { it.copy(videos = page.items, nextCursor = page.nextCursor, historyPaused = paused) }
                    }
                }
            }.onFailure { e ->
                noticeFor(e, "library_" + list.route)
                mutableState.update { it.copy(failed = true) }
            }
            mutableState.update { it.copy(loading = false) }
        }
    }

    fun loadMore() {
        val s = mutableState.value
        if (s.loadingMore || !s.hasMore) return
        mutableState.update { it.copy(loadingMore = true) }
        viewModelScope.launch {
            runCatching {
                if (list == LibraryList.SUBSCRIPTIONS) {
                    val page = s.nextPage ?: return@runCatching
                    val more = repository.subscriptions(page)
                    mutableState.update {
                        it.copy(
                            channels = (it.channels + more).distinctBy { c -> c.id },
                            nextPage = if (more.size >=
                                PAGE
                            ) {
                                page + 1
                            } else {
                                null
                            }
                        )
                    }
                } else {
                    val more = videos(s.nextCursor)
                    mutableState.update {
                        it.copy(videos = (it.videos + more.items).distinctBy { v -> v.id }, nextCursor = more.nextCursor)
                    }
                }
            }.onFailure { e -> noticeChannel.send(noticeFor(e, "library_more")) }
            mutableState.update { it.copy(loadingMore = false) }
        }
    }

    private suspend fun videos(cursor: String?): LibraryPage = when (list) {
        LibraryList.HISTORY -> repository.history(cursor)
        LibraryList.LIKED -> repository.liked(cursor)
        else -> repository.watchLater(cursor)
    }

    /** Removes a video from this list (history, Watch later, or liked = unlike). */
    fun remove(video: LibraryVideo) {
        val before = mutableState.value.videos
        mutableState.update { it.copy(videos = it.videos.filterNot { v -> v.id == video.id }) }
        viewModelScope.launch {
            runCatching {
                when (list) {
                    LibraryList.HISTORY -> repository.removeFromHistory(video.id)
                    LibraryList.WATCH_LATER -> repository.setWatchLater(video.id, false)
                    LibraryList.LIKED -> repository.setLiked(video.id, false)
                    else -> Unit
                }
            }.onSuccess {
                if (list == LibraryList.HISTORY) noticeChannel.send(ViewerNotice.Plain(R.string.viewer_history_removed))
                if (list == LibraryList.WATCH_LATER) noticeChannel.send(ViewerNotice.Plain(R.string.viewer_removed_watch_later))
            }.onFailure { e ->
                mutableState.update { it.copy(videos = before) }
                noticeChannel.send(noticeFor(e, "library_remove"))
            }
        }
    }

    fun clearHistory() {
        val before = mutableState.value
        mutableState.update { it.copy(videos = emptyList(), nextCursor = null) }
        viewModelScope.launch {
            runCatching { repository.clearHistory() }.onFailure { e ->
                mutableState.value = before
                noticeChannel.send(noticeFor(e, "history_clear"))
            }
        }
    }

    fun setHistoryPaused(paused: Boolean) {
        mutableState.update { it.copy(historyPaused = paused) }
        viewModelScope.launch {
            runCatching { repository.setHistoryPaused(paused) }.onFailure { e ->
                mutableState.update { it.copy(historyPaused = !paused) }
                noticeChannel.send(noticeFor(e, "history_pause"))
            }
        }
    }

    private companion object {
        /** `GET /api/profile/subscriptions` page size the repository asks for. */
        const val PAGE = 50
    }
}
