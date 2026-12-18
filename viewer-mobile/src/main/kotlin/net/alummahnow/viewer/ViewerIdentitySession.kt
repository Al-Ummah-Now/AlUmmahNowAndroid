package net.alummahnow.viewer

import net.alummahnow.core.bridge.studio.AccountSession
import net.alummahnow.core.bridge.studio.StudioChannel

/** AccountSession stores the choice in the same encrypted account record it restores at launch. */
internal class ViewerIdentitySession(private val session: AccountSession) {
    fun select(userId: String, channelId: String?, channels: List<StudioChannel>) {
        if (session.active.value?.userId != userId) return
        if (channelId == null || channels.any { it.id == channelId }) session.setActiveChannel(channelId)
    }

    fun reconcile(userId: String, channels: List<StudioChannel>) {
        val account = session.active.value ?: return
        if (account.userId == userId && account.activeChannelId != null && channels.none { it.id == account.activeChannelId }) {
            session.setActiveChannel(null)
        }
    }
}

internal fun StudioChannel.viewerName(language: String): String =
    localizedName(language).takeUnless { '@' in it || it == handle || it == id }.orEmpty()

internal fun viewerIdentityKey(userId: String?, channelId: String?): String = when {
    userId == null -> "guest"
    channelId == null -> "user:$userId"
    else -> "user:$userId/channel:$channelId"
}
