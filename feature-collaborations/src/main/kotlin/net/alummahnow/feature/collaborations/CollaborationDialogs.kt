package net.alummahnow.feature.collaborations

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import net.alummahnow.core.bridge.studio.Collaboration
import net.alummahnow.core.bridge.studio.CollaborationPreview
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.ownDirection
import net.alummahnow.design.theme.FanousTokens

/** An invitation's video, to watch before answering, with the answer under it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PreviewSheet(
    item: Collaboration,
    state: CollaborationsUiState,
    actions: CollaborationsActions,
    onDecline: () -> Unit,
    player: @Composable (CollaborationPreview, Map<String, String>) -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = actions.onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer
    ) {
        PreviewSheetContent(item, state.preview, state.busy != null, { actions.onAccept(item) }, onDecline, player)
    }
}

@Composable
internal fun PreviewSheetContent(
    item: Collaboration,
    preview: PreviewState,
    isBusy: Boolean,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    player: @Composable (CollaborationPreview, Map<String, String>) -> Unit
) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
            .padding(horizontal = FanousTokens.Spacing.lg).padding(bottom = FanousTokens.Spacing.lg).testTag("collab-preview"),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
    ) {
        Text(
            item.item?.localizedTitle(currentLocale().language) ?: stringResource(R.string.collab_no_item),
            Modifier.fillMaxWidth().semantics { heading() },
            style = MaterialTheme.typography.titleLarge.ownDirection(),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Box(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(Color.Black).aspectRatio(16f / 9f),
            contentAlignment = Alignment.Center
        ) {
            if (preview is PreviewState.Loaded && preview.preview.playUrl != null) {
                player(preview.preview, preview.captions)
            } else {
                val text = when (preview) {
                    PreviewState.Loading -> R.string.collab_loading
                    PreviewState.Failed -> R.string.collab_no_item
                    is PreviewState.Loaded -> R.string.collab_not_ready
                }
                Text(
                    stringResource(text),
                    Modifier.padding(FanousTokens.Spacing.lg).semantics { liveRegion = LiveRegionMode.Polite },
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
            }
        }
        OwnerLine(item.ownerChannel, R.string.collab_invited_by)
        Help(stringResource(R.string.collab_invitations_help))
        if (item.canAnswer) {
            Row(horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)) {
                AnswerButtons(item, isBusy, onAccept, onDecline, Modifier.weight(1f))
            }
        } else {
            Help(stringResource(R.string.collab_owner_decides))
        }
    }
}

/** Asks before declining, with the choice to take no more invitations from that channel. */
@Composable
internal fun DeclineDialog(item: Collaboration, onDecline: (Boolean) -> Unit, onDismiss: () -> Unit) {
    var refuse by remember { mutableStateOf(false) }
    val title = stringResource(R.string.collab_decline_title)
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(horizontal = 24.dp).widthIn(max = 420.dp).semantics {
            paneTitle = title
        }.testTag("collab-decline-dialog"),
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg)) {
                Text(aunString(R.string.collab_decline_body, isolate(item.ownerChannel.label(currentLocale().language))))
                Row(
                    Modifier.fillMaxWidth().toggleable(refuse, role = Role.Switch) { refuse = it }.testTag("collab-refuse"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.collab_refuse_channel), style = MaterialTheme.typography.titleSmall)
                        Help(stringResource(R.string.collab_refuse_help))
                    }
                    Switch(checked = refuse, onCheckedChange = null)
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(DesignR.string.aun_cancel)) } },
        confirmButton = {
            TextButton(onClick = { onDecline(refuse) }, modifier = Modifier.testTag("collab-decline-confirm")) {
                Text(stringResource(R.string.collab_decline))
            }
        }
    )
}
