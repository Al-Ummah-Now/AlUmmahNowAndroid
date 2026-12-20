package net.alummahnow.feature.studio.edit

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.model.VideoTitle
import net.alummahnow.core.bridge.studio.StudioRepository
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.core.bridge.studio.VideoEdit
import net.alummahnow.feature.studio.R
import net.alummahnow.feature.studio.TITLE_TOO_LONG
import net.alummahnow.feature.studio.attempt
import net.alummahnow.feature.studio.content.tags
import net.alummahnow.feature.studio.studioMessage

data class EditForm(
    val title: String = "",
    val description: String = "",
    val isPublic: Boolean = true,
    val category: String? = null,
    val language: String? = null,
    val tagsText: String = ""
) {
    companion object {
        fun of(v: StudioVideo) = EditForm(v.title, v.description, v.isPublic, v.category, v.language, v.tags.joinToString(", "))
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
    val video: StudioVideo? = null
) {
    val dirty: Boolean get() = original != null && original != form
}

class VideoEditViewModel(
    private val repository: StudioRepository,
    private val channelId: String,
    private val videoId: String,
    private val canEdit: Boolean = true
) : ViewModel() {
    private val mutableState = MutableStateFlow(VideoEditUiState())
    val state: StateFlow<VideoEditUiState> = mutableState.asStateFlow()
    private var loadJob: Job? = null
    private var saveJob: Job? = null

    init {
        load()
    }

    fun load() {
        loadJob?.cancel()
        mutableState.update { it.copy(loading = true, error = null) }
        loadJob = viewModelScope.launch {
            attempt("studio", "video") { repository.video(videoId) }.fold(
                onSuccess = { v ->
                    mutableState.update { VideoEditUiState(loading = false, original = EditForm.of(v), form = EditForm.of(v), video = v) }
                },
                onFailure = { e -> mutableState.update { it.copy(loading = false, error = e.studioMessage()) } }
            )
        }
    }

    fun update(transform: (EditForm) -> EditForm) = mutableState.update { it.copy(form = transform(it.form), saved = false, error = null) }

    fun save() {
        if (!canEdit) return
        val s = mutableState.value
        if (s.saving || s.loading || saveJob?.isActive == true) return
        val o = s.original ?: return
        val f = s.form
        // A blank title, or one over the cap, is refused, never cut (the field already says so).
        val refused = when {
            f.title.isBlank() -> R.string.studio_title_required
            VideoTitle.tooLong(f.title) -> TITLE_TOO_LONG
            else -> null
        }
        if (refused != null) {
            mutableState.update { it.copy(error = refused) }
            return
        }
        // Only what changed is sent.
        val edit = VideoEdit(
            title = f.title.trim().takeIf { it != o.title },
            description = f.description.takeIf { it != o.description },
            isPublic = f.isPublic.takeIf { it != o.isPublic },
            category = if (f.category != o.category) f.category ?: VideoEdit.CLEAR else null,
            language = f.language?.takeIf { it != o.language },
            tags = tags(f.tagsText).takeIf { it != tags(o.tagsText) }
        )
        mutableState.update { it.copy(saving = true, error = null) }
        saveJob = viewModelScope.launch {
            attempt("studio", "save video") { repository.update(videoId, channelId, edit) }.fold(
                onSuccess = { v ->
                    mutableState.update {
                        VideoEditUiState(loading = false, original = EditForm.of(v), form = EditForm.of(v), saved = true, video = v)
                    }
                },
                onFailure = { e -> mutableState.update { it.copy(saving = false, error = e.studioMessage()) } }
            )
        }
    }
}
