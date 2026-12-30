package net.alummahnow.feature.viewer.comments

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
import net.alummahnow.core.bridge.viewer.CommentReviewEvent
import net.alummahnow.core.bridge.viewer.CommentReviewWatching
import net.alummahnow.core.bridge.viewer.CommentSettings
import net.alummahnow.core.bridge.viewer.CommentSort
import net.alummahnow.core.bridge.viewer.CommentsPage
import net.alummahnow.core.bridge.viewer.ReportReason
import net.alummahnow.core.bridge.viewer.ReportTarget
import net.alummahnow.core.bridge.viewer.ViewerComment
import net.alummahnow.core.bridge.viewer.ViewerRejected
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.feature.viewer.R
import net.alummahnow.feature.viewer.SendPause
import net.alummahnow.feature.viewer.ViewerNotice
import net.alummahnow.feature.viewer.noticeFor
import net.alummahnow.feature.viewer.terms.ViewerTermsStore

/** Whose comments: a video's, or a community post's (the same actions, other routes). */
sealed interface CommentThread {
    /** [ownerUserId] is the account that owns the video: it may delete anyone's comment and approve held ones. */
    data class Video(val videoId: String, val ownerUserId: String? = null) : CommentThread
    data class Post(val channelId: String, val postId: String) : CommentThread
}

/** Replies under one comment, loaded when opened. */
data class Replies(val items: List<ViewerComment> = emptyList(), val nextCursor: String? = null, val loading: Boolean = true)

/** A comment or reply waiting for the Terms to be accepted. */
data class PendingPost(val text: String, val parentId: String?)

data class CommentsState(
    val signedIn: Boolean,
    val sort: CommentSort = CommentSort.TOP,
    val loading: Boolean = true,
    val failed: Boolean = false,
    val comments: List<ViewerComment> = emptyList(),
    val nextCursor: String? = null,
    val total: Int? = null,
    val settings: CommentSettings = CommentSettings.ON,
    val loadingMore: Boolean = false,
    val replies: Map<String, Replies> = emptyMap(),
    val posting: Boolean = false,
    /** How many comments went out from here: the composer keeps its text until this goes up. */
    val posted: Int = 0,
    /** The last one was too often: the composer says to wait, with the text still in it. */
    val tooOften: Boolean = false,
    /** Set while the Terms dialog is open for this post. */
    val pendingTerms: PendingPost? = null,
    val actingChannelId: String? = null,
    /** The viewer owns the video: they delete any comment and approve held ones, as on the website. */
    val isVideoOwner: Boolean = false,
    /** Changed by their writer while the owner was approving: the new text is shown, to decide on again. */
    val changedComments: Set<String> = emptySet()
) {
    val canWrite: Boolean get() = settings != CommentSettings.OFF

    /** What [userId] wrote and the channel has not decided on yet. */
    fun waiting(userId: String?): List<ViewerComment> =
        (comments + replies.values.flatMap { it.items }).filter { it.isWaiting && it.isMine(userId) }
}

/**
 * Comments as on the website: Top or Newest, replies, write, reply, like, edit and delete one's own, report. The
 * first comment of an account waits for the Terms ([ViewerTermsStore]). Blocking an author is the app's (it hides
 * them on this device, as for live chat users).
 */
@Suppress("TooManyFunctions")
class CommentsViewModel(
    private val repository: ViewerRepository?,
    private val thread: CommentThread,
    val userId: String?,
    private val terms: ViewerTermsStore,
    private val pause: SendPause = SendPause()
) : ViewModel() {
    private val mutableState = MutableStateFlow(
        CommentsState(
            signedIn = repository != null && userId != null,
            actingChannelId = repository?.actingChannelId,
            isVideoOwner = userId != null && thread is CommentThread.Video && thread.ownerUserId == userId
        )
    )
    val state: StateFlow<CommentsState> = mutableState.asStateFlow()
    private val noticeChannel = Channel<ViewerNotice>(Channel.BUFFERED)
    val notices: Flow<ViewerNotice> = noticeChannel.receiveAsFlow()

    /** Approvals on their way: a second tap sends nothing. */
    private val approving = mutableSetOf<String>()

    init {
        load()
    }

    /** Reading is public: a guest reads through [repository] too (the app's guest client); writing needs [userId]. */
    private val reader: ViewerRepository? get() = repository

    fun load(sort: CommentSort = mutableState.value.sort) {
        val repo = reader ?: return mutableState.update { it.copy(loading = false, failed = true) }
        mutableState.update { it.copy(sort = sort, loading = true, failed = false, comments = emptyList(), replies = emptyMap()) }
        viewModelScope.launch {
            runCatching { page(repo, sort, null) }
                .onSuccess { p ->
                    mutableState.update {
                        it.copy(loading = false, comments = p.comments, nextCursor = p.nextCursor, total = p.total, settings = p.settings)
                    }
                }
                .onFailure { e ->
                    noticeFor(e, "comments")
                    mutableState.update { it.copy(loading = false, failed = true) }
                }
        }
    }

    fun loadMore() {
        val repo = reader ?: return
        val s = mutableState.value
        val cursor = s.nextCursor ?: return
        if (s.loadingMore) return
        mutableState.update { it.copy(loadingMore = true) }
        viewModelScope.launch {
            runCatching { page(repo, s.sort, cursor) }
                .onSuccess { p ->
                    mutableState.update {
                        it.copy(comments = (it.comments + p.comments).distinctBy { c -> c.id }, nextCursor = p.nextCursor)
                    }
                }
                .onFailure { e -> noticeChannel.send(noticeFor(e, "comments_more")) }
            mutableState.update { it.copy(loadingMore = false) }
        }
    }

    private suspend fun page(repo: ViewerRepository, sort: CommentSort, cursor: String?): CommentsPage = when (thread) {
        is CommentThread.Video -> repo.comments(thread.videoId, sort, cursor)
        is CommentThread.Post -> repo.postComments(thread.channelId, thread.postId, sort, cursor)
    }

    private suspend fun repliesPage(repo: ViewerRepository, commentId: String, cursor: String?): CommentsPage = when (thread) {
        is CommentThread.Video -> repo.replies(thread.videoId, commentId, cursor)
        is CommentThread.Post -> repo.postReplies(thread.channelId, thread.postId, commentId, cursor)
    }

    fun toggleReplies(comment: ViewerComment) {
        val repo = reader ?: return
        if (comment.id in mutableState.value.replies) {
            mutableState.update { it.copy(replies = it.replies - comment.id) }
            return
        }
        loadReplies(repo, comment.id, null)
    }

    fun moreReplies(commentId: String) {
        val repo = reader ?: return
        val cursor = mutableState.value.replies[commentId]?.nextCursor ?: return
        loadReplies(repo, commentId, cursor)
    }

    private fun loadReplies(repo: ViewerRepository, commentId: String, cursor: String?) {
        mutableState.update { it.copy(replies = it.replies + (commentId to (it.replies[commentId] ?: Replies()).copy(loading = true))) }
        viewModelScope.launch {
            val page = runCatching {
                repliesPage(repo, commentId, cursor)
            }.onFailure { e -> noticeChannel.send(noticeFor(e, "replies")) }.getOrNull()
            mutableState.update { s ->
                val before = s.replies[commentId] ?: Replies()
                val after = if (page == null) {
                    before.copy(loading = false)
                } else {
                    Replies((before.items + page.comments).distinctBy { it.id }, page.nextCursor, loading = false)
                }
                s.copy(replies = s.replies + (commentId to after))
            }
        }
    }

    private inline fun signedIn(block: (ViewerRepository, String) -> Unit) {
        val repo = repository
        val user = userId
        if (repo == null || user == null) noticeChannel.trySend(ViewerNotice.SignInNeeded) else block(repo, user)
    }

    /** Posts [text] (a reply when [parentId] is set). The account's first post opens the Terms first. */
    fun post(text: String, parentId: String? = null) = signedIn { repo, user ->
        val clean = text.trim().take(MAX_LENGTH)
        if (clean.isEmpty() || mutableState.value.posting) return@signedIn
        if (!terms.isAccepted(user)) {
            mutableState.update { it.copy(pendingTerms = PendingPost(clean, parentId)) }
            return@signedIn
        }
        if (pause.isOn) return@signedIn mutableState.update { it.copy(tooOften = true) }
        mutableState.update { it.copy(posting = true, tooOften = false) }
        viewModelScope.launch {
            runCatching {
                when (thread) {
                    is CommentThread.Video -> repo.postComment(thread.videoId, clean, parentId)
                    is CommentThread.Post -> repo.postPostComment(thread.channelId, thread.postId, clean, parentId)
                }
            }.onSuccess { comment ->
                mutableState.update { s ->
                    if (parentId == null) {
                        s.copy(comments = listOf(comment) + s.comments, total = s.total?.plus(1))
                    } else {
                        val replies = (s.replies[parentId] ?: Replies(loading = false)).let { it.copy(items = it.items + comment) }
                        s.copy(
                            replies = s.replies + (parentId to replies),
                            comments = s.comments.map { c -> if (c.id == parentId) c.copy(repliesCount = c.repliesCount + 1) else c }
                        )
                    }
                }
                mutableState.update { it.copy(posted = it.posted + 1) }
                if (comment.isHeld) noticeChannel.send(ViewerNotice.Plain(R.string.viewer_comment_held))
            }.onFailure { e ->
                val notice = noticeFor(e, "comment_post")
                if (pause.begins(e)) mutableState.update { it.copy(tooOften = true) } else noticeChannel.send(notice)
            }
            mutableState.update { it.copy(posting = false) }
        }
    }

    fun acceptTerms() {
        val user = userId ?: return
        val pending = mutableState.value.pendingTerms ?: return
        terms.accept(user)
        mutableState.update { it.copy(pendingTerms = null) }
        post(pending.text, pending.parentId)
    }

    fun declineTerms() = mutableState.update { it.copy(pendingTerms = null) }

    fun edit(comment: ViewerComment, text: String) = signedIn { repo, user ->
        val clean = text.trim().take(MAX_LENGTH)
        if (clean.isEmpty() || !comment.isMine(user, repo.actingChannelId)) return@signedIn
        replace(comment.id) { it.copy(text = clean, isEdited = true) }
        viewModelScope.launch {
            runCatching {
                when (thread) {
                    is CommentThread.Video -> repo.editComment(thread.videoId, comment.id, clean)
                    is CommentThread.Post -> repo.editPostComment(thread.channelId, thread.postId, comment.id, clean)
                }
            }.onSuccess { saved ->
                replace(comment.id) { it.copy(text = saved.text, isEditHeld = saved.isEditHeld) }
                if (saved.isEditHeld) noticeChannel.send(ViewerNotice.Plain(R.string.viewer_comment_edit_held))
            }.onFailure { e ->
                replace(comment.id) { comment }
                noticeChannel.send(noticeFor(e, "comment_edit"))
            }
        }
    }

    fun delete(comment: ViewerComment) = signedIn { repo, user ->
        if (!comment.isMine(user, repo.actingChannelId) && !mutableState.value.isVideoOwner) return@signedIn
        val before = mutableState.value
        mutableState.update { s ->
            s.copy(
                comments = s.comments.filterNot { it.id == comment.id }.map { c ->
                    if (c.id == comment.parentId) c.copy(repliesCount = (c.repliesCount - 1).coerceAtLeast(0)) else c
                },
                replies = s.replies.mapValues { (_, r) -> r.copy(items = r.items.filterNot { it.id == comment.id }) } - comment.id,
                total = if (comment.parentId == null) s.total?.minus(1) else s.total
            )
        }
        viewModelScope.launch {
            runCatching {
                when (thread) {
                    is CommentThread.Video -> repo.deleteComment(thread.videoId, comment.id)
                    is CommentThread.Post -> repo.deletePostComment(thread.channelId, thread.postId, comment.id)
                }
            }.onSuccess { noticeChannel.send(ViewerNotice.Plain(R.string.viewer_comment_deleted)) }
                .onFailure { e ->
                    mutableState.value = before
                    noticeChannel.send(noticeFor(e, "comment_delete"))
                }
        }
    }

    /**
     * The video's owner lets a held comment show to everyone: the text they read, and only that one. When the writer
     * changed it since, nothing is approved; the new text is read and shown, still held, and the owner decides again.
     */
    fun approve(comment: ViewerComment) = signedIn { repo, _ ->
        val video = thread as? CommentThread.Video ?: return@signedIn
        if (!mutableState.value.isVideoOwner || !comment.isHeld || !approving.add(comment.id)) return@signedIn
        viewModelScope.launch {
            runCatching { repo.approveComment(video.videoId, comment.id, comment.textVersion) }
                .onSuccess {
                    replace(comment.id) { it.copy(isHeld = false, textVersion = null) }
                    mutableState.update { it.copy(changedComments = it.changedComments - comment.id) }
                    noticeChannel.send(ViewerNotice.Plain(R.string.viewer_comment_approved))
                }
                .onFailure { e ->
                    if ((e as? ViewerRejected)?.code == ViewerRejected.TEXT_CHANGED) {
                        showChanged(repo, comment)
                    } else {
                        noticeChannel.send(noticeFor(e, "comment_approve"))
                    }
                }
            approving -= comment.id
        }
    }

    private suspend fun showChanged(repo: ViewerRepository, comment: ViewerComment) {
        runCatching { readAgain(repo, listOf(comment)) }
            .onSuccess { found ->
                if (found.none { it.isHeld }) return load()
                mutableState.update { it.copy(changedComments = it.changedComments + comment.id) }
                noticeChannel.send(ViewerNotice.Plain(R.string.viewer_comment_text_changed))
            }
            .onFailure { e -> noticeChannel.send(noticeFor(e, "comment_approve")) }
    }

    /** Shows the channel's decisions on the viewer's own waiting comments while it is collected. */
    suspend fun followReviews(reviews: CommentReviewWatching) = reviews.events().collect { event ->
        when (event) {
            is CommentReviewEvent.Reviewed -> replace(event.commentId) {
                it.copy(text = event.text, isEdited = event.isEdited, isHeld = false, isEditHeld = false)
            }
            CommentReviewEvent.Connected -> {
                val repo = reader ?: return@collect
                runCatching { readAgain(repo, mutableState.value.waiting(userId)) }.onFailure { e -> noticeFor(e, "comments_waiting") }
            }
        }
    }

    /** Reads [wanted] from the server and shows them as they are now; returns those it found. */
    private suspend fun readAgain(repo: ViewerRepository, wanted: List<ViewerComment>): List<ViewerComment> {
        val shown = mutableState.value
        val found = wanted.groupBy { it.parentId }.flatMap { (parent, comments) ->
            val ids = comments.map { it.id }.toSet()
            val listed = if (parent == null) shown.comments.size else shown.replies[parent]?.items?.size ?: 0
            find(ids, listed) { cursor -> if (parent == null) page(repo, shown.sort, cursor) else repliesPage(repo, parent, cursor) }
        }
        found.forEach { now -> replace(now.id) { now } }
        return found
    }

    /** The comments with [ids], from as many pages as the [listed] ones came from and one more for what is new since. */
    private suspend fun find(ids: Set<String>, listed: Int, read: suspend (String?) -> CommentsPage): List<ViewerComment> {
        val found = mutableListOf<ViewerComment>()
        var seen = 0
        var cursor: String? = null
        do {
            val before = seen
            val page = read(cursor)
            found += page.comments.filter { it.id in ids }
            seen += page.comments.size
            cursor = page.nextCursor
        } while (found.size < ids.size && cursor != null && before <= listed)
        return found
    }

    fun toggleLike(comment: ViewerComment) = signedIn { repo, _ ->
        val liked = !comment.isLiked
        replace(comment.id) { it.copy(isLiked = liked, likesCount = (it.likesCount + if (liked) 1 else -1).coerceAtLeast(0)) }
        viewModelScope.launch {
            runCatching {
                when (thread) {
                    is CommentThread.Video -> repo.setCommentLiked(thread.videoId, comment.id, liked)
                    is CommentThread.Post -> repo.setPostCommentLiked(thread.channelId, thread.postId, comment.id, liked)
                }
            }.onSuccess { count -> replace(comment.id) { it.copy(likesCount = count) } }
                .onFailure { e ->
                    replace(comment.id) { comment }
                    noticeChannel.send(noticeFor(e, "comment_like"))
                }
        }
    }

    fun report(comment: ViewerComment, reason: ReportReason, details: String?) = signedIn { repo, _ ->
        viewModelScope.launch {
            runCatching { repo.report(ReportTarget.COMMENT, comment.id, reason, details) }
                .onSuccess { noticeChannel.send(ViewerNotice.Plain(R.string.viewer_report_sent)) }
                .onFailure { e -> noticeChannel.send(noticeFor(e, "comment_report")) }
        }
    }

    private fun replace(id: String, change: (ViewerComment) -> ViewerComment) = mutableState.update { s ->
        s.copy(
            comments = s.comments.map { if (it.id == id) change(it) else it },
            replies = s.replies.mapValues { (_, r) -> r.copy(items = r.items.map { if (it.id == id) change(it) else it }) }
        )
    }

    companion object {
        /** The videos API's comment limit. */
        const val MAX_LENGTH = 10_000
    }
}
