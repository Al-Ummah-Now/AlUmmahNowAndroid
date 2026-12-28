package net.alummahnow.core.bridge.model

import kotlinx.serialization.Serializable

/**
 * A channel credited on another channel's video (API `collaborators`): it accepted the owner's invitation. The list is
 * absent when there is none, when the feature is off and from an older server, which all read as "one channel".
 */
@Serializable
data class VideoCollaborator(
    val id: String,
    val name: String = "",
    val nameLocalized: Map<String, String> = emptyMap(),
    val handle: String? = null,
    val avatarUrl: String? = null,
    val isVerified: Boolean = false,
    /** Only on a single video or stream. */
    val subscriberCount: Long? = null,
    /** Only when the server knows who asks; null is unknown, not "no". */
    val isSubscribed: Boolean? = null
) {
    fun label(language: String): String =
        nameLocalized[language]?.trim()?.takeIf { it.isNotEmpty() }
            ?: name.trim().takeIf { it.isNotEmpty() }
            ?: nameLocalized.values.firstNotNullOfOrNull { it.trim().takeIf { other -> other.isNotEmpty() } }
            ?: handle.orEmpty()
}

/** One channel of a [VideoCredit], named in the viewer's language. */
data class CreditedChannel(
    val id: String?,
    val name: String,
    val handle: String? = null,
    val avatarUrl: String? = null,
    val isVerified: Boolean = false,
    val subscriberCount: Long? = null,
    val isSubscribed: Boolean? = null
)

/** The channels named on a video, the owner first, then the others in the owner's order: always two or more. */
data class VideoCredit(val channels: List<CreditedChannel>, val madeForKids: Boolean = false) {
    companion object {
        /** Null for a video of one channel, which every screen then draws as it always did. */
        fun of(
            owner: CreditedChannel,
            collaborators: List<VideoCollaborator>,
            language: String,
            madeForKids: Boolean = false
        ): VideoCredit? {
            if (collaborators.isEmpty() || owner.name.isBlank()) return null
            val others = collaborators.map {
                CreditedChannel(it.id, it.label(language), it.handle, it.avatarUrl, it.isVerified, it.subscriberCount, it.isSubscribed)
            }
            return VideoCredit(listOf(owner) + others, madeForKids)
        }
    }
}

/** The credit of this video in [language], or null when it names one channel. */
fun VideoSummary.credit(language: String): VideoCredit? = VideoCredit.of(
    CreditedChannel(channelId?.takeIf { it.isNotBlank() }, channelLabel(language).orEmpty(), null, channelAvatarUrl, channelVerified),
    collaborators,
    language,
    madeForKids
)

/** The channels of a video the viewer blocked, each as its id and its name: the owner first, then the credited ones. */
fun blockedChannels(
    channelId: String?,
    channelName: String?,
    collaborators: List<VideoCollaborator>,
    isBlocked: (String?, String?) -> Boolean
): List<Pair<String?, String?>> =
    (listOf(channelId to channelName) + collaborators.map { it.id to it.name }).filter { (id, name) -> isBlocked(id, name) }

/** True when the viewer blocked the owner or any credited channel: they do not get the video. */
fun anyBlocked(
    channelId: String?,
    channelName: String?,
    collaborators: List<VideoCollaborator>,
    isBlocked: (String?, String?) -> Boolean
): Boolean = blockedChannels(channelId, channelName, collaborators, isBlocked).isNotEmpty()

fun VideoSummary.isBlockedBy(isBlocked: (String?, String?) -> Boolean): Boolean =
    anyBlocked(channelId, channelName, collaborators, isBlocked)
