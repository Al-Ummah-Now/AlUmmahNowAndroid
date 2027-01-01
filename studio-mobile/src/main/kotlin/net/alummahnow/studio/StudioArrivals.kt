package net.alummahnow.studio

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import net.alummahnow.core.bridge.links.StudioHandOff
import net.alummahnow.core.bridge.studio.StudioAccount
import net.alummahnow.design.components.ConfirmDialog
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.isolate
import net.alummahnow.feature.collaborations.R as CollaborationsR
import net.alummahnow.feature.editor.EditorViewModel
import net.alummahnow.feature.studio.R as StudioR
import net.alummahnow.feature.upload.UploadViewModel

/**
 * What the viewer app asks for in [this] intent. Null when it is an old one that Recents starts the app with again: it was
 * answered then, and must not change the account or open Upload a second time.
 */
internal fun Intent.studioHandOff(): StudioHandOff? {
    if (flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
    val url = dataString ?: return null
    return StudioHandOff(url, getStringExtra(StudioHandOff.EXTRA_ACCOUNT), getBooleanExtra(StudioHandOff.EXTRA_UPLOAD, false))
}

/** Work that is not saved yet: a link, or the person, that would close it waits for the answer to "Discard changes?". */
internal enum class UnsavedWork(val title: Int, val body: Int, val discard: Int) {
    VIDEO(StudioR.string.studio_discard_title, StudioR.string.studio_discard_body, StudioR.string.studio_discard),
    COLLABORATION_SETTINGS(
        CollaborationsR.string.collab_discard_title,
        CollaborationsR.string.collab_discard_body,
        CollaborationsR.string.collab_discard
    ),
    UPLOAD(StudioR.string.studio_discard_title, R.string.studio_discard_upload, StudioR.string.studio_discard),
    EDITOR(StudioR.string.studio_discard_title, R.string.studio_discard_editor, StudioR.string.studio_discard)
}

/**
 * The upload form and the video editor of one channel, once they were opened. They are kept while another tab is on screen,
 * and end with the channel's other view models when Studio goes to another channel or account.
 */
internal class ChannelDrafts : ViewModel() {
    var upload by mutableStateOf<UploadViewModel?>(null)
    var editor by mutableStateOf<EditorViewModel?>(null)
}

/** What of this channel would be lost if Studio left it now. */
@Composable
internal fun ChannelDrafts.unsavedWork(): List<UnsavedWork> {
    val hasUpload = upload?.let { model -> isTrue(model.state) { it.hasUnsent } } == true
    val hasEdit = editor?.let { model -> isTrue(model.state) { it.hasEdit } } == true
    return listOfNotNull(UnsavedWork.UPLOAD.takeIf { hasUpload }, UnsavedWork.EDITOR.takeIf { hasEdit })
}

/** Drawn again only when the answer changes, not at every step of an upload or a playhead. */
@Composable
private fun <T> isTrue(state: StateFlow<T>, test: (T) -> Boolean): Boolean = key(state) {
    val answers = remember { state.map(test).distinctUntilChanged() }
    val now = remember { test(state.value) }
    answers.collectAsStateWithLifecycle(now).value
}

/** The page says with this whether it has such [work], for as long as it is open. */
@Composable
internal fun TellUnsaved(work: UnsavedWork?, tell: (UnsavedWork?) -> Unit) {
    DisposableEffect(work) {
        tell(work)
        onDispose { tell(null) }
    }
}

/** The person chose something that closes the channel, and would lose [work] by it: [go] does it. */
internal class Leaving(val work: List<UnsavedWork>, val go: () -> Unit)

/** Says everything that would be lost. */
@Composable
internal fun DiscardWorkDialog(work: List<UnsavedWork>, onDiscard: () -> Unit, onStay: () -> Unit) = ConfirmDialog(
    title = stringResource(work.first().title),
    message = work.map { stringResource(it.body) }.joinToString("\n"),
    confirmLabel = stringResource(work.first().discard),
    onConfirm = onDiscard,
    onDismiss = onStay
)

/** Any app, and any web page, can send what the viewer app sends: the account changes only when the person says so. */
@Composable
internal fun SwitchAccountDialog(from: StudioAccount, to: StudioAccount, onSwitch: () -> Unit, onStay: () -> Unit) = ConfirmDialog(
    title = aunString(R.string.studio_switch_title, isolate(to.label)),
    message = aunString(R.string.studio_switch_body, isolate(from.label)),
    confirmLabel = stringResource(R.string.studio_switch),
    onConfirm = onSwitch,
    onDismiss = onStay,
    destructive = false
)
