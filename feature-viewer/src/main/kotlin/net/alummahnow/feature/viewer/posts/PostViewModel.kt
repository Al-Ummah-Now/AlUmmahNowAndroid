package net.alummahnow.feature.viewer.posts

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
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.viewer.CommunityPost
import net.alummahnow.core.bridge.viewer.Poll
import net.alummahnow.core.bridge.viewer.ReportReason
import net.alummahnow.core.bridge.viewer.ReportTarget
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.feature.viewer.R
import net.alummahnow.feature.viewer.ViewerNotice
import net.alummahnow.feature.viewer.noticeFor

data class PostState(
    val signedIn: Boolean,
    val loading: Boolean = true,
    val missing: Boolean = false,
    val failed: Boolean = false,
    val post: CommunityPost? = null,
    /** Options picked on a multiple-choice poll, before Vote. */
    val picked: Set<String> = emptySet(),
    val voting: Boolean = false
)

/** One community post, as the website's post page: read it (a guest too), like it, vote in its poll, report it. */
class PostViewModel(private val repository: ViewerRepository?, private val postId: String, val userId: String?) : ViewModel() {
    private val mutableState = MutableStateFlow(PostState(signedIn = repository != null && userId != null))
    val state: StateFlow<PostState> = mutableState.asStateFlow()
    private val noticeChannel = Channel<ViewerNotice>(Channel.BUFFERED)
    val notices: Flow<ViewerNotice> = noticeChannel.receiveAsFlow()

    init {
        load()
    }

    fun load() {
        val repo = repository ?: return mutableState.update { it.copy(loading = false, failed = true) }
        mutableState.update { it.copy(loading = true, failed = false, missing = false) }
        viewModelScope.launch {
            runCatching { repo.post(postId) }
                .onSuccess { post -> mutableState.update { it.copy(loading = false, post = post) } }
                .onFailure { e ->
                    noticeFor(e, "post")
                    mutableState.update { it.copy(loading = false, missing = e is CoreError.NotFound, failed = e !is CoreError.NotFound) }
                }
        }
    }

    private inline fun signedIn(block: (ViewerRepository, CommunityPost) -> Unit) {
        val repo = repository
        val post = mutableState.value.post ?: return
        if (repo == null || userId == null) noticeChannel.trySend(ViewerNotice.SignInNeeded) else block(repo, post)
    }

    fun toggleLike() = signedIn { repo, post ->
        val liked = !post.likedByMe
        setPost { it.copy(likedByMe = liked, likes = (it.likes + if (liked) 1 else -1).coerceAtLeast(0)) }
        viewModelScope.launch {
            runCatching { repo.setPostLiked(post.channelId, post.id, liked) }
                .onSuccess { count -> setPost { it.copy(likes = count) } }
                .onFailure { e ->
                    setPost { it.copy(likedByMe = post.likedByMe, likes = post.likes) }
                    noticeChannel.send(noticeFor(e, "post_like"))
                }
        }
    }

    /** A tap on an option: a single-choice poll votes at once; a multiple-choice one picks, then [vote]. */
    fun choose(optionId: String) = signedIn { _, post ->
        val poll = post.poll ?: return@signedIn
        if (poll.myVotes.isNotEmpty() || poll.isClosed(System.currentTimeMillis())) return@signedIn
        if (poll.multipleChoice) {
            mutableState.update { s -> s.copy(picked = if (optionId in s.picked) s.picked - optionId else s.picked + optionId) }
        } else {
            send(setOf(optionId))
        }
    }

    fun vote() = send(mutableState.value.picked)

    private fun send(options: Set<String>) = signedIn { repo, post ->
        val poll = post.poll ?: return@signedIn
        if (options.isEmpty() || mutableState.value.voting) return@signedIn
        mutableState.update { it.copy(voting = true) }
        viewModelScope.launch {
            runCatching { repo.vote(post.channelId, post.id, options) }
                .onSuccess { results ->
                    setPost { p -> p.copy(poll = merge(poll, results, options)) }
                    mutableState.update { it.copy(picked = emptySet()) }
                }
                .onFailure { e -> noticeChannel.send(noticeFor(e, "post_vote")) }
            mutableState.update { it.copy(voting = false) }
        }
    }

    fun report(reason: ReportReason, details: String?) = signedIn { repo, post ->
        viewModelScope.launch {
            runCatching { repo.report(ReportTarget.POST, post.id, reason, details) }
                .onSuccess { noticeChannel.send(ViewerNotice.Plain(R.string.viewer_report_sent)) }
                .onFailure { e -> noticeChannel.send(noticeFor(e, "post_report")) }
        }
    }

    private fun setPost(change: (CommunityPost) -> CommunityPost) = mutableState.update { s -> s.copy(post = s.post?.let(change)) }

    private fun merge(poll: Poll, results: Poll?, options: Set<String>): Poll {
        if (results == null) return poll.copy(myVotes = options, showResults = true)
        val counted = results.options.associateBy { it.id }
        return poll.copy(
            options = poll.options.map { o -> counted[o.id]?.let { o.copy(votes = it.votes, percentage = it.percentage) } ?: o },
            totalVotes = results.totalVotes,
            showResults = true,
            myVotes = options
        )
    }
}

/** Voting has closed. */
fun Poll.isClosed(nowMs: Long): Boolean = endsAtMs?.let { it <= nowMs } ?: false
