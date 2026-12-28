package net.alummahnow.design.format

import net.alummahnow.design.R

/**
 * Argument-free text for each server notification key (`notification_<key>`), used for background pushes
 * (FCM `body_loc_key`), foreground pushes and as the inbox fallback. Unknown keys get a generic line, never
 * the raw key.
 */
object NotificationTexts {
    private val BY_KEY: Map<String, Int> = mapOf(
        "newVideo" to R.string.notification_newVideo,
        "liveStarted" to R.string.notification_liveStarted,
        "liveSoon" to R.string.notification_liveSoon,
        "premiereCancelled" to R.string.notification_premiereCancelled,
        "newPost" to R.string.notification_newPost,
        "commentReply" to R.string.notification_commentReply,
        "newComment" to R.string.notification_newComment,
        "postCommentHeld" to R.string.notification_postCommentHeld,
        "videoCommentHeld" to R.string.notification_videoCommentHeld,
        "commentEditHeld" to R.string.notification_commentEditHeld,
        "newSubscriber" to R.string.notification_newSubscriber,
        "uploadReady" to R.string.notification_uploadReady,
        "uploadFailed" to R.string.notification_uploadFailed,
        "accountWarning" to R.string.notification_accountWarning,
        "reviewApproved" to R.string.notification_reviewApproved,
        "reviewRejected" to R.string.notification_reviewRejected,
        "reviewNeeded" to R.string.notification_reviewNeeded,
        "youtubeImportFinished" to R.string.notification_youtubeImportFinished,
        "channelInviteReceived" to R.string.notification_channelInviteReceived,
        "channelInviteAccepted" to R.string.notification_channelInviteAccepted,
        "channelRoleChanged" to R.string.notification_channelRoleChanged,
        "channelMemberRemoved" to R.string.notification_channelMemberRemoved,
        "channelMemberLeft" to R.string.notification_channelMemberLeft,
        "tierRequestApproved" to R.string.notification_tierRequestApproved,
        "tierRequestDeclined" to R.string.notification_tierRequestDeclined,
        "tierRequestReceived" to R.string.notification_tierRequestReceived,
        "tierChanged" to R.string.notification_tierChanged,
        "channelMovedIn" to R.string.notification_channelMovedIn,
        "channelMovedOutByTeam" to R.string.notification_channelMovedOutByTeam,
        "channelMovedOutByTeamWithReason" to R.string.notification_channelMovedOutByTeamWithReason,
        "channelHandleChangedByTeam" to R.string.notification_channelHandleChangedByTeam,
        "channelDesignResetByTeam" to R.string.notification_channelDesignResetByTeam,
        "channelMoveOffered" to R.string.notification_channelMoveOffered,
        "channelMoveAccepted" to R.string.notification_channelMoveAccepted,
        "channelMoveDeclined" to R.string.notification_channelMoveDeclined,
        "channelMoveCancelled" to R.string.notification_channelMoveCancelled,
        "channelMoveStopped" to R.string.notification_channelMoveStopped,
        "collaborationInvited" to R.string.notification_collaborationInvited,
        "collaborationAccepted" to R.string.notification_collaborationAccepted,
        "collaborationDeclined" to R.string.notification_collaborationDeclined,
        "collaborationWithdrawn" to R.string.notification_collaborationWithdrawn,
        "collaborationRemoved" to R.string.notification_collaborationRemoved,
        "collaborationRemovedByTeam" to R.string.notification_collaborationRemovedByTeam,
        "collaborationCancelledByTeam" to R.string.notification_collaborationCancelledByTeam,
        "collaborationFileReplaced" to R.string.notification_collaborationFileReplaced,
        "collaborationAudienceChanged" to R.string.notification_collaborationAudienceChanged,
        "collaborationTakenDown" to R.string.notification_collaborationTakenDown
    )

    val keys: Set<String> get() = BY_KEY.keys

    fun resFor(key: String): Int = BY_KEY[key] ?: R.string.aun_notif_default
}
