package net.alummahnow.feature.collaborations

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import net.alummahnow.design.components.ChannelAvatar
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.joinMeta
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

internal class CollaboratorRowActions(
    /** By how many places, down the list. */
    val onMove: (CollaboratorRow, Int) -> Unit,
    val onAnalytics: (CollaboratorRow, Boolean) -> Unit,
    val onInviteAgain: (CollaboratorRow) -> Unit,
    val onRemove: (CollaboratorRow) -> Unit,
    val onCopy: (CollaboratorRow) -> Unit
)

/** The invited channels in the viewers' order: dragged by the handle, or moved from each row's menu. */
@Composable
internal fun CollaboratorRows(input: CollaboratorsInput, actions: CollaboratorRowActions, enabled: Boolean) {
    val heights = remember { mutableStateMapOf<String, Int>() }
    var dragged by remember { mutableStateOf<String?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    val rows by rememberUpdatedState(input.rows)
    val move by rememberUpdatedState(actions.onMove)

    /** Trades places with a neighbour once the row is over half of it. */
    fun drag(id: String, by: Float) {
        offset += by
        val at = rows.indexOfFirst { it.channel.id == id }
        val step = if (offset > 0) 1 else -1
        val height = rows.getOrNull(at + step)?.let { heights[it.channel.id] } ?: return
        if (offset * step > height / 2) {
            offset -= step * height
            move(rows[at], step)
        }
    }
    Column(Modifier.fillMaxWidth().testTag("collab-rows")) {
        input.rows.forEachIndexed { index, row ->
            val id = row.channel.id
            key(id) {
                val isDragged = dragged == id
                Column(
                    Modifier
                        .onSizeChanged { heights[id] = it.height }
                        .zIndex(if (isDragged) 1f else 0f)
                        .graphicsLayer { translationY = if (dragged == id) offset else 0f }
                ) {
                    if (index > 0) HorizontalDivider(color = LocalFanous.current.colors.divider.color)
                    val handle = Modifier.pointerInput(id, enabled) {
                        if (!enabled) return@pointerInput
                        detectDragGestures(
                            onDragStart = {
                                dragged = id
                                offset = 0f
                            },
                            onDragEnd = { dragged = null },
                            onDragCancel = { dragged = null }
                        ) { change, amount ->
                            change.consume()
                            drag(id, amount.y)
                        }
                    }
                    CollaboratorRowView(row, index, input, actions, enabled, handle)
                }
            }
        }
    }
}

@Composable
private fun CollaboratorRowView(
    row: CollaboratorRow,
    index: Int,
    input: CollaboratorsInput,
    actions: CollaboratorRowActions,
    enabled: Boolean,
    handle: Modifier
) {
    val name = row.channel.label(currentLocale().language)
    val up = stringResource(R.string.collab_move_up)
    val down = stringResource(R.string.collab_move_down)
    val drag = aunString(R.string.collab_drag_to_reorder, isolate(name))
    val moves = buildList {
        if (index > 0) add(CustomAccessibilityAction(up) { actions.onMove(row, -1).let { true } })
        if (index < input.rows.lastIndex) add(CustomAccessibilityAction(down) { actions.onMove(row, 1).let { true } })
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 6.dp).testTag("collab-row-" + row.channel.id)) {
        val oneLine = maxWidth >= ONE_LINE
        Row(verticalAlignment = if (oneLine) Alignment.CenterVertically else Alignment.Top) {
            Box(
                handle.size(width = 32.dp, height = 48.dp).semantics {
                    contentDescription = drag
                    customActions = moves
                }.testTag("collab-drag-" + row.channel.id),
                contentAlignment = Alignment.CenterStart
            ) {
                Icon(Icons.Filled.DragIndicator, contentDescription = null, tint = LocalFanous.current.colors.textSecondary.color)
            }
            Column(Modifier.weight(1f)) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
                ) {
                    val dim = if (row.state.holdsPlace) 1f else CLOSED
                    ChannelAvatar(row.channel.avatarUrl, name, Modifier.alpha(dim), size = 40.dp)
                    ChannelNames(row.channel, Modifier.weight(1f))
                    if (oneLine) RowControls(row, input, actions, enabled, name)
                    RowMenu(row, index, input, actions, enabled, name)
                }
                if (!oneLine) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 52.dp, end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) { RowControls(row, input, actions, enabled, name) }
                }
                stateHelp(row.state)?.let { Help(stringResource(it), Modifier.padding(start = 52.dp, bottom = 4.dp)) }
            }
        }
    }
}

/** The state, then what can be done about it: share analytics, invite again, or remove. */
@Composable
private fun RowControls(row: CollaboratorRow, input: CollaboratorsInput, actions: CollaboratorRowActions, enabled: Boolean, name: String) {
    StateChip(row.state)
    val id = row.channel.id
    when {
        row.state.holdsPlace -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
        ) {
            val label = joinMeta(stringResource(R.string.collab_share_analytics), name)
            Help(stringResource(R.string.collab_analytics))
            Switch(
                checked = row.analytics,
                onCheckedChange = { actions.onAnalytics(row, it) },
                enabled = enabled,
                modifier = Modifier.semantics { contentDescription = label }.testTag("collab-analytics-$id")
            )
        }
        row.state == RowState.REFUSED -> FanousButton(
            stringResource(R.string.collab_remove),
            { actions.onRemove(row) },
            Modifier.testTag("collab-remove-$id"),
            enabled = enabled
        )
        else -> FanousButton(
            stringResource(R.string.collab_invite_again),
            { actions.onInviteAgain(row) },
            Modifier.testTag("collab-again-$id"),
            enabled = enabled && !input.isFull
        )
    }
}

@Composable
private fun RowMenu(
    row: CollaboratorRow,
    index: Int,
    input: CollaboratorsInput,
    actions: CollaboratorRowActions,
    enabled: Boolean,
    name: String
) {
    var open by remember { mutableStateOf(false) }
    val item: @Composable (Int, Boolean, () -> Unit) -> Unit = { text, isEnabled, act ->
        DropdownMenuItem(
            text = { Text(stringResource(text)) },
            onClick = {
                open = false
                act()
            },
            enabled = isEnabled
        )
    }
    Box {
        IconButton(onClick = { open = true }, enabled = enabled, modifier = Modifier.testTag("collab-menu-" + row.channel.id)) {
            Icon(Icons.Filled.MoreVert, contentDescription = aunString(R.string.collab_options, isolate(name)))
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            item(R.string.collab_move_up, index > 0) { actions.onMove(row, -1) }
            item(R.string.collab_move_down, index < input.rows.lastIndex) { actions.onMove(row, 1) }
            if (row.link != null) item(R.string.collab_copy_link, true) { actions.onCopy(row) }
            item(
                if (row.state ==
                    RowState.WAITING
                ) {
                    R.string.collab_cancel_invite
                } else {
                    R.string.collab_remove
                },
                true
            ) { actions.onRemove(row) }
        }
    }
}

private fun stateHelp(state: RowState): Int? = when (state) {
    RowState.REFUSED -> R.string.collab_help_refused
    RowState.DECLINED -> R.string.collab_help_declined
    RowState.EXPIRED -> R.string.collab_help_expired
    RowState.WITHDRAWN -> R.string.collab_help_withdrawn
    else -> null
}

/** From here the state and its control fit beside the name. */
private val ONE_LINE = 520.dp
private const val CLOSED = 0.6f
