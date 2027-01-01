package net.alummahnow.feature.upload

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.model.VideoTitle
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.SpaceShortfall
import net.alummahnow.core.bridge.studio.StudioPlaylist
import net.alummahnow.core.bridge.studio.StudioRepository
import net.alummahnow.core.bridge.studio.TagInput
import net.alummahnow.core.bridge.studio.UploadDraft
import net.alummahnow.core.bridge.studio.UploadItem
import net.alummahnow.core.bridge.studio.UploadPhase
import net.alummahnow.core.bridge.studio.UploadQueue
import net.alummahnow.core.bridge.studio.Visibility
import net.alummahnow.design.components.PublishTime
import net.alummahnow.feature.collaborations.CollaboratorsInput

data class PickedFile(val uri: String, val name: String, val sizeBytes: Long, val mimeType: String?, val titleOverride: String? = null)

/** Values applied to every file in the batch ("set for all"). */
data class SetForAll(
    val titlePattern: String = TitlePattern.DEFAULT,
    /** First number for `{n}`. */
    val numberStart: Int = 1,
    /** Zero-pad `{n}` to the batch size (01 … 12). */
    val padNumbers: Boolean = false,
    val description: String = "",
    val category: String? = null,
    val language: String? = null,
    val visibility: Visibility = Visibility.PUBLIC,
    val playlistIds: Set<String> = emptySet(),
    val tags: TagInput = TagInput(),
    /** Publish at this time (the video uploads private until then). */
    val scheduleAt: ZonedDateTime? = null,
    /** Channels invited to every video of the batch. */
    val collaborators: CollaboratorsInput = CollaboratorsInput()
)

data class UploadUiState(
    val files: List<PickedFile> = emptyList(),
    val form: SetForAll = SetForAll(),
    /** What the form began with: nothing, or what the batch before it was sent with. */
    val formBefore: SetForAll = SetForAll(),
    val playlists: List<StudioPlaylist> = emptyList(),
    val queue: List<UploadItem> = emptyList(),
    /** Uploads whose file was gone, and another one was chosen for them. */
    val otherFile: Set<String> = emptySet(),
    /** Finished uploads for which a publish time was chosen that can't be taken, and why. */
    val timeProblem: Map<String, Int> = emptyMap(),
    /** What the server says of the finished uploads' videos, by video id; one it was not asked about yet is not there. */
    val videoStatus: Map<String, ContentStatus> = emptyMap(),
    val submitting: Boolean = false,
    @param:StringRes val error: Int? = null,
    /** Shown once after a batch was queued. */
    val queuedCount: Int = 0,
    /** The batch was refused: the device has no room for the copies its videos need. */
    val noRoom: NoRoom? = null
) {
    /** Videos were chosen or the form was filled in, and it is not in the queue yet. */
    val hasUnsent: Boolean get() = files.isNotEmpty() || form != formBefore
}

/** [videos] picked videos need [shortfall]'s bytes free (with the margin) and the device has less. */
data class NoRoom(val shortfall: SpaceShortfall, val videos: Int)

class UploadViewModel(
    private val queue: UploadQueue,
    private val repository: StudioRepository,
    val channelId: String,
    private val channelName: String,
    private val today: () -> LocalDate = { LocalDate.now() },
    private val now: () -> Instant = { Instant.now() },
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    private val locale: () -> java.util.Locale = { java.util.Locale.getDefault() }
) : ViewModel() {
    private val mutableState = MutableStateFlow(UploadUiState())
    val state: StateFlow<UploadUiState> = mutableState.asStateFlow()
    private var playlistsJob: Job? = null
    private var playlistsLoaded = false

    init {
        viewModelScope.launch {
            queue.items.collect { items ->
                // A video that is uploaded again is processed again: what was said of it is over.
                val uploading = items.filter { it.phase != UploadPhase.DONE }.mapNotNull { it.videoId }.toSet()
                mutableState.update { it.copy(queue = items, videoStatus = it.videoStatus - uploading) }
            }
        }
        loadPlaylists()
    }

    /** While it runs, asks how the finished uploads' videos are doing until each is processed or has failed. */
    suspend fun followProcessing() {
        mutableState.map(::beingProcessed).distinctUntilChanged().collectLatest { ids ->
            while (ids.isNotEmpty()) {
                val statuses = ids.mapNotNull { id -> statusOf(id)?.let { id to it } }
                mutableState.update { it.copy(videoStatus = it.videoStatus + statuses) }
                delay(PROCESSING_REFRESH_MS)
            }
        }
    }

    private fun beingProcessed(s: UploadUiState): Set<String> {
        val uploading = s.queue.filter { it.phase != UploadPhase.DONE }.mapNotNull { it.videoId }.toSet()
        return s.queue.filter { it.phase == UploadPhase.DONE }.mapNotNull { it.videoId }.toSet()
            .filter { it !in uploading && (s.videoStatus[it] ?: ContentStatus.PROCESSING) == ContentStatus.PROCESSING }.toSet()
    }

    /** Null when that can't be told now. */
    private suspend fun statusOf(videoId: String): ContentStatus? = runCatching { repository.video(videoId).status }.getOrElse {
        if (it is CancellationException) throw it
        if (it is CoreError.NotFound) return ContentStatus.DELETED
        AunLog.w("upload", "video status unavailable", "type" to it.javaClass.simpleName)
        null
    }

    /** Retries playlist loading when a previous attempt failed or returned empty, or when [force] is true. */
    fun refreshPlaylists(force: Boolean = false) {
        val hasPopulatedPlaylists = playlistsLoaded && mutableState.value.playlists.isNotEmpty()
        if (!force && (playlistsJob?.isActive == true || hasPopulatedPlaylists)) return
        loadPlaylists()
    }

    private fun loadPlaylists() {
        playlistsJob?.cancel()
        playlistsJob = viewModelScope.launch {
            runCatching { repository.playlists(channelId) }
                .onSuccess { p ->
                    playlistsLoaded = true
                    mutableState.update { it.copy(playlists = p) }
                }
                .onFailure {
                    if (it is CancellationException) throw it
                    playlistsLoaded = false
                    AunLog.w("upload", "playlists unavailable")
                }
        }
    }

    /** Titles as they will be sent: the override, else the pattern. */
    fun titles(s: UploadUiState = mutableState.value): List<String> = s.files.mapIndexed { i, f ->
        f.titleOverride?.takeIf { it.isNotBlank() }
            ?: TitlePattern.apply(
                s.form.titlePattern,
                f.name,
                i,
                today(),
                channelName,
                locale(),
                s.form.numberStart,
                if (s.form.padNumbers) s.files.size.toString().length else 1
            )
    }

    fun addFiles(files: List<PickedFile>) = mutableState.update { s ->
        val all = (s.files + files).distinctBy { it.uri }
        s.copy(
            files = all.take(MAX_FILES),
            error = if (all.size > MAX_FILES) R.string.upload_error_too_many else null,
            noRoom = null
        )
    }

    fun removeFile(index: Int) = mutableState.update { s -> s.copy(files = s.files.filterIndexed { i, _ -> i != index }, noRoom = null) }

    fun setTitle(index: Int, title: String) = mutableState.update { s ->
        s.copy(files = s.files.mapIndexed { i, f -> if (i == index) f.copy(titleOverride = title) else f })
    }

    fun updateForm(transform: (SetForAll) -> SetForAll) = mutableState.update { it.copy(form = transform(it.form), error = null) }

    fun togglePlaylist(id: String) = updateForm { f ->
        f.copy(
            playlistIds = if (id in
                f.playlistIds
            ) {
                f.playlistIds - id
            } else {
                f.playlistIds + id
            }
        )
    }

    fun consumeQueued() = mutableState.update { it.copy(queuedCount = 0) }

    /** Validates and hands the batch to the background queue. */
    fun start() {
        mutableState.update { it.copy(form = it.form.copy(tags = it.form.tags.committed())) }
        val s = mutableState.value
        val error = validate(s)
        if (error != null) {
            mutableState.update { it.copy(error = error, noRoom = null) }
            return
        }
        val titles = titles(s)
        val schedule = s.form.scheduleAt
        val drafts = s.files.mapIndexed { i, f ->
            UploadDraft(
                source = f.uri,
                fileName = f.name,
                sizeBytes = f.sizeBytes,
                mimeType = f.mimeType,
                title = titles[i],
                description = s.form.description.trim(),
                channelId = channelId,
                visibility = s.form.visibility,
                category = s.form.category,
                language = s.form.language,
                tags = s.form.tags.tags,
                playlistIds = s.form.playlistIds.toList(),
                scheduleAtIso = schedule?.toInstant()?.toString(),
                timezone = schedule?.zone?.id,
                collaborators = s.form.collaborators.choices
            )
        }
        mutableState.update { it.copy(submitting = true, error = null, queuedCount = 0, noRoom = null) }
        viewModelScope.launch {
            runCatching { queue.enqueue(drafts) }.fold(
                onSuccess = {
                    AunLog.i("upload", "batch queued", "count" to drafts.size)
                    mutableState.update {
                        // An invitation goes to other people: the next batch starts without any.
                        val next = it.form.copy(scheduleAt = null, collaborators = CollaboratorsInput())
                        UploadUiState(
                            form = next,
                            formBefore = next,
                            playlists = it.playlists,
                            queue = it.queue,
                            videoStatus = it.videoStatus,
                            queuedCount = drafts.size
                        )
                    }
                },
                onFailure = { e ->
                    if (e is CancellationException) throw e
                    if (e is CoreError.NotEnoughSpace) {
                        mutableState.update { it.copy(submitting = false, noRoom = NoRoom(e.shortfall, e.videos)) }
                        return@fold
                    }
                    AunLog.e("upload", "queue failed", e)
                    mutableState.update { it.copy(submitting = false, error = R.string.upload_error_queue) }
                }
            )
        }
    }

    private fun validate(s: UploadUiState): Int? {
        val schedule = s.form.scheduleAt?.toInstant()
        return when {
            s.files.isEmpty() -> R.string.upload_error_no_files
            titles(s).any { it.isBlank() } -> R.string.upload_error_title
            titles(s).any(VideoTitle::tooLong) -> TITLE_TOO_LONG
            s.form.tags.text.isNotEmpty() -> net.alummahnow.feature.tags.R.string.tags_left
            else -> schedule?.let(::timeProblem)
        }
    }

    private fun timeProblem(at: Instant): Int? = PublishTime.problem(now(), at)

    /** Another publish time for an upload that finished after its own. */
    fun choosePublishTime(id: String, at: ZonedDateTime) {
        val problem = timeProblem(at.toInstant())
        mutableState.update { it.copy(timeProblem = if (problem == null) it.timeProblem - id else it.timeProblem + (id to problem)) }
        if (problem == null) viewModelScope.launch { queue.choosePublishTime(id, at.toInstant().toString(), at.zone.id) }
    }

    fun defaultScheduleTime(): ZonedDateTime = PublishTime.default(now(), zone())

    fun pause(id: String) = queue.pause(id)
    fun resume(id: String) = queue.resume(id)
    fun retry(id: String) = queue.retry(id)
    fun remove(id: String) = queue.remove(id)

    /** The file the person chose for an upload whose own is gone. */
    fun chooseFile(id: String, file: PickedFile) {
        viewModelScope.launch {
            val same = runCatching { queue.chooseFile(id, file.uri, file.name, file.sizeBytes) }.getOrElse { e ->
                if (e is CancellationException) throw e
                if (e is CoreError.NotEnoughSpace) {
                    mutableState.update { it.copy(noRoom = NoRoom(e.shortfall, e.videos)) }
                    return@launch
                }
                AunLog.e("upload", "chosen file not taken", e)
                false
            }
            mutableState.update { it.copy(otherFile = if (same) it.otherFile - id else it.otherFile + id) }
        }
    }

    fun cancel(id: String) {
        viewModelScope.launch { queue.cancel(id) }
    }

    companion object {
        /** The web batch uploader's limit (`/upload/batch/initiate`). */
        const val MAX_FILES = 15

        /** As the website follows a video that is being processed. */
        private const val PROCESSING_REFRESH_MS = 15_000L

        /** A title over [VideoTitle.MAX]: the shared message, the web's `title_too_long` text. */
        val TITLE_TOO_LONG = net.alummahnow.design.R.string.aun_error_title_too_long
    }
}
