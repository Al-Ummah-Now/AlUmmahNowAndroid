package net.alummahnow.viewer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.feature.viewer.R as ViewerR
import net.alummahnow.feature.viewer.SendPause
import net.alummahnow.feature.viewer.comments.ComposerAvatar
import net.alummahnow.feature.viewer.comments.ComposerIdentity
import net.alummahnow.feature.viewer.noticeFor

@Composable
internal fun ViewerPostDialog(
    title: Int,
    initial: String?,
    dismiss: () -> Unit,
    submit: suspend (String) -> Unit,
    complete: () -> Unit,
    identity: ComposerIdentity? = null
) {
    var content by remember { mutableStateOf(initial.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    val pause = remember { SendPause() }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!busy) dismiss() },
        // Its own width, as the profile form has: a text field in a dialog of the platform's width never settles in tests
        // A tap beside the dialog does not throw away what was typed
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = content == initial.orEmpty()),
        modifier = Modifier.padding(FanousTokens.Spacing.lg).widthIn(max = 420.dp),
        title = { Text(stringResource(title)) },
        text = {
            Column {
                if (initial != null) {
                    // The post goes under the identity chosen in "Acting as": only its avatar, no picker here
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
                    ) {
                        identity?.let { ComposerAvatar(it) }
                        OutlinedTextField(
                            content,
                            { if (it.length <= 5000) content = it },
                            enabled = !busy,
                            modifier = Modifier.weight(1f).testTag("post-field")
                        )
                    }
                }
                error?.let {
                    Text(
                        stringResource(it),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .padding(top = FanousTokens.Spacing.sm)
                            .semantics { liveRegion = LiveRegionMode.Polite }
                            .testTag("post-error")
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && (initial == null || content.isNotBlank()), onClick = {
                if (pause.isOn) return@TextButton
                busy = true
                error = null
                scope.launch {
                    runCatching { submit(content.trim()) }.onSuccess { complete() }.onFailure { e ->
                        pause.begins(e)
                        error = noticeFor(e, "post_send").text
                    }
                    busy = false
                }
            }) { Text(stringResource(if (initial == null) ViewerR.string.viewer_comment_delete else ViewerR.string.viewer_save_edit)) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = dismiss) { Text(stringResource(ViewerR.string.viewer_cancel)) } }
    )
}
