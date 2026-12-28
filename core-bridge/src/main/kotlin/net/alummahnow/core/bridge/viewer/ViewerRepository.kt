package net.alummahnow.core.bridge.viewer

import net.alummahnow.core.bridge.model.VideoFeedPage

/**
 * Everything a signed-in viewer does (likes, subscriptions, playlists, history, comments, live chat, posts, reports,
 * profile, privacy), as the videos API serves it to the web. Every call needs a signed-in account
 * ([net.alummahnow.core.bridge.CoreError.NotSignedIn] otherwise); a refusal the server explains is [ViewerRejected].
 */
@Suppress("TooManyFunctions") // One facade per signed-in surface, as the web's lib/api.
interface ViewerRepository {
    val actingChannelId: String? get() = null

    // Subscriptions
    suspend fun subscription(channelId: String): SubscriptionState
    suspend fun setSubscribed(channelId: String, subscribed: Boolean): SubscriptionState
    suspend fun bell(channelId: String): BellLevel?
    suspend fun setBell(channelId: String, level: BellLevel)
    suspend fun creatorNavigation(): ViewerCreatorNavigation = ViewerCreatorNavigation()

    suspend fun subscriptionFeed(cursor: String?): VideoFeedPage = VideoFeedPage(emptyList())

    /** The row on Subscriptions: live first, then new, then the newest video. Pages from 1. */
    suspend fun subscriptionRow(page: Int): SubscriptionRowPage

    /** All subscriptions, searched, filtered and sorted by the server ([language] is the one names sort in). Pages from 1. */
    suspend fun subscribedChannels(query: SubscriptionQuery, language: String, page: Int): SubscriptionListPage

    /** Removes every subscription of the account to the channel, as itself and as its channels. */
    suspend fun unsubscribeEverywhere(channelId: String): RemovedSubscription

    /** Undo of [unsubscribeEverywhere]. Every step can be repeated, so a failed one can be tried again. */
    suspend fun resubscribe(channelId: String, removed: RemovedSubscription)

    /** The account opened a channel's page: its videos so far are not new any more. */
    suspend fun visitChannel(channelId: String)

    // Likes and saving
    suspend fun reaction(videoId: String, userId: String): VideoReaction
    suspend fun setLiked(videoId: String, liked: Boolean)
    suspend fun inWatchLater(videoId: String): Boolean
    suspend fun setWatchLater(videoId: String, saved: Boolean)
    suspend fun personalPlaylistVideos(id: String): VideoFeedPage = VideoFeedPage(emptyList())

    suspend fun playlists(): List<ViewerPlaylist>
    suspend fun setInPlaylist(playlistId: String, videoId: String, inPlaylist: Boolean)
    suspend fun createPlaylist(title: String, visibility: PlaylistVisibility, videoId: String?): ViewerPlaylist

    // History and library
    suspend fun recordProgress(videoId: String, positionSeconds: Long, durationSeconds: Long)

    /** Where the account stopped in [videoId] (`GET /api/watch-history/{id}/progress`), or null when never watched. */
    suspend fun savedProgress(videoId: String): SavedProgress? = null

    /** The account's Autoplay next switch (`GET /api/profile/playback`), or null when it can't be read. */
    suspend fun autoplayNext(): Boolean? = null

    suspend fun setAutoplayNext(on: Boolean) = Unit
    suspend fun history(cursor: String?): LibraryPage
    suspend fun removeFromHistory(videoId: String)
    suspend fun clearHistory()
    suspend fun historyPaused(): Boolean
    suspend fun setHistoryPaused(paused: Boolean)
    suspend fun liked(cursor: String?): LibraryPage
    suspend fun watchLater(cursor: String?): LibraryPage

    // Video comments
    suspend fun comments(videoId: String, sort: CommentSort, cursor: String?): CommentsPage
    suspend fun replies(videoId: String, commentId: String, cursor: String?): CommentsPage
    suspend fun postComment(videoId: String, text: String, parentId: String?): ViewerComment
    suspend fun editComment(videoId: String, commentId: String, text: String): SavedCommentEdit
    suspend fun deleteComment(videoId: String, commentId: String)
    suspend fun setCommentLiked(videoId: String, commentId: String, liked: Boolean): Long

    /**
     * The video's owner lets a held comment show (`POST /api/videos/{id}/comments/{cid}/approve`). [textVersion] names
     * the text they read; when the writer changed it since, the server approves nothing ([ViewerRejected.TEXT_CHANGED]).
     */
    suspend fun approveComment(videoId: String, commentId: String, textVersion: String?): Unit =
        throw UnsupportedOperationException("approveComment")

    /**
     * A plain-file download of [videoId] (`POST /api/v1/videos/{id}/downloads` with `disposition: attachment`, as the
     * website's Download button): the `/dl/…mp4` address to save. Needs the `offlineDownloads` switch.
     */
    suspend fun videoDownload(videoId: String): VideoDownloadLink = throw UnsupportedOperationException("videoDownload")

    // Live chat
    suspend fun chatPermissions(streamId: String): ChatPermissions
    suspend fun sendChat(streamId: String, text: String): SentChatMessage
    suspend fun moderateChat(streamId: String, messageId: String, action: ChatModeration)

    // Community posts
    suspend fun posts(channelId: String, page: Int): PostsPage
    suspend fun createTextPost(content: String): String
    suspend fun updatePostContent(postId: String, content: String)
    suspend fun deletePost(postId: String)

    suspend fun post(postId: String): CommunityPost
    suspend fun setPostLiked(channelId: String, postId: String, liked: Boolean): Long
    suspend fun vote(channelId: String, postId: String, optionIds: Set<String>): Poll?
    suspend fun postComments(channelId: String, postId: String, sort: CommentSort, cursor: String?): CommentsPage
    suspend fun postReplies(channelId: String, postId: String, commentId: String, cursor: String?): CommentsPage
    suspend fun postPostComment(channelId: String, postId: String, text: String, parentId: String?): ViewerComment
    suspend fun editPostComment(channelId: String, postId: String, commentId: String, text: String): SavedCommentEdit
    suspend fun deletePostComment(channelId: String, postId: String, commentId: String)
    suspend fun setPostCommentLiked(channelId: String, postId: String, commentId: String, liked: Boolean): Long

    // Reports
    suspend fun report(target: ReportTarget, id: String, reason: ReportReason, details: String?)

    // Profile and privacy
    suspend fun profile(): ViewerProfile
    suspend fun updateProfile(edit: ProfileEdit): ViewerProfile
    suspend fun uploadImage(kind: ProfileImage, image: AvatarImage): ViewerProfile

    /** Removes the avatar or the cover (`PUT /api/profile` with an empty URL, as the web does). */
    suspend fun removeImage(kind: ProfileImage): ViewerProfile

    /** `GET /api/privacy/export`, following resume tokens: the account's data as JSON text. */
    suspend fun exportData(): String

    /** One pass of `DELETE /api/privacy/data` (erase the Videos data, keep the account). */
    suspend fun eraseData(resumeToken: String?): ErasePass
}
