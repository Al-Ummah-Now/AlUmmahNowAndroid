package net.alummahnow.fixtures

import java.time.LocalDate
import java.time.ZoneOffset
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.core.bridge.viewer.AvatarImage
import net.alummahnow.core.bridge.viewer.BellLevel
import net.alummahnow.core.bridge.viewer.ChatModeration
import net.alummahnow.core.bridge.viewer.ChatPermissions
import net.alummahnow.core.bridge.viewer.CommentAuthor
import net.alummahnow.core.bridge.viewer.CommentSettings
import net.alummahnow.core.bridge.viewer.CommentSort
import net.alummahnow.core.bridge.viewer.CommentsPage
import net.alummahnow.core.bridge.viewer.CommunityPost
import net.alummahnow.core.bridge.viewer.ErasePass
import net.alummahnow.core.bridge.viewer.LibraryPage
import net.alummahnow.core.bridge.viewer.LibraryVideo
import net.alummahnow.core.bridge.viewer.LocalText
import net.alummahnow.core.bridge.viewer.PlaylistVisibility
import net.alummahnow.core.bridge.viewer.Poll
import net.alummahnow.core.bridge.viewer.PollOption
import net.alummahnow.core.bridge.viewer.PostType
import net.alummahnow.core.bridge.viewer.PostsPage
import net.alummahnow.core.bridge.viewer.ProfileEdit
import net.alummahnow.core.bridge.viewer.ProfileImage
import net.alummahnow.core.bridge.viewer.RemovedSubscription
import net.alummahnow.core.bridge.viewer.ReportReason
import net.alummahnow.core.bridge.viewer.ReportTarget
import net.alummahnow.core.bridge.viewer.SavedCommentEdit
import net.alummahnow.core.bridge.viewer.SentChatMessage
import net.alummahnow.core.bridge.viewer.SubscribedChannel
import net.alummahnow.core.bridge.viewer.SubscriptionChange
import net.alummahnow.core.bridge.viewer.SubscriptionChanges
import net.alummahnow.core.bridge.viewer.SubscriptionCounts
import net.alummahnow.core.bridge.viewer.SubscriptionFilter
import net.alummahnow.core.bridge.viewer.SubscriptionListPage
import net.alummahnow.core.bridge.viewer.SubscriptionQuery
import net.alummahnow.core.bridge.viewer.SubscriptionRowPage
import net.alummahnow.core.bridge.viewer.SubscriptionState
import net.alummahnow.core.bridge.viewer.VideoReaction
import net.alummahnow.core.bridge.viewer.ViewerComment
import net.alummahnow.core.bridge.viewer.ViewerCreatorNavigation
import net.alummahnow.core.bridge.viewer.ViewerPlaylist
import net.alummahnow.core.bridge.viewer.ViewerProfile
import net.alummahnow.core.bridge.viewer.ViewerRejected
import net.alummahnow.core.bridge.viewer.ViewerRepository

/**
 * An in-memory [ViewerRepository] over the brand channel's videos, for view model tests and screenshot frames. Every
 * call is recorded in [calls]; [failNext] makes the next write throw it.
 */
@Suppress("TooManyFunctions")
internal class FakeViewerRepository(private val arabic: Boolean = false) : ViewerRepository {
    val calls = mutableListOf<String>()
    var failNext: Throwable? = null
    var subscribed = false
    var bellLevel: BellLevel? = null
    val likedIds = mutableSetOf<String>()
    val watchLaterIds = mutableSetOf(BrandChannel.fiqh.id, BrandChannel.khutbah.id)
    var historyPaused = false

    // Each playlist's size and cover come from its members, as the API's counter and derived cover do.
    private val playlistMembers = mutableMapOf<String, List<BrandChannel.ChannelVideo>>()
    val playlistsList = mutableListOf(
        playlist(
            "p1",
            if (arabic) "للمشاهدة في الجمعة" else "For Friday",
            PlaylistVisibility.PUBLIC,
            BrandChannel.khutbah,
            BrandChannel.kahf
        ),
        playlist("p2", if (arabic) "تلاوات" else "Recitations", PlaylistVisibility.PRIVATE, BrandChannel.kahf)
    )

    private fun playlist(
        id: String,
        title: String,
        visibility: PlaylistVisibility,
        vararg members: BrandChannel.ChannelVideo
    ): ViewerPlaylist {
        playlistMembers[id] = members.toList()
        return ViewerPlaylist(
            id,
            title,
            members.size,
            visibility,
            members.map {
                it.id
            }.toSet(),
            thumbnailUrl = members.first().thumbnailUrl
        )
    }

    override suspend fun personalPlaylistVideos(id: String) =
        VideoFeedPage(playlistMembers[id].orEmpty().map { BrandChannel.summary(it, arabic) })
    private val videos = BrandChannel.published.map { v ->
        LibraryVideo(
            v.id,
            if (arabic) v.ar else v.en,
            v.thumbnailUrl,
            v.seconds,
            BrandChannel.name(arabic),
            views = v.views,
            publishedAt = v.createdAt
        )
    }

    /** As the API answers: a history entry carries how far they got, and neither views nor a date. */
    val historyItems = videos.mapIndexed { i, v ->
        v.copy(progress = listOf(1f, 0.42f, 0.8f, 0.15f, 1f, 0.6f)[i], views = null, publishedAt = null)
    }.toMutableList()

    var commentSettings = CommentSettings.ON

    /** Channels the signed-in account manages (none by default, so the Studio entry stays hidden). */
    var ownChannels: Set<String> = emptySet()
    override suspend fun creatorNavigation() = ViewerCreatorNavigation(channelIds = ownChannels)
    private val me = CommentAuthor("u-salma", null, if (arabic) "سلمى حداد" else "Salma Haddad", null, null)
    var commentAuthor: CommentAuthor = me
    override val actingChannelId get() = commentAuthor.channelId
    private val yusuf = CommentAuthor("u-yusuf", null, if (arabic) "يوسف" else "Yusuf", null, null)
    private val maryam = CommentAuthor("u-maryam", null, if (arabic) "مريم" else "Maryam", null, null)
    private val channel = CommentAuthor("u-brand", BrandChannel.CHANNEL_ID, BrandChannel.name(arabic), null, null)
    val commentsList = mutableListOf(
        comment(
            "c1",
            channel,
            if (arabic) {
                "جزاكم الله خيرًا على المتابعة، الحلقة التالية يوم الجمعة."
            } else {
                "Thank you for watching. The next one is on Friday."
            },
            9,
            48,
            replies = 1,
            pinned = true
        ),
        comment(
            "c2",
            yusuf,
            if (arabic) "تلاوة جميلة، بارك الله فيكم." else "A beautiful recitation, may Allah bless you.",
            11,
            21,
            replies = 2,
            hearted = true
        ),
        comment("c3", me, if (arabic) "هل من رابط للنص المكتوب؟" else "Is there a link to the written text?", 12, 3),
        comment("c4", maryam, if (arabic) "شاركتها مع عائلتي." else "I shared it with my family.", 13, 0),
        comment("r1", me, if (arabic) "ننتظرها بإذن الله." else "Looking forward to it.", 10, 2, parent = "c1"),
        comment("r2", maryam, if (arabic) "آمين." else "Ameen.", 12, 1, parent = "c2"),
        comment("r3", channel, if (arabic) "وفيكم بارك الله." else "And you, thank you.", 12, 4, parent = "c2")
    )

    private fun comment(
        id: String,
        author: CommentAuthor,
        text: String,
        day: Int,
        likes: Long,
        replies: Int = 0,
        pinned: Boolean = false,
        hearted: Boolean = false,
        parent: String? = null
    ) = ViewerComment(id, text, author, day(day), likes, replies, false, false, pinned, false, hearted, parent)

    private fun day(n: Int): Long = LocalDate.of(2026, 12, n).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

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

    /** The account's subscriptions, in the order the server gives them. */
    var subscribedChannels = listOf(SubscribedChannel(BrandChannel.CHANNEL_ID, BrandChannel.name(arabic), null, 1_200))

    /** The pages of subscriptions asked for, and the channels opened: apart from [calls], which are what the account does. */
    val reads = mutableListOf<String>()
    val visits = mutableListOf<String>()

    /** Every read of subscriptions fails with it while it is set. */
    var failReads: Throwable? = null
    private var removedAt = 0
    private var removedChannel: SubscribedChannel? = null

    private fun read(name: String) {
        reads += name
        failReads?.let { throw it }
    }

    override suspend fun subscriptionRow(page: Int): SubscriptionRowPage {
        read("row:$page")
        return SubscriptionRowPage(
            subscribedChannels.drop((page - 1) * ROW_PAGE).take(ROW_PAGE),
            subscribedChannels.size,
            page * ROW_PAGE < subscribedChannels.size
        )
    }

    override suspend fun subscribedChannels(query: SubscriptionQuery, language: String, page: Int): SubscriptionListPage {
        read("channels:${query.search}:${query.filter.apiValue}:${query.sort.apiValue}:$page")
        val match = subscribedChannels.filter {
            query.search.lowercase() in it.label(language).lowercase() &&
                when (query.filter) {
                    SubscriptionFilter.ALL -> true
                    SubscriptionFilter.NEW -> it.hasNew
                    SubscriptionFilter.LIVE -> it.isLive
                }
        }
        return SubscriptionListPage(
            match.drop((page - 1) * LIST_PAGE).take(LIST_PAGE),
            match.size,
            SubscriptionCounts(subscribedChannels.size, subscribedChannels.count { it.hasNew }, subscribedChannels.count { it.isLive }),
            page * LIST_PAGE < match.size
        )
    }

    override suspend fun unsubscribeEverywhere(channelId: String): RemovedSubscription {
        write("unsubscribe:$channelId")
        removedAt = subscribedChannels.indexOfFirst { it.id == channelId }
        removedChannel = subscribedChannels.getOrNull(removedAt)
        subscribedChannels = subscribedChannels.filterNot { it.id == channelId }
        SubscriptionChanges.tell(SubscriptionChange.Unsubscribed(channelId))
        return RemovedSubscription(listOf(RemovedSubscription.ME), BellLevel.ALL)
    }

    override suspend fun resubscribe(channelId: String, removed: RemovedSubscription) {
        write("resubscribe:$channelId:${removed.bell?.apiValue}")
        removedChannel?.let { subscribedChannels = subscribedChannels.toMutableList().apply { add(removedAt, it) } }
        SubscriptionChanges.tell(SubscriptionChange.Subscribed(channelId))
    }

    override suspend fun visitChannel(channelId: String) {
        SubscriptionChanges.tell(SubscriptionChange.Visited(channelId))
        visits += channelId
    }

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
    override suspend fun liked(cursor: String?) = videos.filter { it.id in likedIds }.let { LibraryPage(it, null, it.size) }
    override suspend fun watchLater(cursor: String?) = videos.filter { it.id in watchLaterIds }.let { LibraryPage(it, null, it.size) }

    override suspend fun comments(videoId: String, sort: CommentSort, cursor: String?): CommentsPage {
        val top = commentsList.filter { it.parentId == null }
        val sorted = if (sort == CommentSort.NEWEST) top.sortedByDescending { it.createdAtMs } else top
        return CommentsPage(sorted, null, top.size, commentSettings)
    }
    override suspend fun replies(videoId: String, commentId: String, cursor: String?) =
        CommentsPage(commentsList.filter { it.parentId == commentId }, null)
    override suspend fun postComment(videoId: String, text: String, parentId: String?): ViewerComment {
        write("comment:${parentId.orEmpty()}:$text")
        val comment = ViewerComment(
            id = "c${commentsList.size + 1}",
            text = text,
            author = commentAuthor,
            createdAtMs = day(14),
            likesCount = 0,
            repliesCount = 0,
            isLiked = false,
            isEdited = false,
            isPinned = false,
            isHeld = commentSettings == CommentSettings.HELD,
            parentId = parentId
        )
        commentsList += comment
        return comment
    }
    override suspend fun editComment(videoId: String, commentId: String, text: String): SavedCommentEdit {
        write("comment_edit:$commentId:$text")
        // Where comments wait, so does a new text for one that is already public.
        commentsList.replaceAll {
            val waits = commentSettings == CommentSettings.HELD && !it.isHeld
            if (it.id == commentId) it.copy(text = text, isEdited = true, isEditHeld = waits) else it
        }
        return SavedCommentEdit(text, commentsList.firstOrNull { it.id == commentId }?.isEditHeld == true)
    }
    override suspend fun approveComment(videoId: String, commentId: String, textVersion: String?) {
        write("comment_approve:$commentId:$textVersion")
        val i = commentsList.indexOfFirst { it.id == commentId }
        if (i < 0) return
        // The server approves only the text the owner read.
        if (commentsList[i].textVersion != textVersion) throw ViewerRejected(ViewerRejected.TEXT_CHANGED, 409)
        commentsList[i] = commentsList[i].copy(isHeld = false, textVersion = null)
    }

    /** What [videoDownload] answers; null fails as the server's `downloads_disabled`. */
    var downloadLink: net.alummahnow.core.bridge.viewer.VideoDownloadLink? =
        net.alummahnow.core.bridge.viewer.VideoDownloadLink("https://cdn.example/dl/v1/r1/video.mp4", 1_000L)

    override suspend fun videoDownload(videoId: String): net.alummahnow.core.bridge.viewer.VideoDownloadLink {
        write("download:$videoId")
        return downloadLink ?: throw net.alummahnow.core.bridge.viewer.ViewerRejected("downloads_disabled", 403)
    }

    override suspend fun deleteComment(videoId: String, commentId: String) {
        write("comment_delete:$commentId")
        commentsList.removeAll { it.id == commentId || it.parentId == commentId }
    }
    override suspend fun setCommentLiked(videoId: String, commentId: String, liked: Boolean): Long {
        write("comment_like:$commentId:$liked")
        val before = commentsList.first { it.id == commentId }
        val count = (before.likesCount + if (liked) 1 else -1).coerceAtLeast(0)
        commentsList.replaceAll { if (it.id == commentId) it.copy(isLiked = liked, likesCount = count) else it }
        return count
    }
    var chatPermissions = ChatPermissions(enabled = true, canPost = true, canModerate = false, slowModeSeconds = 0, subscribersOnly = false)
    override suspend fun chatPermissions(streamId: String) = chatPermissions
    override suspend fun sendChat(streamId: String, text: String): SentChatMessage {
        write("chat:$text")
        return SentChatMessage("sent-${calls.size}", text, 0, me.displayName, me.userId)
    }
    override suspend fun moderateChat(streamId: String, messageId: String, action: ChatModeration) =
        write("moderate:$messageId:${action.apiValue}")
    val postsById = mutableMapOf(
        "post-poll" to CommunityPost(
            id = "post-poll",
            channelId = BrandChannel.CHANNEL_ID,
            channelName = BrandChannel.name(arabic),
            channelAvatar = null,
            type = PostType.POLL,
            text = if (arabic) "ما الذي تودّون مشاهدته الأسبوع القادم؟" else "What would you like to watch next week?",
            imageUrls = emptyList(),
            videoId = null,
            poll = Poll(
                question = "",
                options = listOf(
                    PollOption("option-1", if (arabic) "تلاوة كاملة" else "A full recitation", 120, null),
                    PollOption("option-2", if (arabic) "خطبة الجمعة" else "The Friday khutbah", 64, null),
                    PollOption("option-3", if (arabic) "بث مباشر للأسئلة" else "A live Q&A", 46, null)
                ),
                totalVotes = 230,
                multipleChoice = false,
                showResults = true,
                endsAtMs = null,
                myVotes = emptySet()
            ),
            likes = 87,
            comments = 4,
            createdAtMs = day(13),
            pinned = true,
            commentsEnabled = true,
            likedByMe = false
        ),
        "post-image" to CommunityPost(
            id = "post-image",
            channelId = BrandChannel.CHANNEL_ID,
            channelName = BrandChannel.name(arabic),
            channelAvatar = null,
            type = PostType.IMAGE,
            text = if (arabic) {
                "تلاوة سورة الكهف متاحة الآن، شاهدوها وشاركوها."
            } else {
                "The Surat Al-Kahf recitation is up. Watch and share it."
            },
            imageUrls = listOf(BrandChannel.kahf.thumbnailUrl),
            videoId = BrandChannel.kahf.id,
            poll = null,
            likes = 1_240,
            comments = 4,
            createdAtMs = day(12),
            pinned = false,
            commentsEnabled = true,
            likedByMe = true
        )
    )

    override suspend fun posts(channelId: String, page: Int) = PostsPage(postsById.values.toList(), page, false)
    override suspend fun createTextPost(content: String): String {
        write("post_create:$content")
        val id = java.util.UUID.randomUUID().toString()
        postsById[id] = postsById.values.first().copy(id = id, channelId = requireNotNull(actingChannelId), text = content)
        return id
    }
    override suspend fun updatePostContent(postId: String, content: String) {
        postsById[postId] = postsById.getValue(postId).copy(text = content)
    }
    override suspend fun deletePost(postId: String) {
        postsById.remove(postId)
    }

    override suspend fun post(postId: String): CommunityPost = postsById[postId] ?: throw CoreError.NotFound(postId)
    override suspend fun setPostLiked(channelId: String, postId: String, liked: Boolean): Long {
        write("post_like:$postId:$liked")
        val p = postsById.getValue(postId)
        val count = (p.likes + if (liked) 1 else -1).coerceAtLeast(0)
        postsById[postId] = p.copy(likedByMe = liked, likes = count)
        return count
    }
    override suspend fun vote(channelId: String, postId: String, optionIds: Set<String>): Poll? {
        write("vote:$postId:${optionIds.sorted().joinToString(",")}")
        val poll = postsById.getValue(postId).poll ?: return null
        val options = poll.options.map { if (it.id in optionIds) it.copy(votes = it.votes + 1) else it }
        return poll.copy(options = options, totalVotes = poll.totalVotes + 1, myVotes = optionIds)
    }
    override suspend fun postComments(channelId: String, postId: String, sort: CommentSort, cursor: String?) =
        comments(postId, sort, cursor)
    override suspend fun postReplies(channelId: String, postId: String, commentId: String, cursor: String?) =
        replies(postId, commentId, cursor)
    override suspend fun postPostComment(channelId: String, postId: String, text: String, parentId: String?) =
        postComment(postId, text, parentId)
    override suspend fun editPostComment(channelId: String, postId: String, commentId: String, text: String) =
        editComment(postId, commentId, text)
    override suspend fun deletePostComment(channelId: String, postId: String, commentId: String) = deleteComment(postId, commentId)
    override suspend fun setPostCommentLiked(channelId: String, postId: String, commentId: String, liked: Boolean) =
        setCommentLiked(postId, commentId, liked)
    override suspend fun report(
        target: ReportTarget,
        id: String,
        reason: ReportReason,
        details: String?
    ) = write("report:${target.apiValue}:$id")
    var profileState = ViewerProfile(
        id = "u-salma",
        displayName = me.displayName,
        firstName = "Salma",
        lastName = "Haddad",
        handle = "salma",
        bio = "Recitations and khutbahs I come back to.",
        avatarUrl = null,
        email = "salma@example.com",
        coverUrl = BrandChannel.kahf.thumbnailUrl,
        timezone = "Asia/Amman",
        displayNameText = LocalText(""),
        firstNameText = LocalText("Salma", "سلمى"),
        lastNameText = LocalText("Haddad", "حداد"),
        bioText = LocalText("Recitations and khutbahs I come back to.", "تلاوات وخطب أعود إليها.")
    )

    /** How many erase passes the fake needs before it is complete. */
    var erasePasses = 1

    override suspend fun profile(): ViewerProfile {
        failNext?.let {
            failNext = null
            throw it
        }
        return profileState
    }
    override suspend fun updateProfile(edit: ProfileEdit): ViewerProfile {
        write("profile:${edit.firstName.en}/${edit.firstName.ar}:${edit.bio.primary}:${edit.timezone}")
        profileState = profileState.copy(
            firstNameText = edit.firstName,
            lastNameText = edit.lastName,
            displayNameText = edit.displayName,
            bioText = edit.bio,
            timezone = edit.timezone
        )
        return profileState
    }
    override suspend fun uploadImage(kind: ProfileImage, image: AvatarImage): ViewerProfile {
        write("upload:${kind.name.lowercase()}:${image.mimeType}")
        val url = "https://images.example.test/${kind.name.lowercase()}.jpg"
        profileState = if (kind == ProfileImage.AVATAR) profileState.copy(avatarUrl = url) else profileState.copy(coverUrl = url)
        return profileState
    }
    override suspend fun removeImage(kind: ProfileImage): ViewerProfile {
        write("remove:${kind.name.lowercase()}")
        profileState = if (kind == ProfileImage.AVATAR) profileState.copy(avatarUrl = null) else profileState.copy(coverUrl = null)
        return profileState
    }
    override suspend fun exportData(): String {
        write("export")
        return """{"profile":{"id":"u-salma"}}"""
    }
    override suspend fun eraseData(resumeToken: String?): ErasePass {
        write("erase:${resumeToken.orEmpty()}")
        erasePasses--
        return if (erasePasses <= 0) ErasePass(true, null) else ErasePass(false, "r$erasePasses")
    }

    private companion object {
        // As the server's pages
        const val ROW_PAGE = 30
        const val LIST_PAGE = 24
    }
}
