package net.alummahnow.feature.collaborations

import net.alummahnow.core.bridge.studio.CollaborationChannel
import net.alummahnow.core.bridge.studio.CollaborationState
import net.alummahnow.core.bridge.studio.CollaboratorChoice
import net.alummahnow.core.bridge.studio.Collaborators
import net.alummahnow.core.bridge.studio.InvitedChannel

/** What a row of the field shows. [NEW] and [REFUSED] exist only in the form. */
enum class RowState {
    NEW,
    REFUSED,
    WAITING,
    ACCEPTED,
    DECLINED,
    EXPIRED,
    WITHDRAWN;

    /** A closed or refused row takes no place on the video, and is not sent. */
    val holdsPlace: Boolean get() = this == NEW || this == WAITING || this == ACCEPTED
    val isClosed: Boolean get() = this == DECLINED || this == EXPIRED || this == WITHDRAWN

    companion object {
        /** Null for a channel that is no longer on the video. */
        fun of(state: CollaborationState): RowState? = when (state) {
            CollaborationState.WAITING -> WAITING
            CollaborationState.ACCEPTED -> ACCEPTED
            CollaborationState.DECLINED -> DECLINED
            CollaborationState.EXPIRED -> EXPIRED
            CollaborationState.WITHDRAWN -> WITHDRAWN
            CollaborationState.CANCELLED, CollaborationState.REMOVED, CollaborationState.UNKNOWN -> null
        }
    }
}

data class CollaboratorRow(
    val channel: CollaborationChannel,
    val state: RowState,
    /** The channel's owner and admins may see this video's analytics. */
    val analytics: Boolean = false,
    /** Only while a saved invitation waits. */
    val link: String? = null
)

/**
 * The Collaborators field of one video: the rows as edited, over the list as saved. The form keeps it and sends
 * [choices] with its own Save. A new video has no saved list yet.
 */
data class CollaboratorsInput(
    val rows: List<CollaboratorRow> = emptyList(),
    val saved: List<CollaboratorChoice> = emptyList(),
    val revision: String? = null,
    val limit: Int = Collaborators.DEFAULT_LIMIT,
    val status: Status = Status.READY
) {
    enum class Status { LOADING, READY, FAILED }

    /** What Save sends: the whole list in order. */
    val choices: List<CollaboratorChoice>
        get() = rows.filter { it.state.holdsPlace }.map { CollaboratorChoice(it.channel.id, it.analytics) }
    val used: Int get() = rows.count { it.state.holdsPlace }
    val isFull: Boolean get() = used >= limit
    val isDirty: Boolean get() = status == Status.READY && choices != saved
    val hasRefused: Boolean get() = rows.any { it.state == RowState.REFUSED }

    operator fun contains(channelId: String): Boolean = rows.any { it.channel.id == channelId }

    fun add(channel: CollaborationChannel): CollaboratorsInput =
        if (isFull || channel.id in this) this else copy(rows = rows + CollaboratorRow(channel, RowState.NEW))

    fun remove(channelId: String): CollaboratorsInput = copy(rows = rows.filterNot { it.channel.id == channelId })

    fun inviteAgain(channelId: String): CollaboratorsInput =
        if (isFull) this else edit(channelId) { it.copy(state = RowState.NEW, link = null) }

    fun analytics(channelId: String, on: Boolean): CollaboratorsInput = edit(channelId) { it.copy(analytics = on) }

    fun move(channelId: String, by: Int): CollaboratorsInput {
        val from = rows.indexOfFirst { it.channel.id == channelId }
        val to = from + by
        if (from < 0 || to !in rows.indices) return this
        return copy(rows = rows.toMutableList().apply { add(to, removeAt(from)) })
    }

    /** The channels the server could not invite stay, marked, for the person to remove. */
    fun afterSave(answer: Collaborators, refused: Set<String>): CollaboratorsInput {
        val marked = rows.filter { it.channel.id in refused }.map { it.copy(state = RowState.REFUSED, link = null) }
        val next = of(answer)
        return next.copy(rows = next.rows.filterNot { it.channel.id in refused } + marked)
    }

    /** The list changed elsewhere: what is there now, with the channels this person just added kept. */
    fun onto(current: Collaborators): CollaboratorsInput {
        val next = of(current)
        val open = next.rows.filter { it.state.holdsPlace }.map { it.channel.id }.toSet()
        val added = rows.filter { it.state == RowState.NEW && it.channel.id !in open }
        val ids = added.map { it.channel.id }.toSet()
        return next.copy(rows = next.rows.filterNot { it.channel.id in ids } + added)
    }

    private fun edit(channelId: String, change: (CollaboratorRow) -> CollaboratorRow) =
        copy(rows = rows.map { if (it.channel.id == channelId) change(it) else it })

    companion object {
        fun of(list: Collaborators): CollaboratorsInput {
            val rows = list.channels.mapNotNull { it.row() }
            val input = CollaboratorsInput(rows, revision = list.revision, limit = list.limit)
            return input.copy(saved = input.choices)
        }

        private fun InvitedChannel.row(): CollaboratorRow? =
            RowState.of(state)?.let { CollaboratorRow(channel, it, analytics, link.takeIf { _ -> state == CollaborationState.WAITING }) }
    }
}
