package net.alummahnow.core.bridge.studio

import kotlinx.serialization.Serializable

/** Where an invitation to collaborate stands (shared-types `COLLABORATION_STATES`). */
enum class CollaborationState(val apiValue: String) {
    WAITING("waiting"),
    ACCEPTED("accepted"),
    DECLINED("declined"),
    CANCELLED("cancelled"),
    EXPIRED("expired"),
    REMOVED("removed"),
    WITHDRAWN("withdrawn"),

    /** A state this app doesn't know: shown nowhere. */
    UNKNOWN("");

    companion object {
        fun from(value: String?): CollaborationState = entries.firstOrNull { it != UNKNOWN && it.apiValue == value } ?: UNKNOWN
    }
}

/** A channel as the collaboration endpoints name it. [name] is empty when the channel is gone or hidden. */
data class CollaborationChannel(
    val id: String,
    val name: String,
    val nameLocalized: Map<String, String> = emptyMap(),
    val handle: String? = null,
    val avatarUrl: String? = null
) {
    fun label(language: String): String =
        nameLocalized[language]?.takeIf { it.isNotBlank() } ?: name.ifBlank { handle.orEmpty() }
}

/** A channel the owner invited to one video. */
data class InvitedChannel(
    val id: String,
    val channel: CollaborationChannel,
    val state: CollaborationState,
    /** The channel's owner and admins may see this video's analytics. */
    val analytics: Boolean = false,
    /** Opens the invitation for the invited channel's team; only while it waits. */
    val link: String? = null
)

/** A video's collaborators as saved: the open ones in the owner's order, then the last closed one of other channels. */
data class Collaborators(val revision: String, val limit: Int, val channels: List<InvitedChannel>) {
    companion object {
        /** Shared-types `DEFAULT_MAX_COLLABORATORS`: what the upload page allows before the video exists. */
        const val DEFAULT_LIMIT = 10
    }
}

/** One channel of a save, in its place in the list. */
@Serializable
data class CollaboratorChoice(val channelId: String, val analytics: Boolean = false)

/** The list as saved; the channels in [refused] could not be invited. */
data class SavedCollaborators(val collaborators: Collaborators, val refused: Set<String> = emptySet())

/** The video or recording of an invitation; the server sends it only while the invitation waits or is accepted. */
data class CollaborationItem(
    val id: String,
    val isRecording: Boolean,
    val title: String,
    val titleLocalized: Map<String, String> = emptyMap(),
    val thumbnailUrl: String? = null,
    val isShort: Boolean = false,
    /** ISO 8601. */
    val scheduledFor: String? = null,
    val durationSeconds: Double? = null,
    /** ISO 8601. */
    val publishedAt: String? = null
) {
    fun localizedTitle(language: String): String = titleLocalized[language]?.takeIf { it.isNotBlank() } ?: title
}

/** An invitation this channel got, or a video it is credited on. */
data class Collaboration(
    val id: String,
    val state: CollaborationState,
    val channel: CollaborationChannel,
    val ownerChannel: CollaborationChannel,
    val item: CollaborationItem? = null,
    /** This person may accept, decline and leave: the channel's owner and admins. */
    val canAnswer: Boolean = false,
    /** ISO 8601. */
    val expiresAt: String? = null,
    /** The video's channel shares this video's analytics with [channel]. */
    val analytics: Boolean = false
) {
    /** The server gives the numbers to the credited channel's owner and admins, of a video only. */
    val showsAnalytics: Boolean
        get() = state == CollaborationState.ACCEPTED && analytics && canAnswer && item?.isRecording == false
}

/** One page of a channel's invitations or joined videos; [waiting] counts the invitations nobody answered yet. */
data class CollaborationsPage(val items: List<Collaboration>, val cursor: String? = null, val waiting: Int = 0)

enum class CollaborationsView(val apiValue: String) { INVITATIONS("invitations"), JOINED("joined") }

/** A caption track of a preview. [path] is a path on the API that needs the person's token. */
data class PreviewCaption(
    val language: String,
    val label: String,
    val labelLocalized: Map<String, String> = emptyMap(),
    val isDefault: Boolean = false,
    val path: String
)

/** What plays before answering. Without [playUrl] the video is still being processed. */
data class CollaborationPreview(
    val playUrl: String? = null,
    val thumbnailUrl: String? = null,
    val durationSeconds: Double? = null,
    val captions: List<PreviewCaption> = emptyList()
)

/** Who may invite a channel (shared-types `COLLABORATION_AUDIENCES`). */
enum class CollaborationAudience(val apiValue: String) {
    ANYONE("anyone"),
    SUBSCRIBED("subscribed"),
    NOBODY("nobody");

    companion object {
        fun from(value: String?): CollaborationAudience? = entries.firstOrNull { it.apiValue == value }
    }
}

/** A channel's collaboration settings, with one page of the channels it takes no invitations from. */
data class CollaborationSettings(
    val showInTabs: Boolean,
    val whoCanInvite: CollaborationAudience,
    val refusedChannels: List<CollaborationChannel> = emptyList(),
    val refusedCursor: String? = null
)

/** Only what changed is sent. */
data class CollaborationSettingsEdit(
    val showInTabs: Boolean? = null,
    val whoCanInvite: CollaborationAudience? = null,
    val allowChannels: List<String> = emptyList()
)

/** The refusals of the collaboration endpoints. */
enum class CollaborationRefusal(val code: String) {
    CHANGED_ELSEWHERE("changed_elsewhere"),
    COLLABORATOR_LIMIT("collaborator_limit"),
    OWN_CHANNEL("own_channel"),
    DUPLICATE_CHANNEL("duplicate_channel"),
    LIVE_NOT_ENDED("live_not_ended"),
    INVITATION_CLOSED("invitation_closed"),
    ACCEPT_AFTER_LIVE("accept_after_live"),
    ITEM_NOT_READY("item_not_ready"),
    CHANNEL_MOVING("channel_moving"),
    FORBIDDEN("forbidden"),
    NOT_FOUND("not_found"),
    RATE_LIMITED("rate_limited"),
    UNAVAILABLE("service_unavailable");

    /** The invitation still waits: the same answer can work later. */
    val isNotReady: Boolean get() = this == ITEM_NOT_READY || this == ACCEPT_AFTER_LIVE

    /** Trying the same call again later can work. */
    val isTemporary: Boolean get() = this == RATE_LIMITED || this == UNAVAILABLE || this == CHANGED_ELSEWHERE || this == CHANNEL_MOVING

    companion object {
        /** [detail]: aun-core keeps some codes only in the message. */
        fun from(code: String?, detail: String? = null): CollaborationRefusal? =
            entries.firstOrNull { it.code == code } ?: entries.firstOrNull { it.code == detail?.trim() }
    }
}

/** Who may answer a channel's invitations and change its collaboration settings: its owner and admins. */
val StudioChannel.managesCollaborations: Boolean get() = can("channel.edit")

/**
 * Channel collaborations, behind the `collaborations` feature. Every refusal the page explains is a
 * [StudioError.CollaborationRefused]; with the feature off the server answers [StudioError.FeatureOff].
 */
interface CollaborationsRepository {
    /** Public channels matching a name or handle, to pick who to invite. */
    suspend fun search(query: String): List<CollaborationChannel>
    suspend fun collaborators(videoId: String, channelId: String): Collaborators

    /** The whole list in order: new channels are invited, missing ones removed. */
    suspend fun save(videoId: String, channelId: String, revision: String, choices: List<CollaboratorChoice>): SavedCollaborators
    suspend fun list(channelId: String, view: CollaborationsView, cursor: String? = null): CollaborationsPage
    suspend fun collaboration(id: String): Collaboration
    suspend fun accept(id: String): Collaboration
    suspend fun decline(id: String, refuseChannel: Boolean): Collaboration
    suspend fun leave(id: String): Collaboration
    suspend fun preview(id: String): CollaborationPreview

    /** A caption track's WebVTT. */
    suspend fun captions(id: String, language: String): String

    /** The numbers of a joined video whose channel shares them ([Collaboration.showsAnalytics]). */
    suspend fun analytics(id: String, range: AnalyticsRange): SharedAnalytics
    suspend fun settings(channelId: String, refusedCursor: String? = null): CollaborationSettings
    suspend fun saveSettings(channelId: String, edit: CollaborationSettingsEdit): CollaborationSettings
}
