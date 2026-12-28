package net.alummahnow.design.components

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import net.alummahnow.design.R

/**
 * In-app confirmation for destructive actions (never a system prompt). Cancel takes focus first, so
 * TalkBack and keyboard users land on the safe choice; the destructive button uses the error colour.
 */
@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = true
) {
    val cancelFocus = remember { FocusRequester() }
    val tv = isTelevision()
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .padding(horizontal = 24.dp)
            .widthIn(max = 420.dp)
            .semantics { paneTitle = title }
            .testTag("confirm-dialog"),
        // A title can carry a video's title (up to 1,000 characters): a few lines, then "…", so the buttons stay on screen.
        title = { Text(title, maxLines = TITLE_LINES, overflow = TextOverflow.Ellipsis) },
        text = { Text(message) },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.focusRequester(
                    cancelFocus
                ).then(if (tv) Modifier.focusRing(CircleShape) else Modifier).testTag("confirm-cancel")
            ) { Text(stringResource(R.string.aun_cancel)) }
            // Here, in the dialog's own window: from outside it can come before the button is there
            LaunchedEffect(Unit) { runCatching { cancelFocus.requestFocus() } }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.then(if (tv) Modifier.focusRing(CircleShape) else Modifier).testTag("confirm-ok"),
                colors = if (destructive) {
                    ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                } else {
                    ButtonDefaults.textButtonColors()
                }
            ) { Text(confirmLabel) }
        }
    )
}

/** Lines the dialog title gets before it ends with "…". */
private const val TITLE_LINES = 4
