package net.alummahnow.feature.collaborations

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.studio.CollaborationChannel
import net.alummahnow.design.components.ChannelAvatar
import net.alummahnow.design.components.ConfirmDialog
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.joinMeta
import net.alummahnow.design.format.numberLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

/**
 * The Collaborators field of upload and edit: a search box, then one row for each channel in the order viewers see.
 * Nothing is sent before the form's own Save. [channelId] is the video's own channel, which can't be added.
 */
@Composable
fun CollaboratorsField(
    input: CollaboratorsInput,
    onChange: ((CollaboratorsInput) -> CollaboratorsInput) -> Unit,
    channelId: String,
    search: suspend (String) -> List<CollaborationChannel>,
    modifier: Modifier = Modifier,
    onRetry: () -> Unit = {},
    madeForKids: Boolean = false,
    enabled: Boolean = true
) {
    val requester = remember { BringIntoViewRequester() }
    // Refused channels come back marked after Save, at the other end of a long page.
    LaunchedEffect(input.hasRefused) { if (input.hasRefused) requester.bringIntoView() }
    Column(
        // The form's own spacing alone would leave the heading in the tag suggestions above it
        modifier.fillMaxWidth().bringIntoViewRequester(requester).testTag("collaborators-field").padding(top = FanousTokens.Spacing.md),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.collab_field),
                    Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleSmall
                )
                if (input.status == CollaboratorsInput.Status.READY) {
                    val used = numberLabel(input.used.toLong())
                    Help(aunString(R.string.collab_count, used, numberLabel(input.limit.toLong())), Modifier.testTag("collab-count"))
                }
            }
            Help(stringResource(R.string.collab_field_help))
        }
        when (input.status) {
            CollaboratorsInput.Status.LOADING -> LoadingRows()
            CollaboratorsInput.Status.FAILED -> LoadFailure(onRetry)
            CollaboratorsInput.Status.READY -> ReadyField(input, onChange, channelId, search, madeForKids, enabled)
        }
    }
}

@Composable
private fun ReadyField(
    input: CollaboratorsInput,
    onChange: ((CollaboratorsInput) -> CollaboratorsInput) -> Unit,
    channelId: String,
    search: suspend (String) -> List<CollaborationChannel>,
    madeForKids: Boolean,
    enabled: Boolean
) {
    var removing by remember { mutableStateOf<CollaboratorRow?>(null) }
    var copied by remember { mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    if (input.isFull) {
        val shape = MaterialTheme.shapes.small
        Text(
            aunString(R.string.collab_limit_reached, numberLabel(input.limit.toLong())),
            Modifier.fillMaxWidth().border(1.dp, LocalFanous.current.parts.formInputBorder.color, shape)
                .padding(FanousTokens.Spacing.md).testTag("collab-full"),
            style = MaterialTheme.typography.bodyMedium
        )
    } else {
        ChannelSearch(input, channelId, search, enabled) { channel -> onChange { it.add(channel) } }
    }
    if (input.rows.isNotEmpty()) {
        val actions = CollaboratorRowActions(
            onMove = { row, by -> onChange { it.move(row.channel.id, by) } },
            onAnalytics = { row, on -> onChange { it.analytics(row.channel.id, on) } },
            onInviteAgain = { row -> onChange { it.inviteAgain(row.channel.id) } },
            // Only a channel viewers already see needs a question; the rest is undone by adding it again.
            onRemove = { row -> if (row.state == RowState.ACCEPTED) removing = row else onChange { it.remove(row.channel.id) } },
            onCopy = { row ->
                scope.launch {
                    clipboard.setClipEntry(ClipData.newPlainText(null, row.link).toClipEntry())
                    copied = true
                }
            }
        )
        CollaboratorRows(input, actions, enabled)
    }
    if (copied) Notice(stringResource(R.string.collab_copied), isError = false)
    if (input.rows.size > 1) Help(stringResource(R.string.collab_order_help))
    if (madeForKids && input.rows.isNotEmpty()) Help(stringResource(R.string.collab_field_kids), Modifier.testTag("collab-kids"))
    removing?.let { row ->
        ConfirmDialog(
            title = aunString(R.string.collab_remove_title, isolate(row.channel.label(currentLocale().language))),
            message = stringResource(R.string.collab_remove_body),
            confirmLabel = stringResource(R.string.collab_remove),
            onConfirm = {
                removing = null
                onChange { it.remove(row.channel.id) }
            },
            onDismiss = { removing = null }
        )
    }
}

/** What the search box shows under it. */
private sealed interface Found {
    data object Nothing : Found
    data object Failed : Found
    data class Channels(val list: List<CollaborationChannel>) : Found
}

@Composable
private fun ChannelSearch(
    input: CollaboratorsInput,
    channelId: String,
    search: suspend (String) -> List<CollaborationChannel>,
    enabled: Boolean,
    onPick: (CollaborationChannel) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var found by remember { mutableStateOf<Found>(Found.Nothing) }
    LaunchedEffect(query) {
        val text = query.trim().trimStart('@')
        if (text.length < MIN_QUERY) {
            found = Found.Nothing
            return@LaunchedEffect
        }
        delay(TYPING_PAUSE_MS)
        found = attempt("channel search") { search(text) }.fold(
            onSuccess = { list -> Found.Channels(list.filterNot { it.id == channelId }) },
            onFailure = { Found.Failed }
        )
    }
    Column {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it.replace("\n", "") },
            placeholder = { Text(stringResource(R.string.collab_search), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            singleLine = true,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().testTag("collab-search")
        )
        when (val result = found) {
            Found.Nothing -> Unit
            Found.Failed -> Message(R.string.collab_search_failed)
            is Found.Channels -> if (result.list.isEmpty()) {
                Message(R.string.collab_nobody_found)
            } else {
                Column(
                    Modifier.fillMaxWidth().padding(top = FanousTokens.Spacing.xs)
                        .border(1.dp, LocalFanous.current.colors.outline.color, MaterialTheme.shapes.small)
                        .clip(MaterialTheme.shapes.small).testTag("collab-results")
                ) {
                    result.list.forEach { channel ->
                        key(channel.id) {
                            FoundChannel(channel, isAdded = channel.id in input) {
                                query = ""
                                onPick(channel)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Message(text: Int) =
    Help(stringResource(text), Modifier.padding(top = FanousTokens.Spacing.sm).semantics { liveRegion = LiveRegionMode.Polite })

@Composable
private fun FoundChannel(channel: CollaborationChannel, isAdded: Boolean, onPick: () -> Unit) {
    val name = channel.label(currentLocale().language)
    Row(
        Modifier.fillMaxWidth().clickable(enabled = !isAdded, role = Role.Button, onClick = onPick).heightIn(min = 56.dp)
            .padding(horizontal = FanousTokens.Spacing.md, vertical = FanousTokens.Spacing.xs).testTag("collab-found-" + channel.id),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
    ) {
        ChannelAvatar(channel.avatarUrl, name, size = 36.dp)
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val details = joinMeta(stringResource(R.string.collab_already_added).takeIf { isAdded }, channel.handle?.let { "@$it" })
            if (details.isNotEmpty()) Help(details)
        }
    }
}

@Composable
private fun LoadingRows() {
    val loading = stringResource(R.string.collab_loading)
    val grey = LocalFanous.current.colors.textPrimary.color.copy(alpha = SKELETON)
    Column(
        Modifier.semantics { contentDescription = loading }.testTag("collab-loading"),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
    ) {
        repeat(2) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)) {
                Box(Modifier.size(40.dp).background(grey, CircleShape))
                Box(Modifier.width(140.dp).heightIn(min = 16.dp).background(grey, MaterialTheme.shapes.extraSmall))
            }
        }
    }
}

@Composable
internal fun ChannelNames(channel: CollaborationChannel, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            channel.label(currentLocale().language),
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        channel.handle?.let { Help(isolate("@$it")) }
    }
}

/** A letter alone matches most channels. */
private const val MIN_QUERY = 2
private const val TYPING_PAUSE_MS = 300L
private const val SKELETON = 0.12f
