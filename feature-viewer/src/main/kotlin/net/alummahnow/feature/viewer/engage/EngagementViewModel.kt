package net.alummahnow.feature.viewer.engage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.viewer.BellLevel
import net.alummahnow.core.bridge.viewer.PlaylistVisibility
import net.alummahnow.core.bridge.viewer.ViewerPlaylist
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.feature.viewer.R
import net.alummahnow.feature.viewer.ViewerNotice
import net.alummahnow.feature.viewer.noticeFor

/** The watch page's action bar for one video: subscribe and the bell, like, save, Watch later. */
data class EngagementState(
    val signedIn: Boolean,
    val channelId: String?,
    val subscribed: Boolean = false,
    val subscriberCount: Long = 0,
    val bell: BellLevel? = null,
    val liked: Boolean = false,
    val likes: Long = 0,
    val inWatchLater: Boolean = false,
    /** The account's playlists for the save sheet; null until it is opened (or while loading). */
    val playlists: List<ViewerPlaylist>? = null,
    val playlistsFailed: Boolean = false,
    /** The video is on the signed-in account's own channel. */
    val ownChannel: Boolean = false,
    /** The channel's count has come from the server (the guest's too): until then none is shown. */
    val subscriberCountKnown: Boolean = false
) {
    /** The account's own channel is not subscribable (the web hides the button there). */
    val canSubscribe: Boolean get() = !channelId.isNullOrBlank() && !ownChannel
}

/**
 * [userId] is null for a guest: every action then asks to sign in, as the website's buttons do, and only the channel's
 * public subscriber count is read (when there is a [repository]). State changes at once and goes back if the server
 * refuses, with a [ViewerNotice] saying why. [ownerUserId] owns the video's channel: its owner gets no Subscribe.
 */
@Suppress("TooManyFunctions")
class EngagementViewModel(
    private val repository: ViewerRepository?,
    private val userId: String?,
    private val videoId: String,
    channelId: String?,
    likes: Long,
    ownerUserId: String? = null
) : ViewModel() {
    private val mutableState = MutableStateFlow(
        EngagementState(
            signedIn = repository != null && userId != null,
            channelId = channelId?.takeIf { it.isNotBlank() },
            likes = likes,
            ownChannel = (userId != null && userId == ownerUserId) ||
                (!channelId.isNullOrBlank() && channelId == repository?.actingChannelId)
        )
    )
    val state: StateFlow<EngagementState> = mutableState.asStateFlow()
    private val noticeChannel = Channel<ViewerNotice>(Channel.BUFFERED)
    val notices: Flow<ViewerNotice> = noticeChannel.receiveAsFlow()

    init {
        load()
    }

    fun load() {
        val repo = repository ?: return
        val user = userId ?: return loadGuestCount(repo)
        viewModelScope.launch {
            val channel = mutableState.value.channelId
            val reaction = async { runCatching { repo.reaction(videoId, user) }.getOrNull() }
            val later = async { runCatching { repo.inWatchLater(videoId) }.getOrNull() }
            val subscription = channel?.let { async { runCatching { repo.subscription(it) }.getOrNull() } }
            val sub = subscription?.await()
            val bell = if (sub?.subscribed == true && channel != null) runCatching { repo.bell(channel) }.getOrNull() else null
            val r = reaction.await()
            mutableState.update { s ->
                s.copy(
                    liked = r?.liked ?: s.liked,
                    likes = r?.likesCount ?: s.likes,
                    inWatchLater = later.await() ?: s.inWatchLater,
                    subscribed = sub?.subscribed ?: s.subscribed,
                    subscriberCount = sub?.subscriberCount ?: s.subscriberCount,
                    subscriberCountKnown = s.subscriberCountKnown || sub != null,
                    bell = bell
                )
            }
        }
    }

    /** A guest sees the channel's subscriber count too: the status read is public, as on the website. */
    private fun loadGuestCount(repo: ViewerRepository) {
        val channel = mutableState.value.channelId ?: return
        viewModelScope.launch {
            val sub = runCatching { repo.subscription(channel) }.getOrNull() ?: return@launch
            mutableState.update { it.copy(subscriberCount = maxOf(sub.subscriberCount, 0), subscriberCountKnown = true) }
        }
    }

    private inline fun signedIn(block: (ViewerRepository) -> Unit) {
        val repo = repository
        if (repo == null || userId == null) noticeChannel.trySend(ViewerNotice.SignInNeeded) else block(repo)
    }

    fun toggleLike() = signedIn { repo ->
        val before = mutableState.value
        val liked = !before.liked
        mutableState.update { it.copy(liked = liked, likes = (it.likes + if (liked) 1 else -1).coerceAtLeast(0)) }
        viewModelScope.launch {
            runCatching { repo.setLiked(videoId, liked) }.onFailure { e ->
                mutableState.update { it.copy(liked = before.liked, likes = before.likes) }
                noticeChannel.send(noticeFor(e, "like"))
            }
        }
    }

    fun toggleSubscribe() = signedIn { repo ->
        val channel = mutableState.value.channelId ?: return@signedIn
        val before = mutableState.value
        val subscribed = !before.subscribed
        mutableState.update {
            it.copy(
                subscribed = subscribed,
                subscriberCount = (it.subscriberCount + if (subscribed) 1 else -1).coerceAtLeast(0),
                // A new subscription starts on the server's default bell (highlights), as the web's menu shows it.
                bell = if (subscribed) BellLevel.HIGHLIGHTS else null
            )
        }
        viewModelScope.launch {
            runCatching { repo.setSubscribed(channel, subscribed) }
                .onSuccess { s ->
                    mutableState.update { it.copy(subscribed = s.subscribed, subscriberCount = maxOf(s.subscriberCount, 0)) }
                    if (s.subscribed) runCatching { repo.bell(channel) }.getOrNull()?.let { b -> mutableState.update { it.copy(bell = b) } }
                }
                .onFailure { e ->
                    mutableState.update { before }
                    noticeChannel.send(noticeFor(e, "subscribe"))
                }
        }
    }

    fun setBell(level: BellLevel) = signedIn { repo ->
        val channel = mutableState.value.channelId ?: return@signedIn
        val before = mutableState.value.bell
        mutableState.update { it.copy(bell = level) }
        viewModelScope.launch {
            runCatching { repo.setBell(channel, level) }.onFailure { e ->
                mutableState.update { it.copy(bell = before) }
                noticeChannel.send(noticeFor(e, "bell"))
            }
        }
    }

    fun toggleWatchLater() = signedIn { repo ->
        val saved = !mutableState.value.inWatchLater
        mutableState.update { it.copy(inWatchLater = saved) }
        viewModelScope.launch {
            runCatching { repo.setWatchLater(videoId, saved) }
                .onSuccess {
                    noticeChannel.send(
                        ViewerNotice.Plain(if (saved) R.string.viewer_saved_watch_later else R.string.viewer_removed_watch_later)
                    )
                }
                .onFailure { e ->
                    mutableState.update { it.copy(inWatchLater = !saved) }
                    noticeChannel.send(noticeFor(e, "watch_later"))
                }
        }
    }

    /** Opens the save sheet: true when the account may save (a guest gets the sign-in notice instead). */
    fun openSave(): Boolean {
        var allowed = false
        signedIn { repo ->
            allowed = true
            mutableState.update { it.copy(playlists = null, playlistsFailed = false) }
            viewModelScope.launch {
                runCatching { repo.playlists() }
                    .onSuccess { list -> mutableState.update { it.copy(playlists = list) } }
                    .onFailure { e ->
                        noticeFor(e, "playlists")
                        mutableState.update { it.copy(playlists = emptyList(), playlistsFailed = true) }
                    }
            }
        }
        return allowed
    }

    fun togglePlaylist(playlist: ViewerPlaylist) = signedIn { repo ->
        val add = videoId !in playlist.videoIds
        updatePlaylist(playlist.id) { it.withVideo(add) }
        viewModelScope.launch {
            runCatching { repo.setInPlaylist(playlist.id, videoId, add) }
                .onSuccess {
                    noticeChannel.send(
                        ViewerNotice.Plain(if (add) R.string.viewer_saved_to else R.string.viewer_removed_from, playlist.title)
                    )
                }
                .onFailure { e ->
                    updatePlaylist(playlist.id) { it.withVideo(!add) }
                    noticeChannel.send(noticeFor(e, "playlist"))
                }
        }
    }

    fun createPlaylist(title: String, visibility: PlaylistVisibility) = signedIn { repo ->
        val clean = title.trim().take(MAX_TITLE)
        if (clean.isEmpty()) return@signedIn
        viewModelScope.launch {
            runCatching { repo.createPlaylist(clean, visibility, videoId) }
                .onSuccess { created ->
                    mutableState.update { it.copy(playlists = listOf(created) + it.playlists.orEmpty()) }
                    noticeChannel.send(ViewerNotice.Plain(R.string.viewer_saved_to, created.title))
                }
                .onFailure { e -> noticeChannel.send(noticeFor(e, "create_playlist")) }
        }
    }

    private fun updatePlaylist(id: String, change: (ViewerPlaylist) -> ViewerPlaylist) {
        mutableState.update { s -> s.copy(playlists = s.playlists?.map { if (it.id == id) change(it) else it }) }
    }

    private fun ViewerPlaylist.withVideo(add: Boolean) = copy(
        videoIds = if (add) videoIds + videoId else videoIds - videoId,
        videosCount = (videosCount + if (add) 1 else -1).coerceAtLeast(0)
    )

    companion object {
        /** The web's playlist title limit. */
        const val MAX_TITLE = 150
    }
}
