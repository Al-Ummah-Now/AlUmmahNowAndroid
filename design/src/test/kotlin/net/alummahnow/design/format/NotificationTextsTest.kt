package net.alummahnow.design.format

import net.alummahnow.design.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class NotificationTextsTest {
    /** `NOTIFICATION_KEYS` in AlUmmahNow `packages/shared-types/src/notifications.ts`, 2026-12-28. */
    private val serverKeys = listOf(
        "newVideo",
        "liveStarted",
        "liveSoon",
        "premiereCancelled",
        "newPost",
        "commentReply",
        "newComment",
        "postCommentHeld",
        "videoCommentHeld",
        "commentEditHeld",
        "newSubscriber",
        "uploadReady",
        "uploadFailed",
        "accountWarning",
        "reviewApproved",
        "reviewRejected",
        "reviewNeeded",
        "youtubeImportFinished",
        "channelInviteReceived",
        "channelInviteAccepted",
        "channelRoleChanged",
        "channelMemberRemoved",
        "channelMemberLeft",
        "tierRequestApproved",
        "tierRequestDeclined",
        "tierRequestReceived",
        "tierChanged",
        "channelMovedIn",
        "channelMovedOutByTeam",
        "channelMovedOutByTeamWithReason",
        "channelHandleChangedByTeam",
        "channelDesignResetByTeam",
        "channelMoveOffered",
        "collaborationInvited",
        "collaborationAccepted",
        "collaborationDeclined",
        "collaborationWithdrawn",
        "collaborationRemoved",
        "collaborationRemovedByTeam",
        "collaborationCancelledByTeam",
        "collaborationFileReplaced",
        "collaborationAudienceChanged",
        "collaborationTakenDown",
        "channelMoveAccepted",
        "channelMoveDeclined",
        "channelMoveCancelled",
        "channelMoveStopped"
    )

    @Test fun `every server key has its own text, for background pushes and the inbox`() {
        assertEquals(47, serverKeys.size)
        for (key in serverKeys) assertNotEquals(key, R.string.aun_notif_default, NotificationTexts.resFor(key))
        assertEquals(serverKeys.size, serverKeys.map(NotificationTexts::resFor).toSet().size)
    }

    @Test fun `an unknown key gets the generic line, never the raw key`() {
        assertEquals(R.string.aun_notif_default, NotificationTexts.resFor("somethingNew"))
    }
}
