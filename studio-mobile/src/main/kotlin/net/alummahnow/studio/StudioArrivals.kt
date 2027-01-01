package net.alummahnow.studio

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.res.stringResource
import net.alummahnow.core.bridge.links.StudioHandOff
import net.alummahnow.core.bridge.studio.StudioAccount
import net.alummahnow.design.components.ConfirmDialog
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.isolate
import net.alummahnow.feature.collaborations.R as CollaborationsR
import net.alummahnow.feature.studio.R as StudioR

/**
 * What the viewer app asks for in [this] intent. Null when it is an old one that Recents starts the app with again: it was
 * answered then, and must not change the account or open Upload a second time.
 */
internal fun Intent.studioHandOff(): StudioHandOff? {
    if (flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
    val url = dataString ?: return null
    return StudioHandOff(url, getStringExtra(StudioHandOff.EXTRA_ACCOUNT), getBooleanExtra(StudioHandOff.EXTRA_UPLOAD, false))
}

/** Changes on the open page that are not saved yet: what a link opens waits for the answer to "Discard changes?". */
internal enum class UnsavedWork(val title: Int, val body: Int, val discard: Int) {
    VIDEO(StudioR.string.studio_discard_title, StudioR.string.studio_discard_body, StudioR.string.studio_discard),
    COLLABORATION_SETTINGS(
        CollaborationsR.string.collab_discard_title,
        CollaborationsR.string.collab_discard_body,
        CollaborationsR.string.collab_discard
    )
}

/** The page says with this whether it has such [work], for as long as it is open. */
@Composable
internal fun TellUnsaved(work: UnsavedWork?, tell: (UnsavedWork?) -> Unit) {
    DisposableEffect(work) {
        tell(work)
        onDispose { tell(null) }
    }
}

@Composable
internal fun LinkDiscardDialog(work: UnsavedWork, onDiscard: () -> Unit, onStay: () -> Unit) = ConfirmDialog(
    title = stringResource(work.title),
    message = stringResource(work.body),
    confirmLabel = stringResource(work.discard),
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
