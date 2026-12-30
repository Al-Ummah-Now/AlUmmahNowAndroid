package net.alummahnow.feature.viewer.engage

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.WatchLater
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.alummahnow.core.bridge.viewer.BellLevel
import net.alummahnow.core.bridge.viewer.PlaylistVisibility
import net.alummahnow.core.bridge.viewer.ViewerPlaylist
import net.alummahnow.design.components.ConfirmDialog
import net.alummahnow.design.components.DraftSheet
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.HoldsDraft
import net.alummahnow.design.components.LanternLoader
import net.alummahnow.design.components.WatchActionPill
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.compactCount
import net.alummahnow.design.format.isolate
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.feature.viewer.R

/** What the bar does; the view model's functions, or no-ops in screenshot tests. */
data class EngagementActions(
    val onSubscribe: () -> Unit,
    val onBell: (BellLevel) -> Unit,
    val onLike: () -> Unit,
    val onSave: () -> Unit,
    val onWatchLater: () -> Unit
)

/**
 * Subscribe at the end of the watch page's channel row, as on the website: "Subscribe" in the primary gold, or
 * "Subscribed" with the bell menu once subscribed (unsubscribing asks first). Nothing on the viewer's own channel.
 */
@Composable
fun ChannelSubscribeButton(state: EngagementState, channelName: String?, actions: EngagementActions, modifier: Modifier = Modifier) {
    if (!state.canSubscribe) return
    var confirmUnsubscribe by remember { mutableStateOf(false) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (state.subscribed) {
            FanousButton(
                stringResource(R.string.viewer_subscribed),
                onClick = { confirmUnsubscribe = true },
                kind = FanousButtonKind.Secondary,
                small = true,
                modifier = Modifier.testTag("engage-subscribed")
            )
            BellMenu(state.bell, actions.onBell)
        } else {
            FanousButton(
                stringResource(R.string.viewer_subscribe),
                onClick = actions.onSubscribe,
                kind = FanousButtonKind.Primary,
                small = true,
                modifier = Modifier.testTag("engage-subscribe")
            )
        }
    }
    if (confirmUnsubscribe) {
        ConfirmDialog(
            title = channelName?.takeIf { it.isNotBlank() }?.let { aunString(R.string.viewer_unsubscribe_title, isolate(it)) }
                ?: stringResource(R.string.viewer_unsubscribe_title_unnamed),
            message = stringResource(R.string.viewer_unsubscribe_body),
            confirmLabel = stringResource(R.string.viewer_unsubscribe),
            onConfirm = {
                confirmUnsubscribe = false
                actions.onSubscribe()
            },
            onDismiss = { confirmUnsubscribe = false }
        )
    }
}

/**
 * The watch page's action pills in the website's order: Like with its count, then Watch later and Save when signed
 * in. They go in a row that stays on one line (the watch page scrolls it sideways when it is wider than the screen).
 */
@Composable
fun EngagementActionPills(state: EngagementState, actions: EngagementActions, afterLike: @Composable () -> Unit = {}) {
    val likeLabel = stringResource(if (state.liked) R.string.viewer_unlike else R.string.viewer_like)
    WatchActionPill(
        if (state.liked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
        // The count, zero included, as on the website ("0" / «٠»); the button's name says what it does.
        compactCount(state.likes),
        onClick = actions.onLike,
        active = state.liked,
        contentDescription = stringResource(R.string.viewer_like),
        modifier = Modifier
            .testTag("engage-like")
            .semantics { stateDescription = likeLabel }
    )
    // The watch page's comment count and Share follow Like, as on the website.
    afterLike()
    // Watch later and Save are the account's lists: the website shows them only to a signed-in viewer.
    if (!state.signedIn) return
    WatchActionPill(
        if (state.inWatchLater) Icons.Filled.WatchLater else Icons.Outlined.WatchLater,
        stringResource(if (state.inWatchLater) R.string.viewer_in_watch_later else R.string.viewer_watch_later),
        onClick = actions.onWatchLater,
        active = state.inWatchLater,
        modifier = Modifier.testTag("engage-watch-later"),
        collapsible = true
    )
    WatchActionPill(
        Icons.Outlined.PlaylistAdd,
        stringResource(R.string.viewer_save),
        onClick = actions.onSave,
        modifier = Modifier.testTag("engage-save"),
        collapsible = true
    )
}

@Composable
private fun BellMenu(level: BellLevel?, onBell: (BellLevel) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag("engage-bell")) {
            Icon(
                when (level) {
                    BellLevel.ALL -> Icons.Filled.NotificationsActive
                    BellLevel.NONE -> Icons.Outlined.NotificationsOff
                    else -> Icons.Outlined.Notifications
                },
                contentDescription = stringResource(R.string.viewer_bell_label),
                tint = MaterialTheme.colorScheme.onSurface
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            BellLevel.entries.forEach { option ->
                val (title, description) = when (option) {
                    BellLevel.ALL -> R.string.viewer_bell_all to R.string.viewer_bell_all_description
                    BellLevel.HIGHLIGHTS -> R.string.viewer_bell_highlights to R.string.viewer_bell_highlights_description
                    BellLevel.NONE -> R.string.viewer_bell_none to R.string.viewer_bell_none_description
                }
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                stringResource(description),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    leadingIcon = { Checkbox(checked = option == level, onCheckedChange = null) },
                    modifier = Modifier.testTag("bell-" + option.apiValue),
                    onClick = {
                        open = false
                        onBell(option)
                    }
                )
            }
        }
    }
}

/** The save sheet: the account's playlists with a tick on those holding the video, and a new playlist form below them. */
@Composable
fun SavePlaylistSheet(
    videoId: String,
    playlists: List<ViewerPlaylist>?,
    failed: Boolean,
    onToggle: (ViewerPlaylist) -> Unit,
    onCreate: (String, PlaylistVisibility) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    DraftSheet(onDismiss = onDismiss) {
        SavePlaylistContent(videoId, playlists, failed, onToggle, onCreate, onRetry)
    }
}

@Composable
fun SavePlaylistContent(
    videoId: String,
    playlists: List<ViewerPlaylist>?,
    failed: Boolean,
    onToggle: (ViewerPlaylist) -> Unit,
    onCreate: (String, PlaylistVisibility) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    var title by rememberSaveable { mutableStateOf("") }
    var private by rememberSaveable { mutableStateOf(false) }
    HoldsDraft(title.isNotBlank())
    Column(modifier.navigationBarsPadding().padding(bottom = FanousTokens.Spacing.lg).testTag("save-sheet")) {
        Text(
            stringResource(R.string.viewer_save_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.sm)
        )
        when {
            playlists == null -> Box(Modifier.fillMaxWidth().padding(FanousTokens.Spacing.lg), contentAlignment = Alignment.Center) {
                LanternLoader()
            }
            failed -> Column(Modifier.padding(horizontal = FanousTokens.Spacing.lg)) {
                Text(stringResource(R.string.viewer_playlists_failed), color = MaterialTheme.colorScheme.error)
                FanousButton(stringResource(R.string.viewer_retry), onClick = onRetry, kind = FanousButtonKind.Ghost)
            }
            playlists.isEmpty() -> Text(
                stringResource(R.string.viewer_no_playlists),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.sm)
            )
            else -> LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).padding(bottom = FanousTokens.Spacing.sm)) {
                items(playlists, key = { it.id }) { playlist ->
                    val checked = videoId in playlist.videoIds
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Checkbox) { onToggle(playlist) }
                            .padding(horizontal = FanousTokens.Spacing.md, vertical = FanousTokens.Spacing.xs)
                            .testTag("save-playlist-" + playlist.id),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = checked, onCheckedChange = null)
                        Text(
                            playlist.title,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(start = FanousTokens.Spacing.sm)
                        )
                        if (playlist.visibility == PlaylistVisibility.PRIVATE) {
                            Icon(
                                Icons.Outlined.Lock,
                                contentDescription = stringResource(R.string.viewer_private),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = FanousTokens.Spacing.sm)
                            )
                        }
                    }
                }
            }
        }
        HorizontalDivider()
        Column(Modifier.padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.md)) {
            // On a small screen with large text the name scrolls, so that the button below it stays in reach
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.viewer_new_playlist), style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(EngagementViewModel.MAX_TITLE) },
                    label = { Text(stringResource(R.string.viewer_playlist_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = FanousTokens.Spacing.sm).testTag("save-new-title")
                )
            }
            Row(Modifier.fillMaxWidth().padding(top = FanousTokens.Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).clickable(role = Role.Checkbox) { private = !private },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = private, onCheckedChange = null, modifier = Modifier.padding(end = 4.dp))
                    Text(stringResource(R.string.viewer_private), style = MaterialTheme.typography.bodyMedium)
                }
                FanousButton(
                    stringResource(R.string.viewer_create_and_add),
                    onClick = {
                        onCreate(title, if (private) PlaylistVisibility.PRIVATE else PlaylistVisibility.PUBLIC)
                        title = ""
                    },
                    kind = FanousButtonKind.Primary,
                    enabled = title.isNotBlank(),
                    modifier = Modifier.testTag("save-create")
                )
            }
        }
    }
}
