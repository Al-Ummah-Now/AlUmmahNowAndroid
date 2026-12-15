package net.alummahnow.fixtures

import net.alummahnow.core.bridge.viewer.AvatarImage
import net.alummahnow.core.bridge.viewer.BellLevel
import net.alummahnow.core.bridge.viewer.ChatModeration
import net.alummahnow.core.bridge.viewer.ChatPermissions
import net.alummahnow.core.bridge.viewer.CommentSort
import net.alummahnow.core.bridge.viewer.CommentsPage
import net.alummahnow.core.bridge.viewer.CommunityPost
import net.alummahnow.core.bridge.viewer.ErasePass
import net.alummahnow.core.bridge.viewer.LibraryPage
import net.alummahnow.core.bridge.viewer.LibraryVideo
import net.alummahnow.core.bridge.viewer.PlaylistVisibility
import net.alummahnow.core.bridge.viewer.Poll
import net.alummahnow.core.bridge.viewer.PostsPage
import net.alummahnow.core.bridge.viewer.ProfileEdit
import net.alummahnow.core.bridge.viewer.ReportReason
import net.alummahnow.core.bridge.viewer.ReportTarget
import net.alummahnow.core.bridge.viewer.SentChatMessage
import net.alummahnow.core.bridge.viewer.SubscribedChannel
import net.alummahnow.core.bridge.viewer.SubscriptionState
import net.alummahnow.core.bridge.viewer.VideoReaction
import net.alummahnow.core.bridge.viewer.ViewerComment
import net.alummahnow.core.bridge.viewer.ViewerPlaylist
import net.alummahnow.core.bridge.viewer.ViewerProfile
import net.alummahnow.core.bridge.viewer.ViewerRepository

/**
 * An in-memory [ViewerRepository] over the brand channel's videos, for view model tests and screenshot frames. Every
 * call is recorded in [calls]; [failNext] makes the next write throw it.
 */
@Suppress("TooManyFunctions")
internal class FakeViewerRepository(arabic: Boolean = false) : ViewerRepository {
    val calls = mutableListOf<String>()
    var failNext: Throwable? = null
    var subscribed = false
    var bellLevel: BellLevel? = null
    val likedIds = mutableSetOf<String>()
    val watchLaterIds = mutableSetOf(BrandChannel.fiqh.id, BrandChannel.khutbah.id)
    var historyPaused = false
    val playlistsList = mutableListOf(
        ViewerPlaylist(
            "p1",
            if (arabic) "للمشاهدة في الجمعة" else "For Friday",
            2,
            PlaylistVisibility.PUBLIC,
            setOf(BrandChannel.khutbah.id, BrandChannel.kahf.id)
        ),
        ViewerPlaylist("p2", if (arabic) "تلاوات" else "Recitations", 1, PlaylistVisibility.PRIVATE, setOf(BrandChannel.kahf.id))
    )
    private val videos = BrandChannel.published.map { v ->
        LibraryVideo(v.id, if (arabic) v.ar else v.en, v.thumbnailUrl, v.seconds, BrandChannel.name(arabic))
    }
    val historyItems = videos.mapIndexed { i, v -> v.copy(progress = listOf(1f, 0.42f, 0.8f, 0.15f, 1f, 0.6f)[i]) }.toMutableList()

    private fun write(name: String) {
        calls += name
        failNext?.let {
            failNext = null
            throw it
        }
    }

    override suspend fun subscription(channelId: String) = SubscriptionState(channelId, subscribed, if (subscribed) 1_201 else 1_200)
    override suspend fun setSubscribed(channelId: String, subscribed: Boolean): SubscriptionState {
        write("subscribe:$subscribed")
        this.subscribed = subscribed
        bellLevel = if (subscribed) BellLevel.HIGHLIGHTS else null
        return subscription(channelId)
    }
    override suspend fun bell(channelId: String) = bellLevel
    override suspend fun setBell(channelId: String, level: BellLevel) {
        write("bell:${level.apiValue}")
        bellLevel = level
    }
    override suspend fun subscriptions(page: Int) =
        if (subscribed || page > 1) emptyList() else listOf(SubscribedChannel(BrandChannel.CHANNEL_ID, BrandChannel.NAME_EN, null, 1_200))

    override suspend fun reaction(videoId: String, userId: String) =
        VideoReaction(videoId in likedIds, 312L + if (videoId in likedIds) 1 else 0, 18)
    override suspend fun setLiked(videoId: String, liked: Boolean) {
        write("like:$liked")
        if (liked) likedIds += videoId else likedIds -= videoId
    }
    override suspend fun inWatchLater(videoId: String) = videoId in watchLaterIds
    override suspend fun setWatchLater(videoId: String, saved: Boolean) {
        write("watch_later:$saved")
        if (saved) watchLaterIds += videoId else watchLaterIds -= videoId
    }
    override suspend fun playlists(): List<ViewerPlaylist> = playlistsList.toList()
    override suspend fun setInPlaylist(playlistId: String, videoId: String, inPlaylist: Boolean) = write("playlist:$playlistId:$inPlaylist")
    override suspend fun createPlaylist(title: String, visibility: PlaylistVisibility, videoId: String?): ViewerPlaylist {
        write("create:$title:${visibility.apiValue}")
        return ViewerPlaylist("p-new", title, 1, visibility, setOfNotNull(videoId)).also { playlistsList.add(0, it) }
    }
    override suspend fun recordProgress(
        videoId: String,
        positionSeconds: Long,
        durationSeconds: Long
    ) = write("progress:$videoId:$positionSeconds")
    override suspend fun history(cursor: String?) =
        if (cursor ==
            null
        ) {
            LibraryPage(historyItems.take(4), "c2", historyItems.size)
        } else {
            LibraryPage(historyItems.drop(4), null, historyItems.size)
        }
    override suspend fun removeFromHistory(videoId: String) {
        write("history_remove:$videoId")
        historyItems.removeAll { it.id == videoId }
    }
    override suspend fun clearHistory() {
        write("history_clear")
        historyItems.clear()
    }
    override suspend fun historyPaused() = historyPaused
    override suspend fun setHistoryPaused(paused: Boolean) {
        write("history_paused:$paused")
        historyPaused = paused
    }
    override suspend fun liked(cursor: String?) = LibraryPage(videos.filter { it.id in likedIds }, null)
    override suspend fun watchLater(cursor: String?) = LibraryPage(videos.filter { it.id in watchLaterIds }, null)

    override suspend fun comments(videoId: String, sort: CommentSort, cursor: String?) = CommentsPage(emptyList(), null)
    override suspend fun replies(videoId: String, commentId: String, cursor: String?) = CommentsPage(emptyList(), null)
    override suspend fun postComment(videoId: String, text: String, parentId: String?): ViewerComment = error("not in this fake")
    override suspend fun editComment(videoId: String, commentId: String, text: String) = Unit
    override suspend fun deleteComment(videoId: String, commentId: String) = Unit
    override suspend fun setCommentLiked(videoId: String, commentId: String, liked: Boolean) = 0L
    override suspend fun chatPermissions(streamId: String) = ChatPermissions(true, true, false, 0, false)
    override suspend fun sendChat(streamId: String, text: String) = SentChatMessage("m1", text, 0, "", null)
    override suspend fun moderateChat(streamId: String, messageId: String, action: ChatModeration) = Unit
    override suspend fun posts(channelId: String, page: Int) = PostsPage(emptyList(), page, false)
    override suspend fun post(postId: String): CommunityPost = error("not in this fake")
    override suspend fun setPostLiked(channelId: String, postId: String, liked: Boolean) = 0L
    override suspend fun vote(channelId: String, postId: String, optionIds: Set<Int>): Poll? = null
    override suspend fun postComments(
        channelId: String,
        postId: String,
        sort: CommentSort,
        cursor: String?
    ) = CommentsPage(emptyList(), null)
    override suspend fun postReplies(
        channelId: String,
        postId: String,
        commentId: String,
        cursor: String?
    ) = CommentsPage(emptyList(), null)
    override suspend fun postPostComment(
        channelId: String,
        postId: String,
        text: String,
        parentId: String?
    ): ViewerComment = error("not in this fake")
    override suspend fun editPostComment(channelId: String, postId: String, commentId: String, text: String) = Unit
    override suspend fun deletePostComment(channelId: String, postId: String, commentId: String) = Unit
    override suspend fun setPostCommentLiked(channelId: String, postId: String, commentId: String, liked: Boolean) = 0L
    override suspend fun report(
        target: ReportTarget,
        id: String,
        reason: ReportReason,
        details: String?
    ) = write("report:${target.apiValue}:$id")
    override suspend fun profile() = ViewerProfile("u1", "Salma", null, null, null, null, null, null)
    override suspend fun updateProfile(edit: ProfileEdit) = profile()
    override suspend fun uploadAvatar(image: AvatarImage) = profile()
    override suspend fun exportData() = "{}"
    override suspend fun eraseData(resumeToken: String?) = ErasePass(true, null)
}
