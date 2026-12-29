package net.alummahnow.feature.studio.edit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.ZoneId
import java.time.ZonedDateTime
import net.alummahnow.core.bridge.studio.StudioPlaylist
import net.alummahnow.design.components.ConfirmDialog
import net.alummahnow.design.components.DateTimeDialogs
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FanousMaterialKind
import net.alummahnow.design.components.fanousMaterial
import net.alummahnow.design.components.publishTimeText
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.ownDirection
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.feature.studio.R
import net.alummahnow.feature.studio.studioText

/** [onTerms] opens the Creator Terms the server asked for. */
class PublishTimeActions(
    val suggested: () -> ZonedDateTime,
    val onPick: (ZonedDateTime) -> Unit = {},
    val onNotify: (Boolean) -> Unit = {},
    val onSubmit: () -> Unit = {},
    val onCancel: () -> Unit = {},
    val onPublishNow: () -> Unit = {},
    val onTerms: () -> Unit = {},
    val zone: ZoneId = ZoneId.systemDefault()
) {
    companion object {
        fun of(edit: EditPublishTime, onTerms: () -> Unit) = PublishTimeActions(
            edit::suggested,
            edit::pick,
            edit::notifySubscribers,
            edit::submit,
            edit::cancel,
            edit::publishNow,
            onTerms
        )
    }
}

class PlaylistsActions(
    /** The video's id, which its playlists list. */
    val videoId: String,
    val onToggle: (String) -> Unit = {},
    val onName: (String) -> Unit = {},
    val onCreate: () -> Unit = {},
    val onRetry: () -> Unit = {}
) {
    companion object {
        fun of(edit: EditPlaylists) = PlaylistsActions(edit.videoId, edit::toggle, edit::name, edit::create, edit::load)
    }
}

/** "Schedule Publication": a public video says how, a private one has its time and buttons. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PublishTimeSection(state: VideoEditUiState, input: PublishTimeInput, actions: PublishTimeActions) {
    var isPicking by remember { mutableStateOf(false) }
    var isCanceling by remember { mutableStateOf(false) }
    Section(stringResource(R.string.studio_schedule_title), "edit-schedule") {
        if (state.form.isPublic && input.schedule == null) {
            Text(stringResource(R.string.studio_schedule_public), Modifier.testTag("edit-schedule-public"))
            Hint(stringResource(R.string.studio_schedule_public_help))
        } else {
            val isEnabled = !state.isWorking
            val at = input.at(actions.zone)
            Column {
                val isSet = input.schedule != null && input.picked == null
                Text(
                    stringResource(if (isSet) R.string.studio_schedule_for else R.string.studio_schedule_at),
                    style = MaterialTheme.typography.labelLarge
                )
                Text(
                    at?.let { AunFormat.dateTime(it, currentLocale()) } ?: stringResource(R.string.studio_schedule_none),
                    modifier = Modifier.testTag("edit-schedule-time")
                )
                Hint(aunString(R.string.studio_schedule_zone, isolate((at?.zone ?: actions.zone).id)))
                if (input.schedule?.isPublishing == true) Hint(stringResource(R.string.studio_schedule_publishing))
            }
            if (input.schedule?.isPublishing != true) {
                FanousButton(
                    stringResource(if (at == null) R.string.studio_schedule_choose else R.string.studio_schedule_change),
                    { isPicking = true },
                    enabled = isEnabled,
                    wrap = true,
                    modifier = Modifier.testTag("edit-schedule-choose")
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .toggleable(input.notifySubscribers, isEnabled, Role.Switch, onValueChange = actions.onNotify)
                        .testTag("edit-schedule-notify"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
                ) {
                    Text(stringResource(R.string.studio_schedule_notify), Modifier.weight(1f))
                    Switch(input.notifySubscribers, onCheckedChange = null, enabled = isEnabled)
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
                ) {
                    FanousButton(
                        stringResource(if (input.schedule == null) R.string.studio_schedule_submit else R.string.studio_schedule_update),
                        actions.onSubmit,
                        kind = FanousButtonKind.Primary,
                        enabled = input.canSubmit && isEnabled,
                        wrap = true,
                        modifier = Modifier.testTag("edit-schedule-submit")
                    )
                    if (input.schedule != null || state.original?.isPublic == false) {
                        FanousButton(
                            stringResource(R.string.studio_schedule_publish),
                            actions.onPublishNow,
                            enabled = isEnabled,
                            wrap = true,
                            modifier = Modifier.testTag("edit-schedule-publish")
                        )
                    }
                    if (input.schedule != null) {
                        FanousButton(
                            stringResource(R.string.studio_schedule_cancel),
                            { isCanceling = true },
                            kind = FanousButtonKind.Destructive,
                            enabled = isEnabled,
                            wrap = true,
                            modifier = Modifier.testTag("edit-schedule-cancel")
                        )
                    }
                }
            }
        }
        input.note?.let { Note(it, "edit-schedule-note", actions.onTerms) }
    }
    if (isPicking) DateTimeDialogs(actions.suggested(), actions.onPick, onDismiss = { isPicking = false })
    if (isCanceling) {
        ConfirmDialog(
            title = stringResource(R.string.studio_schedule_cancel_title),
            message = stringResource(R.string.studio_schedule_cancel_body),
            confirmLabel = stringResource(R.string.studio_schedule_cancel),
            onConfirm = {
                isCanceling = false
                actions.onCancel()
            },
            onDismiss = { isCanceling = false }
        )
    }
}

/** The channel's playlists with a tick where the video is in them, and a new one. */
@Composable
internal fun PlaylistsSection(input: PlaylistsInput, actions: PlaylistsActions) {
    Section(stringResource(R.string.studio_playlists_title), "edit-playlists") {
        val playlists = input.playlists
        when {
            input.loadFailed -> {
                Text(stringResource(R.string.studio_playlists_load_failed), color = MaterialTheme.colorScheme.error)
                FanousButton(
                    stringResource(net.alummahnow.design.R.string.aun_retry),
                    actions.onRetry,
                    modifier = Modifier.testTag("edit-playlists-retry")
                )
            }
            playlists == null -> CircularProgressIndicator()
            else -> {
                if (playlists.isEmpty()) Hint(stringResource(R.string.studio_playlists_none))
                Column { playlists.forEach { PlaylistRow(it, actions.videoId in it.videoIds, !input.busy) { actions.onToggle(it.id) } } }
                Text(stringResource(R.string.studio_playlists_new), style = MaterialTheme.typography.labelLarge)
                OutlinedTextField(
                    value = input.newName,
                    onValueChange = { actions.onName(it.replace('\n', ' ')) },
                    label = { Text(stringResource(R.string.studio_playlists_name)) },
                    textStyle = LocalTextStyle.current.ownDirection(),
                    enabled = !input.busy,
                    modifier = Modifier.fillMaxWidth().testTag("edit-playlists-name")
                )
                FanousButton(
                    stringResource(R.string.studio_playlists_create),
                    actions.onCreate,
                    enabled = !input.busy,
                    wrap = true,
                    modifier = Modifier.testTag("edit-playlists-create")
                )
            }
        }
        input.note?.let { Note(it, "edit-playlists-note") }
    }
}

@Composable
private fun PlaylistRow(playlist: StudioPlaylist, isIn: Boolean, isEnabled: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(isIn, isEnabled, Role.Checkbox) { onToggle() }
            .testTag("edit-playlist-${playlist.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
    ) {
        Checkbox(isIn, onCheckedChange = null, enabled = isEnabled)
        Text(isolate(playlist.localizedTitle(currentLocale().language)), Modifier.weight(1f))
    }
}

@Composable
private fun Section(title: String, tag: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .fanousMaterial(FanousMaterialKind.Card, RoundedCornerShape(FanousTokens.Radius.lg))
            .padding(FanousTokens.Spacing.lg)
            .testTag(tag),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
    ) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        content()
    }
}

@Composable
private fun Hint(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** What came of the last action, said aloud too. */
@Composable
private fun Note(note: EditNote, tag: String, onTerms: () -> Unit = {}) {
    val playlist = note.playlist
    Text(
        when {
            playlist != null -> aunString(note.text, isolate(playlist.localizedTitle(currentLocale().language)))
            note.text == net.alummahnow.design.R.string.aun_publish_time_soon -> publishTimeText(note.text)
            else -> studioText(note.text)
        },
        color = if (note.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        modifier = Modifier.testTag(tag).semantics {
            liveRegion = if (note.isError) LiveRegionMode.Assertive else LiveRegionMode.Polite
        }
    )
    if (note.needsTerms) {
        FanousButton(
            stringResource(R.string.studio_first_review_terms),
            onTerms,
            wrap = true,
            modifier = Modifier.testTag("edit-schedule-terms")
        )
    }
}
