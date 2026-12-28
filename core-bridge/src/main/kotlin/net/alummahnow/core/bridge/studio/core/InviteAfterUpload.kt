package net.alummahnow.core.bridge.studio.core

import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.studio.CollaborationRefusal
import net.alummahnow.core.bridge.studio.CollaborationState
import net.alummahnow.core.bridge.studio.CollaborationsRepository
import net.alummahnow.core.bridge.studio.CollaboratorChoice
import net.alummahnow.core.bridge.studio.StudioError

private val HOLDS_A_PLACE = setOf(CollaborationState.WAITING, CollaborationState.ACCEPTED)

/**
 * Invites the channels chosen on the upload page, once the video exists. Those already on it stay as they are, so a
 * second run changes nothing. A refusal that will not change ends it: the video is uploaded, and its page shows who is
 * on it. A failure that can pass is thrown, and the queue tries again.
 */
internal suspend fun CollaborationsRepository.inviteAfterUpload(videoId: String, channelId: String, choices: List<CollaboratorChoice>) {
    try {
        val now = collaborators(videoId, channelId)
        val open = now.channels.filter { it.state in HOLDS_A_PLACE }.map { CollaboratorChoice(it.channel.id, it.analytics) }
        val added = choices.filter { choice -> open.none { it.channelId == choice.channelId } }
        if (added.isEmpty()) return
        val refused = save(videoId, channelId, now.revision, open + added).refused
        AunLog.i("upload", "collaborators invited", "count" to added.size - refused.size, "refused" to refused.size)
    } catch (e: StudioError) {
        if ((e as? StudioError.CollaborationRefused)?.reason?.isTemporary == true) throw e
        AunLog.w("upload", "collaborators not invited", "code" to codeOf(e))
    }
}

private fun codeOf(e: StudioError): String = when (e) {
    is StudioError.CollaborationRefused -> e.reason.code
    is StudioError.FeatureOff -> FEATURE_OFF
    else -> CollaborationRefusal.FORBIDDEN.code
}
