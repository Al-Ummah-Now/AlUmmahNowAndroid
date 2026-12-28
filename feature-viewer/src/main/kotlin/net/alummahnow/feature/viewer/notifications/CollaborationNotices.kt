package net.alummahnow.feature.viewer.notifications

import androidx.compose.runtime.Composable
import net.alummahnow.core.bridge.notifications.NotificationEntry
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.format.brandText
import net.alummahnow.design.format.currentLocale

/** A collaboration notice in the reader's language; null for any other key. */
@Composable
internal fun collaborationNotice(item: NotificationEntry): String? {
    val lang = currentLocale().language
    val key = item.notificationKey
    val owner = item.param("ownerChannel", lang)
    val channel = item.param("channel", lang)
    val video = item.param("videoTitle", lang)
    return when (key) {
        "collaborationInvited" -> msgOrFallback(key, DesignR.string.aun_notif_collaboration_invited_msg, owner, channel, video)
        "collaborationAccepted" -> msgOrFallback(key, DesignR.string.aun_notif_collaboration_accepted_msg, channel, video)
        "collaborationDeclined" -> msgOrFallback(key, DesignR.string.aun_notif_collaboration_declined_msg, channel, video)
        "collaborationWithdrawn" -> msgOrFallback(key, DesignR.string.aun_notif_collaboration_withdrawn_msg, channel, video)
        "collaborationRemoved" -> msgOrFallback(key, DesignR.string.aun_notif_collaboration_removed_msg, owner, channel, video)
        "collaborationRemovedByTeam" -> msgOrFallback(
            key,
            DesignR.string.aun_notif_collaboration_removed_by_team_msg,
            channel,
            video,
            item.param("reason", lang),
            brandText().name
        )
        "collaborationCancelledByTeam" -> msgOrFallback(
            key,
            DesignR.string.aun_notif_collaboration_cancelled_by_team_msg,
            channel,
            video,
            brandText().name
        )
        "collaborationFileReplaced" -> msgOrFallback(key, DesignR.string.aun_notif_collaboration_file_replaced_msg, owner, channel, video)
        "collaborationAudienceChanged" -> msgOrFallback(
            key,
            DesignR.string.aun_notif_collaboration_audience_changed_msg,
            owner,
            channel,
            video
        )
        "collaborationTakenDown" -> msgOrFallback(key, DesignR.string.aun_notif_collaboration_taken_down_msg, channel, video)
        else -> null
    }
}
