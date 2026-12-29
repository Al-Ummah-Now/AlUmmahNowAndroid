package net.alummahnow.feature.studio.reupload

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.ReuploadCheck
import net.alummahnow.core.bridge.studio.ReuploadMatcher
import net.alummahnow.core.bridge.studio.SpaceShortfall
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.core.bridge.studio.TagRules
import net.alummahnow.core.bridge.studio.UploadDraft
import net.alummahnow.core.bridge.studio.UploadItem
import net.alummahnow.core.bridge.studio.UploadPhase
import net.alummahnow.core.bridge.studio.UploadQueue
import net.alummahnow.core.bridge.studio.Visibility
import net.alummahnow.feature.studio.R

/** A file the person picked: a `content://` URI with the name and size the provider gives. */
data class ReuploadPick(val uri: String, val name: String, val sizeBytes: Long, val mimeType: String?)

data class ReuploadUiState(
    val video: StudioVideo,
    /** What to look for in the picker: the original file name, else the title. */
    val lookFor: String,
    /** [lookFor] is a file name (shown left to right in every language), not the title. */
    val lookForIsFileName: Boolean,
    val picked: ReuploadPick? = null,
    val check: ReuploadCheck? = null,
    val queuing: Boolean = false,
    /** The queue's row for this video's file, once it is in the queue (also one left from before). */
    val upload: UploadItem? = null,
    @param:StringRes val error: Int? = null,
    /** Refused: the device has no room for the copy the upload keeps until it is sent. */
    val noRoom: SpaceShortfall? = null,
    /** After a stopped upload, the person chose to pick another file. */
    val choosingAgain: Boolean = false
) {
    /** The upload's progress (or its end) is shown instead of the picker. */
    val showsProgress: Boolean get() = upload != null && !choosingAgain

    /** In the queue and not ended: the sheet shows its progress instead of the picker. */
    val uploading: Boolean get() = upload?.isActive == true || upload?.phase == UploadPhase.PAUSED
}

/**
 * "Upload again" for one failed video (as Desktop and the web): the creator picks the file, it is compared with the
 * video's original name and size ([ReuploadMatcher]) and a mismatch is warned about, never refused; the file then goes
 * through the same background, resumable queue as new uploads, into this same video (`reuploadVideoId`).
 */
class ReuploadViewModel(
    private val queue: UploadQueue,
    video: StudioVideo,
    private val channelId: String,
    language: String
) : ViewModel() {
    private val mutableState = MutableStateFlow(
        ReuploadUiState(
            video = video,
            lookFor = ReuploadMatcher.originalName(video) ?: ReuploadMatcher.lookFor(video, language),
            lookForIsFileName = ReuploadMatcher.originalName(video) != null,
            upload = uploadOf(queue.items.value, video.id, includeDone = false)
        )
    )

    /** Queued from here: its finished row is this sheet's own (a done row from before may be the first upload's). */
    private var queuedHere = false
    val state: StateFlow<ReuploadUiState> = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            queue.items.collect { items -> mutableState.update { it.copy(upload = uploadOf(items, it.video.id, queuedHere)) } }
        }
    }

    /** The picker's answer; null when nothing could be read from it. */
    fun picked(file: ReuploadPick?) {
        if (file == null) {
            mutableState.update { it.copy(error = R.string.studio_reupload_unreadable) }
            return
        }
        val check = ReuploadMatcher.check(mutableState.value.video, file.name, file.sizeBytes)
        AunLog.i("reupload", "file picked", "warn" to check.warn, "reason" to check.reason?.name)
        mutableState.update { it.copy(picked = file, check = check, error = null) }
    }

    /** Back to choosing a file. */
    fun chooseAnother() = mutableState.update {
        it.copy(picked = null, check = null, error = null, noRoom = null, choosingAgain = it.upload != null)
    }

    /** Queues the picked file into the video, with the video's own details. */
    fun upload() {
        val s = mutableState.value
        val file = s.picked ?: return
        if (s.queuing || (s.uploading && !s.choosingAgain)) return
        val v = s.video
        val draft = UploadDraft(
            source = file.uri,
            fileName = file.name,
            sizeBytes = file.sizeBytes,
            mimeType = file.mimeType,
            title = v.title.ifBlank { v.titleLocalized.values.firstOrNull { it.isNotBlank() }.orEmpty() }
                .ifBlank { file.name.substringBeforeLast('.') }.trim(),
            description = v.description.trim(),
            channelId = channelId,
            visibility = if (v.isPublic) Visibility.PUBLIC else Visibility.PRIVATE,
            category = v.category,
            tags = TagRules.list(v.tags),
            titleLocalized = v.titleLocalized.filterValues { it.isNotBlank() },
            descriptionLocalized = v.descriptionLocalized.filterValues { it.isNotBlank() },
            reuploadVideoId = v.id,
            reuploadFileName = v.originalFilename
        )
        mutableState.update { it.copy(queuing = true, error = null, noRoom = null) }
        viewModelScope.launch {
            runCatching { queue.enqueue(listOf(draft)) }.fold(
                onSuccess = {
                    AunLog.i("reupload", "queued")
                    queuedHere = true
                    mutableState.update {
                        it.copy(
                            queuing = false,
                            choosingAgain = false,
                            upload =
                            uploadOf(queue.items.value, it.video.id, true) ?: it.upload
                        )
                    }
                },
                onFailure = { e ->
                    if (e is CancellationException) throw e
                    if (e is CoreError.NotEnoughSpace) {
                        mutableState.update { it.copy(queuing = false, noRoom = e.shortfall) }
                        return@fold
                    }
                    AunLog.e("reupload", "queue failed", e)
                    mutableState.update { it.copy(queuing = false, error = R.string.studio_reupload_error_queue) }
                }
            )
        }
    }

    /** A stopped upload goes on (resumable: what was sent stays sent). */
    fun retry() {
        val upload = mutableState.value.upload ?: return
        when (upload.phase) {
            UploadPhase.FAILED -> queue.retry(upload.id)
            UploadPhase.PAUSED -> queue.resume(upload.id)
            else -> Unit
        }
    }

    companion object {
        /**
         * The newest queue row going into [videoId] (a re-upload carries the video's id from the start); a finished one
         * only when [includeDone].
         */
        fun uploadOf(items: List<UploadItem>, videoId: String, includeDone: Boolean): UploadItem? =
            items.lastOrNull { it.videoId == videoId && it.phase != UploadPhase.CANCELLED && (includeDone || it.phase != UploadPhase.DONE) }
    }
}
