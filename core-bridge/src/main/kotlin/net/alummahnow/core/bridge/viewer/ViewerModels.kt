package net.alummahnow.core.bridge.viewer

import net.alummahnow.core.bridge.model.CreditedChannel
import net.alummahnow.core.bridge.model.VideoCollaborator
import net.alummahnow.core.bridge.model.VideoCredit

/**
 * What a signed-in viewer does on the site (apps/web on origin/main, 2026-12-15), as the videos API answers it.
 * Every model here is a plain value: the UI never sees JSON.
 */

/** A refusal the server explained: its `code` (`comments_disabled`, `live_chat_slow_mode` …) and when to try again. */
class ViewerRejected(val code: String, val status: Int, val retryAfterMs: Long? = null) : Exception("rejected: $code ($status)") {
    companion object {
        const val RATE_LIMITED = "rate_limited"
        const val COMMENTS_DISABLED = "comments_disabled"
        const val WATCH_LATER_FULL = "watch_later_full"
        const val NOT_SUBSCRIBED = "not_subscribed"
        const val VIDEOS_BANNED = "videos_banned"
        const val FEATURE_OFF = "feature_off"
        const val ALREADY_REPORTED = "already_reported"
        const val CHAT_SLOW_MODE = "live_chat_slow_mode"
        const val CHAT_DUPLICATE = "live_chat_duplicate"
        const val CHAT_TOO_LONG = "live_chat_too_long"
        const val CHAT_EMPTY = "live_chat_empty"
        const val CHAT_LINK = "live_chat_link"
        const val CHAT_BLOCKED_WORD = "live_chat_blocked_word"
        const val CHAT_SUBSCRIBERS_ONLY = "live_chat_subscribers_only"
        const val CHAT_CANNOT_BLOCK = "live_chat_cannot_block"
        const val FORBIDDEN = "forbidden"
        const val INVALID = "invalid"

        /** The writer changed the comment since it was read: nothing was approved. */
        const val TEXT_CHANGED = "text_changed"
    }
}

// --- Channels and subscriptions ---

data class SubscriptionState(val channelId: String, val subscribed: Boolean, val subscriberCount: Long)

/** The bell on a subscribed channel (`ChannelBellMenu`). */
enum class BellLevel(val apiValue: String) {
    ALL("all"),
    HIGHLIGHTS("highlights"),
    NONE("none");

    companion object {
        fun from(value: String?): BellLevel? = entries.firstOrNull { it.apiValue == value }
    }
}

// --- Video reactions and saving ---

/** A saved watch position, in seconds; [completed] once the server counts the video as watched. */
data class SavedProgress(val positionSeconds: Double, val durationSeconds: Double, val completed: Boolean)

/** [liked] is for the signed-in account (the web reads it from the video's `likes`). Dislikes are off on the server. */
data class VideoReaction(
    val liked: Boolean,
    val likesCount: Long,
    val commentsCount: Long = 0,
    val commentSettings: CommentSettings = CommentSettings.ON
)

/**
 * A playlist in the save picker and Manage playlists: personal (no channel) or one of a channel the account manages.
 * [thumbnailUrl] is its cover, as the website picks it: the custom thumbnail, else the API's derived cover.
 */
data class ViewerPlaylist(
    val id: String,
    val title: String,
    val videosCount: Int,
    val visibility: PlaylistVisibility,
    val videoIds: Set<String>,
    val channelId: String? = null,
    val thumbnailUrl: String? = null
)

enum class PlaylistVisibility(val apiValue: String) {
    PUBLIC("public"),
    UNLISTED("unlisted"),
    PRIVATE("private");

    companion object {
        fun from(value: String?, isPublic: Boolean?): PlaylistVisibility =
            entries.firstOrNull { it.apiValue == value } ?: if (isPublic == true) PUBLIC else PRIVATE
    }
}

/** A video in a signed-in list (history, liked, watch later). */
data class LibraryVideo(
    val id: String,
    val title: String,
    val thumbnailUrl: String?,
    val durationSeconds: Long?,
    val channelName: String?,
    /** History only: how far they got, 0..1. */
    val progress: Float? = null,
    val atMs: Long? = null,
    /** Liked and Watch later only (a history entry carries neither): lifetime views, and when it was published. */
    val views: Long? = null,
    val publishedAt: String? = null,
    val channelId: String? = null,
    val channelAvatarUrl: String? = null,
    /** The other channels credited on the video, in the owner's order. */
    val collaborators: List<VideoCollaborator> = emptyList()
) {
    /** The channels named on the video, or null for one channel. */
    fun credit(language: String): VideoCredit? =
        VideoCredit.of(CreditedChannel(channelId, channelName.orEmpty(), null, channelAvatarUrl), collaborators, language)
}

data class LibraryPage(val items: List<LibraryVideo>, val nextCursor: String?, val total: Int? = null)

// --- Comments (video and post) ---

enum class CommentSettings(val apiValue: String) {
    ON("on"),
    HELD("held"),
    OFF("off");

    companion object {
        fun from(value: String?) = entries.firstOrNull { it.apiValue == value } ?: ON
    }
}

enum class CommentSort(val apiValue: String) {
    TOP("top"),
    NEWEST("newest")
}

data class CommentAuthor(val userId: String?, val channelId: String?, val displayName: String, val avatarUrl: String?, val handle: String?)

/** A comment written as the video's own channel, or as a channel credited on it (API `authorRole`). */
enum class CommentAuthorRole(val apiValue: String) {
    CREATOR("creator"),
    COLLABORATOR("collaborator");

    companion object {
        fun from(value: String?) = entries.firstOrNull { it.apiValue == value }
    }
}

data class ViewerComment(
    val id: String,
    val text: String,
    val author: CommentAuthor,
    val createdAtMs: Long,
    val likesCount: Long,
    val repliesCount: Int,
    val isLiked: Boolean,
    val isEdited: Boolean,
    val isPinned: Boolean,
    val isHeld: Boolean,
    val isHearted: Boolean = false,
    val parentId: String? = null,
    /** The writer changed a public comment and the new [text] waits for the channel; everyone else sees the earlier one. */
    val isEditHeld: Boolean = false,
    /** Names the waiting [text], for who may approve it: an approval counts only for the text it was given for. */
    val textVersion: String? = null,
    /** The writer is one of the video's channels; null for everyone else. */
    val authorRole: CommentAuthorRole? = null
) {
    /** A text of it waits for the channel. */
    val isWaiting: Boolean get() = isHeld || isEditHeld

    /** True when the signed-in account (or its acting channel) wrote it: edit and delete are offered. */
    fun isMine(userId: String?, channelId: String? = null): Boolean =
        userId != null &&
            author.userId == userId &&
            (channelId == null || author.channelId == channelId)

    /** The viewer's own, as on the website: no Report or Block. Also a comment a channel the viewer manages wrote. */
    fun isOwn(owner: ViewerOwnership): Boolean = owner.wrote(author.userId, author.channelId)
}

/** What an edit left, as the server saved it. */
data class SavedCommentEdit(val text: String, val isEditHeld: Boolean = false)

/**
 * Who "own" content belongs to for the signed-in viewer: the account itself and every channel it manages, whichever
 * identity it acts as now. Own content never offers Report or Block (the website's rule).
 */
data class ViewerOwnership(val userId: String?, val channelIds: Set<String> = emptySet()) {
    /** Written by the account, or by a channel it manages. */
    fun wrote(authorUserId: String?, authorChannelId: String?): Boolean =
        userId != null && ((authorUserId != null && authorUserId == userId) || ownsChannel(authorChannelId))

    /** A channel the account owns or holds a role on. */
    fun ownsChannel(channelId: String?): Boolean = userId != null && !channelId.isNullOrBlank() && channelId in channelIds

    companion object {
        val NONE = ViewerOwnership(null)
    }
}

data class CommentsPage(
    val comments: List<ViewerComment>,
    val nextCursor: String?,
    val total: Int? = null,
    val settings: CommentSettings = CommentSettings.ON
)

// --- Live chat ---

data class ChatPermissions(
    val enabled: Boolean,
    val canPost: Boolean,
    val canModerate: Boolean,
    val slowModeSeconds: Int,
    val subscribersOnly: Boolean
) {
    /** The gap the server enforces between one person's messages: 2 s, slow mode if longer, 1 s for moderators. */
    val minGapMs: Long get() = when {
        canModerate -> MODERATOR_GAP_MS
        else -> maxOf(DEFAULT_GAP_MS, slowModeSeconds * MS_PER_S)
    }

    companion object {
        const val MAX_LENGTH = 500
        private const val DEFAULT_GAP_MS = 2_000L
        private const val MODERATOR_GAP_MS = 1_000L
        private const val MS_PER_S = 1_000L
    }
}

enum class ChatModeration(val apiValue: String) {
    REMOVE("remove"),
    RESTORE("restore"),
    PIN("pin"),
    UNPIN("unpin"),
    BLOCK_AUTHOR("block_author")
}

data class SentChatMessage(val id: String, val text: String, val offsetMs: Long, val authorName: String, val userId: String?)

// --- Community posts ---

enum class PostType { TEXT, IMAGE, POLL, QUIZ, VIDEO, GIF, ARTICLE, CARDS, LINK, OTHER }

data class PollOption(val id: String, val text: String, val votes: Long, val percentage: Double?)

data class Poll(
    val question: String,
    val options: List<PollOption>,
    val totalVotes: Long,
    val multipleChoice: Boolean,
    val showResults: Boolean,
    val endsAtMs: Long?,
    val myVotes: Set<String>
)

data class CommunityPost(
    val id: String,
    val channelId: String,
    val channelName: String,
    val channelAvatar: String?,
    val type: PostType,
    val text: String,
    val imageUrls: List<String>,
    val videoId: String?,
    val poll: Poll?,
    val likes: Long,
    val comments: Long,
    val createdAtMs: Long,
    val pinned: Boolean,
    val commentsEnabled: Boolean,
    val likedByMe: Boolean
)

data class PostsPage(val posts: List<CommunityPost>, val page: Int, val hasNext: Boolean)

// --- Downloads ---

/** Where to save a video's plain MP4 ([url], served as an attachment) and its size when the server knows it. */
data class VideoDownloadLink(val url: String, val bytes: Long?)

// --- Reports ---

enum class ReportTarget(val apiValue: String) {
    VIDEO("video"),
    COMMENT("comment"),
    CHANNEL("channel"),
    LIVE_STREAM("livestream"),
    LIVE_CHAT("live_chat"),
    POST("post")
}

enum class ReportReason(val apiValue: String) {
    CHILD_SAFETY("child_safety"),
    INAPPROPRIATE("inappropriate"),
    SPAM("spam"),
    HARASSMENT("harassment"),
    COPYRIGHT("copyright"),
    MISINFORMATION("misinformation"),
    OTHER("other")
}

// --- Profile and privacy ---

/**
 * A user-written field in English and Arabic. The web's rule: one language is enough; [primary] is the
 * English text, else the Arabic.
 */
data class LocalText(val en: String = "", val ar: String = "") {
    val primary: String get() = en.trim().ifEmpty { ar.trim() }

    fun isEmpty() = en.isBlank() && ar.isBlank()

    companion object {
        /** The web's `englishOf`: the English entry, else the plain value unless it is the Arabic one. */
        fun of(base: String?, en: String?, ar: String?): LocalText {
            val arabic = ar.orEmpty()
            val english = en?.takeIf { it.isNotBlank() } ?: base.orEmpty().takeIf { it != arabic }.orEmpty()
            return LocalText(english, arabic)
        }
    }
}

data class ViewerProfile(
    val id: String,
    val displayName: String,
    val firstName: String?,
    val lastName: String?,
    val handle: String?,
    val bio: String?,
    val avatarUrl: String?,
    val email: String?,
    val coverUrl: String? = null,
    val timezone: String? = null,
    val displayNameText: LocalText = LocalText(displayName),
    val firstNameText: LocalText = LocalText(firstName.orEmpty()),
    val lastNameText: LocalText = LocalText(lastName.orEmpty()),
    val bioText: LocalText = LocalText(bio.orEmpty())
)

/**
 * `PUT /api/profile`: the fields the web's profile editor changes (the handle and the email are not editable
 * there). Each text goes as its plain value plus its `*Localized` English and Arabic.
 */
data class ProfileEdit(
    val displayName: LocalText,
    val firstName: LocalText,
    val lastName: LocalText,
    val bio: LocalText,
    val timezone: String?
)

/** The two profile pictures and their crop: the avatar square and round, the cover four to one. */
enum class ProfileImage(val path: String, val aspect: Float, val outWidth: Int, val outHeight: Int, val field: String) {
    AVATAR("/api/profile/avatar", 1f, 800, 800, "avatarUrl"),
    COVER("/api/profile/cover", 4f, 2560, 640, "coverUrl")
}

/** The avatar picked and cropped on the device: JPEG, PNG or WebP, at most [MAX_BYTES]. */
class AvatarImage(val bytes: ByteArray, val mimeType: String) {
    companion object {
        const val MAX_BYTES = 5 * 1024 * 1024
        val TYPES = setOf("image/jpeg", "image/png", "image/webp")
    }
}

/** One erase pass of `DELETE /api/privacy/data`: repeat with [resumeToken] while not [complete]. */
data class ErasePass(val complete: Boolean, val resumeToken: String?)

/** Creator destinations exposed by the current account. */
data class ViewerCreatorNavigation(
    val studio: Boolean = false,
    val pendingInvites: Int = 0,
    /** The channels the account owns or holds a role on: what it writes as them is its own. */
    val channelIds: Set<String> = emptySet()
)
