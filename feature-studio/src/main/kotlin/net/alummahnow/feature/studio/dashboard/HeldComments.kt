package net.alummahnow.feature.studio.dashboard

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import net.alummahnow.core.bridge.studio.CommentReportReason
import net.alummahnow.core.bridge.studio.HeldComment
import net.alummahnow.design.components.ConfirmDialog
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.numberLabel
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.feature.studio.R

private enum class CommentDialog { REMOVE, REPORT, HIDE }

@Composable
internal fun HeldCommentRows(
    comments: List<HeldComment>,
    pending: Set<String>,
    changed: Set<String>,
    loadingMore: Boolean,
    onAction: (String, HeldCommentAction) -> Unit
) {
    var dialog by remember { mutableStateOf<Pair<String, CommentDialog>?>(null) }
    comments.forEach { comment ->
        val enabled = !loadingMore && comment.id !in pending
        HorizontalDivider()
        Text(
            comment.authorName.ifBlank {
                stringResource(R.string.studio_held_unknown_author)
            },
            style = MaterialTheme.typography.titleSmall
        )
        HeldCommentText(comment, changed = comment.id in changed)
        if (comment.platformHold) Text(stringResource(R.string.studio_held_platform_hold))
        if (comment.id in pending) Text(stringResource(R.string.studio_held_pending))
        FlowRow {
            if (comment.canModerate) {
                FanousButton(stringResource(R.string.studio_held_approve), {
                    onAction(comment.id, HeldCommentAction.Approve)
                }, Modifier.testTag("held-approve-${comment.id}"), kind = FanousButtonKind.Ghost, enabled = enabled)
                if (comment.publicText != null) {
                    FanousButton(stringResource(R.string.studio_held_keep_text), {
                        onAction(comment.id, HeldCommentAction.KeepText)
                    }, Modifier.testTag("held-keep-text-${comment.id}"), kind = FanousButtonKind.Ghost, enabled = enabled)
                }
                FanousButton(stringResource(R.string.studio_held_remove), {
                    dialog = comment.id to CommentDialog.REMOVE
                }, kind = FanousButtonKind.Ghost, enabled = enabled)
            }
            FanousButton(stringResource(R.string.studio_held_report), {
                dialog = comment.id to CommentDialog.REPORT
            }, kind = FanousButtonKind.Ghost, enabled = enabled)
            if (comment.authorId != null) {
                FanousButton(
                    stringResource(R.string.studio_held_hide),
                    {
                        dialog = comment.id to CommentDialog.HIDE
                    },
                    kind = FanousButtonKind.Ghost,
                    enabled = enabled &&
                        comments.none {
                            it.authorId == comment.authorId && it.id in pending
                        },
                    wrap = true
                )
            }
        }
    }
    dialog?.let { (id, choice) ->
        val comment = comments.firstOrNull { it.id == id }
        if (comment != null && id !in pending) {
            val dismiss = { dialog = null }
            if (choice == CommentDialog.REPORT) {
                ReportCommentDialog(dismiss) { action ->
                    dismiss()
                    onAction(id, action)
                }
            } else {
                val hide = choice == CommentDialog.HIDE
                val label = if (hide) R.string.studio_held_hide else R.string.studio_held_remove
                ConfirmDialog(
                    title = stringResource(label),
                    message = stringResource(if (hide) R.string.studio_held_hide_prompt else R.string.studio_held_remove_prompt),
                    confirmLabel = stringResource(label),
                    onConfirm = {
                        dismiss()
                        onAction(id, if (hide) HeldCommentAction.HideAuthor else HeldCommentAction.Remove)
                    },
                    onDismiss = dismiss
                )
            }
        }
    }
}

/** The waiting text; for a changed comment also the one everyone sees now, and whether it changed under the creator. */
@Composable
private fun HeldCommentText(comment: HeldComment, changed: Boolean) {
    val colors = LocalFanous.current.colors
    val note = MaterialTheme.typography.bodySmall
    if (changed) {
        Text(
            stringResource(R.string.studio_held_text_changed_row),
            Modifier.testTag("held-text-changed-${comment.id}"),
            style = note,
            color = colors.errorText.color
        )
    }
    if (comment.publicText != null) {
        Text(stringResource(R.string.studio_held_edit), style = note, color = colors.textSecondary.color)
    }
    // Approving a change means having read it, so a changed text is whole from the start.
    CommentText(comment.text, "held-text-${comment.id}", whole = changed || comment.publicText != null)
    comment.publicText?.let { public ->
        Text(stringResource(R.string.studio_held_public_text), style = note, color = colors.textSecondary.color)
        CommentText(public, "held-public-text-${comment.id}", color = colors.textSecondary.color)
    }
}

/** A comment's first lines, with the rest one press away when there is more. [whole] shows all of it from the start. */
@Composable
private fun CommentText(text: String, tag: String, whole: Boolean = false, color: Color = Color.Unspecified) {
    var open by rememberSaveable(tag) { mutableStateOf(false) }
    var hasMore by remember(text) { mutableStateOf(false) }
    val short = !whole && !open
    Text(
        text,
        Modifier.testTag(tag),
        color = color,
        maxLines = if (short) COMMENT_LINES else Int.MAX_VALUE,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { if (short) hasMore = it.hasVisualOverflow }
    )
    if (!whole && hasMore) {
        FanousButton(
            stringResource(if (open) R.string.studio_held_text_less else R.string.studio_held_text_more),
            { open = !open },
            Modifier.testTag("$tag-more"),
            kind = FanousButtonKind.Ghost
        )
    }
}

@Composable
private fun ReportCommentDialog(onDismiss: () -> Unit, onReport: (HeldCommentAction.Report) -> Unit) {
    var reason by remember { mutableStateOf<CommentReportReason?>(null) }
    var details by remember { mutableStateOf("") }
    val title = stringResource(R.string.studio_held_report)
    AlertDialog(
        onDismissRequest = onDismiss,
        // A tap beside the dialog does not throw away what was typed
        properties = DialogProperties(dismissOnClickOutside = details.isBlank()),
        modifier = Modifier.semantics { paneTitle = title },
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.studio_held_reason))
                Column(Modifier.selectableGroup()) {
                    CommentReportReason.entries.forEach { option ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(
                                selected = reason == option,
                                role = Role.RadioButton,
                                onClick = { reason = option }
                            ),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = reason == option, onClick = null)
                            Text(stringResource(option.label))
                        }
                    }
                }
                OutlinedTextField(
                    value = details,
                    onValueChange = { details = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.studio_held_details)) },
                    isError = details.length > REPORT_DETAILS_LIMIT,
                    supportingText = if (details.length > REPORT_DETAILS_LIMIT) {
                        { Text(aunString(R.string.studio_held_details_limit, numberLabel(REPORT_DETAILS_LIMIT.toLong()))) }
                    } else {
                        null
                    },
                    minLines = 2,
                    maxLines = 4
                )
            }
        },
        dismissButton = { CancelCommentDialog(onDismiss) },
        confirmButton = {
            FanousButton(stringResource(R.string.studio_held_send), {
                reason?.let { onReport(HeldCommentAction.Report(it, details.trim().ifEmpty { null })) }
            }, kind = FanousButtonKind.Primary, enabled = reason != null && details.length <= REPORT_DETAILS_LIMIT)
        }
    )
}

@Composable
private fun CancelCommentDialog(onDismiss: () -> Unit) {
    FanousButton(stringResource(net.alummahnow.design.R.string.aun_cancel), onDismiss, kind = FanousButtonKind.Ghost)
}

private const val REPORT_DETAILS_LIMIT = 5_000
private const val COMMENT_LINES = 4

private val CommentReportReason.label: Int
    get() = when (this) {
        CommentReportReason.CHILD_SAFETY -> R.string.studio_held_child_safety
        CommentReportReason.INAPPROPRIATE -> R.string.studio_held_inappropriate
        CommentReportReason.SPAM -> R.string.studio_held_spam
        CommentReportReason.HARASSMENT -> R.string.studio_held_harassment
        CommentReportReason.COPYRIGHT -> R.string.studio_held_copyright
        CommentReportReason.MISINFORMATION -> R.string.studio_held_misinformation
        CommentReportReason.OTHER -> R.string.studio_held_other
    }
