package net.alummahnow.feature.studio.edit

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.model.VideoTitle
import net.alummahnow.core.bridge.studio.CollaborationRefusal
import net.alummahnow.core.bridge.studio.CollaborationsRepository
import net.alummahnow.core.bridge.studio.StudioError
import net.alummahnow.core.bridge.studio.StudioPlaylist
import net.alummahnow.core.bridge.studio.StudioRepository
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.core.bridge.studio.TagInput
import net.alummahnow.core.bridge.studio.VideoEdit
import net.alummahnow.feature.collaborations.CollaboratorsInput
import net.alummahnow.feature.collaborations.R as CollaborationsR
import net.alummahnow.feature.studio.R
import net.alummahnow.feature.studio.TITLE_TOO_LONG
import net.alummahnow.feature.studio.attempt
import net.alummahnow.feature.studio.studioMessage

data class EditForm(
    val title: String = "",
    val description: String = "",
    val isPublic: Boolean = true,
    val category: String? = null,
    val language: String? = null,
    val tags: TagInput = TagInput()
) {
    companion object {
        fun of(v: StudioVideo) = EditForm(v.title, v.description, v.isPublic, v.category, v.language, TagInput.of(v.tags))
    }
}

data class VideoEditUiState(
    val loading: Boolean = true,
    val original: EditForm? = null,
    val form: EditForm = EditForm(),
    val saving: Boolean = false,
    val saved: Boolean = false,
    @param:StringRes val error: Int? = null,
    /** The video as last read (its failure says whether it needs uploading again). */
    val video: StudioVideo? = null,
    /** Null where channels can't collaborate: the field isn't there. */
    val collaborators: CollaboratorsInput? = null,
    /** Null where this role can't schedule, and while a premiere holds the video. */
    val publishTime: PublishTimeInput? = null,
    /** Null where this role can't manage playlists. */
    val playlists: PlaylistsInput? = null
) {
    val dirty: Boolean get() = original != null && (original != form || collaborators?.isDirty == true)

    /** Leaving drops something typed or chosen here. */
    val hasUnsent: Boolean get() = dirty || publishTime?.picked != null || !playlists?.newName.isNullOrBlank()

    /** The video is being changed on the server: one change at a time. */
    val isWorking: Boolean get() = saving || publishTime?.busy == true

    /** The server's visibility is now [isPublic]; the form follows unless it was changed there. */
    internal fun withPublic(isPublic: Boolean): VideoEditUiState {
        val before = original ?: return this
        return copy(
            original = before.copy(isPublic = isPublic),
            form = if (form.isPublic == before.isPublic) form.copy(isPublic = isPublic) else form
        )
    }
}

/** A message about an action of its own on the page, with the playlist it names. */
data class EditNote(
    @param:StringRes val text: Int,
    val isError: Boolean = false,
    val playlist: StudioPlaylist? = null,
    val needsTerms: Boolean = false
)

/** What this role may change besides the video's details. */
data class EditRights(val schedule: Boolean = false, val playlists: Boolean = false)

class VideoEditViewModel(
    private val repository: StudioRepository,
    private val channelId: String,
    private val videoId: String,
    private val canEdit: Boolean = true,
    private val collaborations: CollaborationsRepository? = null,
    rights: EditRights = EditRights(),
    now: () -> Instant = Instant::now,
    zone: () -> ZoneId = ZoneId::systemDefault
) : ViewModel() {
    private val mutableState = MutableStateFlow(VideoEditUiState())
    val state: StateFlow<VideoEditUiState> = mutableState.asStateFlow()

    /** Null where this role can't. */
    val publishTime: EditPublishTime? =
        if (rights.schedule) EditPublishTime(repository, channelId, videoId, viewModelScope, mutableState, now, zone) else null
    val playlists: EditPlaylists? =
        if (rights.playlists) EditPlaylists(repository, channelId, videoId, viewModelScope, mutableState) else null
    private var loadJob: Job? = null
    private var saveJob: Job? = null
    private var collaboratorsJob: Job? = null

    init {
        load()
        playlists?.load()
    }

    fun load() {
        loadJob?.cancel()
        mutableState.update { it.copy(loading = true, error = null) }
        loadJob = viewModelScope.launch {
            attempt("studio", "video") { repository.video(videoId) }.fold(
                onSuccess = { v ->
                    mutableState.update { it.copy(loading = false, original = EditForm.of(v), form = EditForm.of(v), video = v) }
                    publishTime?.start(v)
                },
                onFailure = { e -> mutableState.update { it.copy(loading = false, error = e.studioMessage()) } }
            )
        }
    }

    /** Whether channels can collaborate here, as the features say; read again when that changes. */
    fun showCollaborators(isOn: Boolean) {
        val isShown = mutableState.value.collaborators != null
        if (isOn == isShown) return
        if (isOn) {
            loadCollaborators()
        } else {
            collaboratorsJob?.cancel()
            mutableState.update { it.copy(collaborators = null) }
        }
    }

    fun loadCollaborators() {
        val repository = collaborations ?: return
        collaboratorsJob?.cancel()
        mutableState.update { it.copy(collaborators = CollaboratorsInput(status = CollaboratorsInput.Status.LOADING)) }
        collaboratorsJob = viewModelScope.launch {
            val read = attempt("studio", "collaborators") { repository.collaborators(videoId, channelId) }
            mutableState.update { state ->
                state.copy(
                    collaborators = read.fold(
                        onSuccess = CollaboratorsInput::of,
                        onFailure = { e ->
                            if (e is StudioError.FeatureOff) null else CollaboratorsInput(status = CollaboratorsInput.Status.FAILED)
                        }
                    )
                )
            }
        }
    }

    fun updateCollaborators(change: (CollaboratorsInput) -> CollaboratorsInput) =
        mutableState.update { it.copy(collaborators = it.collaborators?.let(change), saved = false, error = null) }

    fun update(transform: (EditForm) -> EditForm) = mutableState.update { it.copy(form = transform(it.form), saved = false, error = null) }

    fun save() {
        if (!canEdit) return
        val s = mutableState.value
        if (s.isWorking || s.loading || saveJob?.isActive == true) return
        val o = s.original ?: return
        val f = s.form.copy(tags = s.form.tags.committed())
        // A blank title, one over the cap, or text that can't be a tag is refused, never cut (the field already says so).
        val refused = when {
            f.title.isBlank() -> R.string.studio_title_required
            VideoTitle.tooLong(f.title) -> TITLE_TOO_LONG
            f.tags.text.isNotEmpty() -> net.alummahnow.feature.tags.R.string.tags_left
            else -> null
        }
        if (refused != null) {
            mutableState.update { it.copy(form = f, error = refused) }
            return
        }
        // Only what changed is sent.
        val edit = VideoEdit(
            title = f.title.trim().takeIf { it != o.title },
            description = f.description.takeIf { it != o.description },
            isPublic = f.isPublic.takeIf { it != o.isPublic },
            category = if (f.category != o.category) f.category ?: VideoEdit.CLEAR else null,
            language = f.language?.takeIf { it != o.language },
            tags = f.tags.tags.takeIf { it != o.tags.tags }
        )
        mutableState.update { it.copy(form = f, saving = true, error = null) }
        saveJob = viewModelScope.launch {
            // With only the collaborators changed, the video itself is not sent.
            if (f != o || s.collaborators?.isDirty != true) {
                val v = attempt("studio", "save video") { repository.update(videoId, channelId, edit) }.getOrElse { e ->
                    mutableState.update { it.copy(saving = false, error = e.studioMessage()) }
                    return@launch
                }
                mutableState.update { it.copy(original = EditForm.of(v), form = EditForm.of(v), video = v) }
            }
            val error = saveCollaborators()
            mutableState.update { it.copy(saving = false, saved = error == null, error = error) }
        }
    }

    /** Sends the collaborators when they changed; the message to show when that didn't fully work. */
    private suspend fun saveCollaborators(): Int? {
        val input = mutableState.value.collaborators?.takeIf { it.isDirty } ?: return null
        val repository = collaborations ?: return null
        val revision = input.revision ?: return null
        return attempt("studio", "save collaborators") { repository.save(videoId, channelId, revision, input.choices) }.fold(
            onSuccess = { saved ->
                mutableState.update { it.copy(collaborators = input.afterSave(saved.collaborators, saved.refused)) }
                CollaborationsR.string.collab_not_invited.takeIf { saved.refused.isNotEmpty() }
            },
            onFailure = { e ->
                if ((e as? StudioError.CollaborationRefused)?.reason == CollaborationRefusal.CHANGED_ELSEWHERE) {
                    attempt("studio", "collaborators") { repository.collaborators(videoId, channelId) }
                        .onSuccess { now -> mutableState.update { it.copy(collaborators = input.onto(now)) } }
                }
                CollaborationsR.string.collab_action_failed
            }
        )
    }
}
