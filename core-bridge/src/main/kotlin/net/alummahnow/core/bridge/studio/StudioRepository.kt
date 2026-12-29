package net.alummahnow.core.bridge.studio

import net.alummahnow.core.bridge.studio.core.forbiddenCode

/**
 * Creator Studio data for the active account (api-videos through aun-core). Every call throws
 * [net.alummahnow.core.bridge.CoreError] (or [StudioError]) on failure.
 */
interface StudioRepository : TagRepository {
    suspend fun channels(): List<StudioChannel>
    suspend fun creatorAccess(): CreatorAccess

    /**
     * Creates a channel the active account owns (`POST /api/channels`) and returns it. A refusal the person can do
     * something about, or should be told of, is a [StudioError.ChannelRefused].
     */
    suspend fun createChannel(name: String): StudioChannel

    /**
     * Whether the videos site restricts this account (`GET /api/profile`). Creator access does not say that an account
     * is suspended. Throws when it can't be read.
     */
    suspend fun accountStanding(): AccountStanding

    /** What this person sees, evaluated against [channelId]'s owner tier when given (`GET /api/me/features`). */
    suspend fun features(channelId: String?): UserFeatures
    suspend fun content(query: ContentQuery): ContentPage
    suspend fun counts(channelId: String): ContentCounts?

    /**
     * Comments waiting for review on this channel. Throws [StudioError.Forbidden] without `comment.moderate` and
     * [StudioError.NotSupported] where the comments index is not deployed; both mean "no such section".
     */
    suspend fun commentsSummary(channelId: String, cursor: String? = null): CommentsSummary
    suspend fun moderateComment(channelId: String, comment: HeldComment, action: CommentModeration)
    suspend fun reportComment(commentId: String, reason: CommentReportReason, description: String?)
    suspend fun hideCommentAuthor(channelId: String, authorId: String)
    suspend fun suggestions(channelId: String, text: String): List<StudioSuggestion>
    suspend fun video(id: String): StudioVideo
    suspend fun update(id: String, channelId: String, edit: VideoEdit): StudioVideo
    suspend fun bulkUpdate(ids: List<String>, channelId: String, changes: BulkChanges): BulkResult

    /** True when deletes are restorable for 30 days on this server (soft delete deployed). */
    suspend fun softDeleteSupported(channelId: String): Boolean
    suspend fun delete(ids: List<String>, channelId: String): BulkResult
    suspend fun restore(ids: List<String>, channelId: String): BulkResult
    suspend fun deletePermanently(id: String, channelId: String)

    /** Asks a different reviewer to look again at a video that was turned down. Once per decision. */
    suspend fun appealReview(id: String, message: String)

    /** Asks for a new check of a video that was turned down, after it was edited. */
    suspend fun resubmitReview(id: String)

    /** Processes a failed video again from its stored original (needs `video.upload`). */
    suspend fun reprocess(id: String, channelId: String): ReprocessOutcome

    /** Publishes a video whose scheduled publish failed (needs `video.schedule`). */
    suspend fun publishNow(id: String, channelId: String)
    suspend fun playlists(channelId: String): List<StudioPlaylist>

    /** Puts the video into one playlist, after its other videos. One that is in it already stays as it is. */
    suspend fun addToPlaylist(playlistId: String, channelId: String, videoId: String)
    suspend fun removeFromPlaylist(playlistId: String, channelId: String, videoId: String)

    /** Creates a private playlist with the video in it (needs `playlist.manage`). */
    suspend fun createPlaylist(channelId: String, title: String, videoId: String): StudioPlaylist

    /** When the video publishes itself; null when no time is set (needs `video.view_private`). */
    suspend fun videoSchedule(videoId: String, channelId: String): VideoSchedule?

    /** Sets the time a private video publishes itself, or with [isChange] another one (needs `video.schedule`). */
    suspend fun schedule(
        videoId: String,
        channelId: String,
        publishAtIso: String,
        timezone: String,
        notifyOnPublish: Boolean = true,
        isChange: Boolean = false
    )
    suspend fun cancelSchedule(videoId: String, channelId: String)

    /** The playlists chosen for a new upload, added once it is ready. */
    suspend fun addToPlaylists(videoId: String, channelId: String, playlistIds: List<String>, orderKey: String)
    suspend fun analytics(channelId: String, range: AnalyticsRange): ChannelAnalytics

    /**
     * Records acceptance of [version] of the Terms of Service & Community Guidelines, the one the person was shown
     * (`POST /api/me/creator/terms`). Throws [StudioError.TermsChanged] when it is not the current one.
     */
    suspend fun acceptCreatorTerms(version: String)
}

/**
 * True for the failures that mean "this feature is not there for this person": the UI hides the entry point and
 * shows no text ([StudioError.FeatureOff], [StudioError.NotSupported], [StudioError.UpgradeRequired]).
 */
fun Throwable.hidesFeature(): Boolean =
    this is StudioError.FeatureOff || this is StudioError.NotSupported || this is StudioError.UpgradeRequired

/** The server refused to publish or schedule because the Creator Terms are not accepted (HTTP 403 `terms_required`). */
val Throwable.needsTerms: Boolean get() = forbiddenCode(this) == "terms_required"

/** Studio-specific failures the UI explains (beyond the generic [net.alummahnow.core.bridge.CoreError]). */
sealed class StudioError(message: String) : Exception(message) {
    /** The server predates this feature (its route answers 404). The UI hides the entry point; it never says so. */
    class NotSupported(what: String) : StudioError("not supported: $what")

    /** The feature is switched off for this person (HTTP 404 `feature_off`). The UI hides the entry point, no text. */
    class FeatureOff : StudioError("feature off")

    /** 403 for this channel or video. */
    class Forbidden(val code: String? = null) : StudioError("forbidden")

    /** The plan does not allow it (HTTP 402 `upgrade_required`). The UI hides the entry point, no text. */
    class UpgradeRequired(val entitlement: String?) : StudioError("upgrade required")

    /** The server did not create the channel, and said why. */
    class ChannelRefused(val reason: ChannelRefusal) : StudioError("channel refused: $reason")

    /** The restore window (30 days) has passed (HTTP 410). */
    class RestoreExpired : StudioError("restore expired")

    /** The Terms are newer than the version that was accepted (HTTP 409 `terms_version_changed`): show them again. */
    class TermsChanged : StudioError("terms changed")

    /** A title is over the cap ([net.alummahnow.core.bridge.model.VideoTitle.MAX], HTTP 400 `title_too_long`). */
    class TitleTooLong : StudioError("title too long")

    /** The server does not let this person go live, or write in the live chat, now. */
    class LiveRefused(val reason: LiveRefusal) : StudioError("live refused: ${reason.code}")

    /** The server did not change the channel's team, or answer the invitation, and said why. */
    class TeamRefused(val reason: TeamRefusal) : StudioError("team refused: ${reason.code}")

    /** The server did not save the collaborators, or take the answer to an invitation, and said why. */
    class CollaborationRefused(val reason: CollaborationRefusal) : StudioError("collaboration refused: ${reason.code}")

    /** The writer changed the comment since it was read: nothing was decided. [current] is the text that waits now. */
    class CommentChanged(val current: HeldComment) : StudioError("text changed")

    /** Validation error with the server's message. */
    class Invalid(val detail: String, val code: String? = null) : StudioError(detail)
}
