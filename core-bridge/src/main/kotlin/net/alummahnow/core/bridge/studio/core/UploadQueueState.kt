package net.alummahnow.core.bridge.studio.core

import kotlinx.serialization.Serializable
import net.alummahnow.core.UploadRequest
import net.alummahnow.core.Visibility as CoreVisibility
import net.alummahnow.core.bridge.studio.CollaboratorChoice
import net.alummahnow.core.bridge.studio.SpaceShortfall
import net.alummahnow.core.bridge.studio.UploadItem
import net.alummahnow.core.bridge.studio.UploadPhase
import net.alummahnow.core.bridge.studio.UploadStop
import net.alummahnow.core.bridge.studio.UploadWaiting
import net.alummahnow.core.bridge.studio.Visibility

/** A picked video the engine does not have yet. */
@Serializable
internal data class PendingUpload(
    val localId: String,
    val userId: String,
    val source: String,
    val fileName: String,
    val mimeType: String?,
    val title: String,
    val description: String,
    val channelId: String,
    val isPublic: Boolean,
    val category: String?,
    val language: String?,
    val tags: List<String>,
    val playlistIds: List<String>,
    val scheduleAtIso: String?,
    val timezone: String?,
    val batchId: String,
    val index: Int,
    val visibility: Visibility? = null,
    val titleLocalized: Map<String, String> = emptyMap(),
    val descriptionLocalized: Map<String, String> = emptyMap(),
    val reuploadVideoId: String? = null,
    val reuploadFileName: String? = null,
    val sizeBytes: Long = 0,
    /** Set when there was no room for its copy: what it needs and what was free. It waits for Retry. */
    val noRoomNeeded: Long? = null,
    val noRoomFree: Long? = null,
    val collaborators: List<CollaboratorChoice> = emptyList(),
    /** The picked file could not be read when its turn came. It waits until the person chooses it again. */
    val fileGone: Boolean = false
) {
    val noRoom: SpaceShortfall? get() = noRoomNeeded?.let { SpaceShortfall(it, noRoomFree ?: 0) }

    /** Staged when its turn comes: not waiting for the person after a full disk or a lost file. */
    val stages: Boolean get() = noRoomNeeded == null && !fileGone

    /** With the file the person chose for a lost one. Its name goes with it: the engine compares files by it. */
    fun chosenAgain(source: String, fileName: String, sizeBytes: Long) =
        copy(source = source, fileName = fileName, sizeBytes = sizeBytes.coerceAtLeast(0), fileGone = false)

    fun toRequest(filePath: String) = UploadRequest(
        filePath = filePath,
        title = title,
        description = description.ifBlank { null },
        mimeType = mimeType,
        channelId = channelId,
        isPublic = isPublic,
        tags = tags.joinToString(",").ifBlank { null },
        category = category,
        titleLocalized = titleLocalized,
        descriptionLocalized = descriptionLocalized,
        priority = 0,
        visibility = when (visibility) {
            Visibility.PUBLIC -> CoreVisibility.PUBLIC
            Visibility.PRIVATE -> CoreVisibility.PRIVATE
            null -> if (isPublic) CoreVisibility.PUBLIC else CoreVisibility.PRIVATE
        },
        reuploadVideoId = reuploadVideoId,
        // The engine gets a copy with a name of its own
        fileName = fileName,
        reuploadFileName = reuploadFileName
    )

    /** Its row until the engine has it. A file going back into its video says so from the start: Studio's row shows its progress. */
    fun toItem(): UploadItem {
        val stopped = !stages
        return UploadItem(
            id = localId,
            title = title,
            phase = if (stopped) UploadPhase.FAILED else UploadPhase.PREPARING,
            sentBytes = 0,
            totalBytes = if (stopped) sizeBytes else 0,
            videoId = reuploadVideoId,
            error = null,
            noRoom = noRoom,
            stop = UploadStop.FILE_GONE.takeIf { fileGone && noRoom == null }
        )
    }
}

@Serializable
internal data class UploadQueueState(
    val pending: List<PendingUpload> = emptyList(),
    val followUps: List<UploadFollowUp> = emptyList(),
    val purgedUsers: Set<String> = emptySet()
)

/** Without internet the first in line waits for that, not for its turn. */
internal fun List<UploadItem>.waitingForInternet(): List<UploadItem> {
    val next = firstOrNull { it.isActive && !it.rests } ?: return this
    if (next.phase != UploadPhase.QUEUED) return this
    return map { if (it.id == next.id) it.copy(phase = UploadPhase.WAITING, waiting = UploadWaiting.INTERNET) else it }
}
