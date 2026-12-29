package net.alummahnow.core.bridge.studio

import java.time.LocalDate
import kotlinx.coroutines.flow.StateFlow
import net.alummahnow.core.bridge.model.VideoTitle

/** One file to upload with its video metadata ("set for all" values already applied). */
data class UploadDraft(
    /** `content://` URI from the system picker, or a file path. */
    val source: String,
    val fileName: String,
    val sizeBytes: Long,
    val mimeType: String?,
    val title: String,
    val description: String = "",
    val channelId: String,
    val visibility: Visibility = Visibility.PUBLIC,
    val category: String? = null,
    val language: String? = null,
    val tags: List<String> = emptyList(),
    val playlistIds: List<String> = emptyList(),
    /** ISO 8601 UTC: publish then (the video uploads private and is scheduled). */
    val scheduleAtIso: String? = null,
    val timezone: String? = null,
    val titleLocalized: Map<String, String> = emptyMap(),
    val descriptionLocalized: Map<String, String> = emptyMap(),
    /**
     * Upload this file again into this existing (failed) video instead of creating a new one: the engine takes it through
     * `/api/videos/upload/resume/{id}`, as Desktop and the web do, and the video keeps its details.
     */
    val reuploadVideoId: String? = null,
    /** The original file name the server kept for that video. A file of this name and size goes on in its earlier upload. */
    val reuploadFileName: String? = null,
    /** Channels to invite once the video is there, in the order viewers will see them. */
    val collaborators: List<CollaboratorChoice> = emptyList()
)

/**
 * Not enough free space on the device to keep a copy of the videos until they are uploaded: what they need (their size
 * plus [net.alummahnow.core.bridge.studio.core.StagingSpace.MARGIN_BYTES]) and what is free.
 */
data class SpaceShortfall(val neededBytes: Long, val freeBytes: Long)

enum class UploadPhase { PREPARING, QUEUED, WAITING, UPLOADING, FINISHING, PAUSED, DONE, FAILED, CANCELLED }

/** What an upload in [UploadPhase.WAITING] waits for. */
enum class UploadWaiting {
    /** The connection. It goes on by itself. */
    INTERNET,

    /** The person: their sign-in ended. */
    SIGN_IN,

    /** The channel can take no more videos until [UploadItem.retryAtMs]. */
    LATER
}

/** Why a failed upload stopped, when it is one of the reasons the person is told. */
enum class UploadStop { TERMS, DELETED, PLAN, TOO_LARGE, ACCOUNT, FILE_GONE }

/** What a finished upload still has to say: the video is there, but not everything chosen for it was saved. */
enum class UploadNotice {
    /** Its publish time passed while it uploaded. The video stays private until the person chooses another time. */
    PUBLISH_TIME_PASSED,

    /** The server refused another of its settings. */
    SETTINGS_NOT_SAVED
}

data class UploadItem(
    val id: String,
    val title: String,
    val phase: UploadPhase,
    /** What the server has saved; never bytes that are still on their way. */
    val sentBytes: Long,
    val totalBytes: Long,
    val videoId: String?,
    /** Why it failed; null while it goes on, also after a break. */
    val error: String?,
    /** Failed before it started: no room on the device for its copy. Retry tries again once there is. */
    val noRoom: SpaceShortfall? = null,
    /** Set while [phase] is [UploadPhase.WAITING]. */
    val waiting: UploadWaiting? = null,
    /** Set when it failed for a known reason. */
    val stop: UploadStop? = null,
    /** The internet is slow; uploads then go one at a time. */
    val slow: Boolean = false,
    /** How long it still takes; null while that can't be told. */
    val secondsLeft: Long? = null,
    /** For [UploadWaiting.LATER]. */
    val retryAtMs: Long? = null,
    /** The last day to finish it, a calendar day in no time zone: after it the server removes it. Null when it names no day. */
    val finishBy: LocalDate? = null,
    /** It goes on after a break and nothing new was saved yet. */
    val resumed: Boolean = false,
    /** Only with [UploadPhase.DONE]. */
    val notice: UploadNotice? = null
) {
    val fraction: Float get() = if (totalBytes <= 0) 0f else (sentBytes.toDouble() / totalBytes).toFloat().coerceIn(0f, 1f)
    val isActive: Boolean get() = phase in
        setOf(UploadPhase.PREPARING, UploadPhase.QUEUED, UploadPhase.WAITING, UploadPhase.UPLOADING, UploadPhase.FINISHING)

    /** Nothing happens until the person or time does something: no background work is kept for it. */
    val rests: Boolean get() = phase == UploadPhase.WAITING && (waiting == UploadWaiting.SIGN_IN || waiting == UploadWaiting.LATER)

    /** Failed because the server refused it (HTTP 403). Whether the Terms are why is asked of the server. */
    val isRefused: Boolean get() = phase == UploadPhase.FAILED &&
        (stop == UploadStop.TERMS || error?.startsWith("forbidden:") == true)

    /** Failed because a title is over the cap (the API's 400 `title_too_long`): the person shortens it, a retry won't help. */
    val isTitleTooLong: Boolean get() = phase == UploadPhase.FAILED && error?.contains(VideoTitle.TOO_LONG) == true
    val isFinished: Boolean get() = phase in setOf(UploadPhase.DONE, UploadPhase.FAILED, UploadPhase.CANCELLED)
}

interface UploadQueue {
    val items: StateFlow<List<UploadItem>>

    /** Re-reads the active account's items. */
    fun refresh(): List<UploadItem>
    suspend fun enqueue(drafts: List<UploadDraft>)
    fun pause(id: String)
    fun resume(id: String)
    fun retry(id: String)

    /**
     * The person chose the file of an upload again because its own was gone ([UploadStop.FILE_GONE]). The same video goes
     * on from the saved place; false when it is another file.
     */
    suspend fun chooseFile(id: String, source: String, fileName: String, sizeBytes: Long): Boolean

    /** Another publish time ([atIso], UTC) for a finished upload whose own passed ([UploadNotice.PUBLISH_TIME_PASSED]). */
    suspend fun choosePublishTime(id: String, atIso: String, timezone: String)

    /** The person signed in or came back to the app: what waits tries again now. */
    suspend fun goOn()
    suspend fun cancel(id: String)
    fun remove(id: String)

    /**
     * Pauses [userId]'s uploads and starts none until [releaseUploads], and returns only when no request of theirs is
     * under way. Throws when that can't be reached. After an app restart each can be resumed.
     */
    suspend fun holdUploads(userId: String)

    /** Resumes what [holdUploads] paused. */
    suspend fun releaseUploads(userId: String)

    /**
     * Removes [userId]'s queued and staged uploads for good, for a deleted account. A saved marker comes first, so an
     * upload that is still running can't write back. Throws when it could not be saved.
     */
    suspend fun purgeAccount(userId: String)
}
