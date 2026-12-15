package net.alummahnow.feature.viewer.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.viewer.AvatarImage
import net.alummahnow.core.bridge.viewer.LocalText
import net.alummahnow.core.bridge.viewer.ProfileEdit
import net.alummahnow.core.bridge.viewer.ProfileImage
import net.alummahnow.core.bridge.viewer.ViewerProfile
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.feature.viewer.R
import net.alummahnow.feature.viewer.ViewerNotice
import net.alummahnow.feature.viewer.noticeFor

/** The language being edited: each text has an English and an Arabic entry, one of them is enough. */
enum class EditLanguage { EN, AR }

/** The profile's texts, as the web's editor lists them. */
enum class ProfileField { FIRST_NAME, LAST_NAME, DISPLAY_NAME, BIO }

/** What the editor holds: the four texts in both languages and the timezone. */
data class ProfileDraft(val texts: Map<ProfileField, LocalText>, val timezone: String) {
    fun text(field: ProfileField): LocalText = texts[field] ?: LocalText()

    fun value(field: ProfileField, language: EditLanguage): String =
        text(field).let { if (language == EditLanguage.AR) it.ar else it.en }

    companion object {
        fun from(profile: ViewerProfile, fallbackTimezone: String) = ProfileDraft(
            mapOf(
                ProfileField.FIRST_NAME to profile.firstNameText,
                ProfileField.LAST_NAME to profile.lastNameText,
                ProfileField.DISPLAY_NAME to profile.displayNameText,
                ProfileField.BIO to profile.bioText
            ),
            profile.timezone ?: fallbackTimezone
        )
    }
}

data class ProfileState(
    val loading: Boolean = true,
    val failed: Boolean = false,
    val profile: ViewerProfile? = null,
    val saved: ProfileDraft? = null,
    val draft: ProfileDraft? = null,
    val language: EditLanguage = EditLanguage.EN,
    val saving: Boolean = false,
    val justSaved: Boolean = false,
    /** A picture being uploaded or removed. */
    val busyImage: ProfileImage? = null
) {
    /** The texts changed in [language] (the web marks them). */
    fun changed(field: ProfileField, language: EditLanguage = this.language): Boolean {
        val s = saved ?: return false
        val d = draft ?: return false
        return s.value(field, language).trim() != d.value(field, language).trim()
    }

    val timezoneChanged: Boolean get() = saved != null && draft != null && saved.timezone != draft.timezone

    val canSave: Boolean
        get() = !saving &&
            (
                timezoneChanged || ProfileField.entries.any { f -> EditLanguage.entries.any { changed(f, it) } }
                )
}

/**
 * The website's profile editor (`/profile/edit`): names and bio in English and Arabic, the timezone, the profile
 * photo and the cover. The email and the handle are shown, not edited (the sign-in account owns them).
 */
class ProfileViewModel(
    private val repository: ViewerRepository,
    private val fallbackTimezone: String,
    startLanguage: EditLanguage
) : ViewModel() {
    private val mutableState = MutableStateFlow(ProfileState(language = startLanguage))
    val state: StateFlow<ProfileState> = mutableState.asStateFlow()
    private val noticeChannel = Channel<ViewerNotice>(Channel.BUFFERED)
    val notices: Flow<ViewerNotice> = noticeChannel.receiveAsFlow()

    /** The saved profile, each time it changes: the app's header shows its name and photo. */
    private val savedChannel = Channel<ViewerProfile>(Channel.CONFLATED)
    val savedProfile: Flow<ViewerProfile> = savedChannel.receiveAsFlow()

    init {
        load()
    }

    fun load() {
        mutableState.update { it.copy(loading = true, failed = false) }
        viewModelScope.launch {
            runCatching { repository.profile() }
                .onSuccess { profile ->
                    val draft = ProfileDraft.from(profile, fallbackTimezone)
                    mutableState.update { it.copy(loading = false, profile = profile, saved = draft, draft = draft) }
                }
                .onFailure { e ->
                    noticeFor(e, "profile")
                    mutableState.update { it.copy(loading = false, failed = true) }
                }
        }
    }

    fun setLanguage(language: EditLanguage) = mutableState.update { it.copy(language = language) }

    fun edit(field: ProfileField, value: String) = mutableState.update { s ->
        val draft = s.draft ?: return@update s
        val old = draft.text(field)
        val text = if (s.language == EditLanguage.AR) old.copy(ar = value) else old.copy(en = value)
        s.copy(draft = draft.copy(texts = draft.texts + (field to text)), justSaved = false)
    }

    fun setTimezone(zone: String) = mutableState.update { s ->
        s.copy(draft = s.draft?.copy(timezone = zone), justSaved = false)
    }

    fun save() {
        val s = mutableState.value
        val draft = s.draft ?: return
        if (!s.canSave) return
        mutableState.update { it.copy(saving = true) }
        val edit = ProfileEdit(
            displayName = draft.text(ProfileField.DISPLAY_NAME),
            firstName = draft.text(ProfileField.FIRST_NAME),
            lastName = draft.text(ProfileField.LAST_NAME),
            bio = draft.text(ProfileField.BIO),
            timezone = draft.timezone
        )
        viewModelScope.launch {
            runCatching { repository.updateProfile(edit) }
                .onSuccess { profile ->
                    val saved = ProfileDraft.from(profile, draft.timezone)
                    mutableState.update { it.copy(saving = false, profile = profile, saved = saved, draft = saved, justSaved = true) }
                    savedChannel.send(profile)
                    noticeChannel.send(ViewerNotice.Plain(R.string.viewer_profile_saved))
                }
                .onFailure { e ->
                    mutableState.update { it.copy(saving = false) }
                    noticeChannel.send(noticeFor(e, "profile_save"))
                }
        }
    }

    /** A cropped picture (JPEG from the crop screen) goes up; the profile it answers with replaces this one. */
    fun upload(kind: ProfileImage, bytes: ByteArray, mimeType: String = "image/jpeg") {
        if (mutableState.value.busyImage != null) return
        if (bytes.size > AvatarImage.MAX_BYTES || mimeType !in AvatarImage.TYPES) {
            noticeChannel.trySend(ViewerNotice.Plain(R.string.viewer_profile_image_too_big))
            return
        }
        imageCall(kind, "profile_upload") { repository.uploadImage(kind, AvatarImage(bytes, mimeType)) }
    }

    fun remove(kind: ProfileImage) = imageCall(kind, "profile_remove") { repository.removeImage(kind) }

    private fun imageCall(kind: ProfileImage, action: String, call: suspend () -> ViewerProfile) {
        if (mutableState.value.busyImage != null) return
        mutableState.update { it.copy(busyImage = kind) }
        viewModelScope.launch {
            runCatching { call() }
                .onSuccess { profile ->
                    // Only the pictures: unsaved text edits stay in the draft.
                    mutableState.update { s ->
                        s.copy(
                            busyImage = null,
                            profile =
                            s.profile?.copy(avatarUrl = profile.avatarUrl, coverUrl = profile.coverUrl) ?: profile
                        )
                    }
                    mutableState.value.profile?.let { savedChannel.send(it) }
                }
                .onFailure { e ->
                    mutableState.update { it.copy(busyImage = null) }
                    noticeChannel.send(noticeFor(e, action))
                }
        }
    }

    /** The picture picked could not be read or cropped. */
    fun imageUnreadable() {
        noticeChannel.trySend(ViewerNotice.Plain(R.string.viewer_profile_image_unreadable))
    }
}
