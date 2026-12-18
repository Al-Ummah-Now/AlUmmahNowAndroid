package net.alummahnow.viewer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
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
import kotlinx.coroutines.launch
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.feature.viewer.R as ViewerR
import net.alummahnow.feature.viewer.comments.ComposerAvatar
import net.alummahnow.feature.viewer.comments.ComposerIdentity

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
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!busy) dismiss() },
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
                if (failed) Text(stringResource(ViewerR.string.viewer_error_generic))
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && (initial == null || content.isNotBlank()), onClick = {
                busy = true
                scope.launch {
                    runCatching { submit(content.trim()) }.onSuccess { complete() }.onFailure { failed = true }
                    busy = false
                }
            }) { Text(stringResource(if (initial == null) ViewerR.string.viewer_comment_delete else ViewerR.string.viewer_save_edit)) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = dismiss) { Text(stringResource(ViewerR.string.viewer_cancel)) } }
    )
}
