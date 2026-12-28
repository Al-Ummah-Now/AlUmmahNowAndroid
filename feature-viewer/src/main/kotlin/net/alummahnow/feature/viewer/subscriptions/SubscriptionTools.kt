package net.alummahnow.feature.viewer.subscriptions

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import net.alummahnow.core.bridge.viewer.SubscriptionFilter
import net.alummahnow.core.bridge.viewer.SubscriptionSort
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousChip
import net.alummahnow.design.components.FanousChipRow
import net.alummahnow.design.components.focusRing
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.countLabel
import net.alummahnow.design.format.numberLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.feature.viewer.R

/**
 * How many channels there are, then search, sort, Grid or List, and the filters. A server without counts has no search,
 * filter or sort either, so only the view is offered; nothing is while there is no channel to look for.
 */
@Composable
internal fun SubscriptionTools(state: SubscriptionsState, vm: SubscriptionsViewModel, choice: ChannelViewStore, wide: Boolean) {
    if (state.none || (state.channels == null && !state.narrowed)) return
    val counts = state.counts
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
        val total = counts?.all ?: state.total
        if (total > 0) {
            Text(
                countLabel(R.plurals.subs_channel_count, total.toLong()),
                Modifier.testTag("subscriptions-total"),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        val spacing = Arrangement.spacedBy(FanousTokens.Spacing.md)
        when {
            counts == null -> Row(Modifier.fillMaxWidth(), Arrangement.End) { ViewSwitch(choice, words = true) }
            wide -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = spacing) {
                SearchField(state.text, vm, Modifier.weight(1f))
                SortButton(state.query.sort, vm::sort)
                ViewSwitch(choice, words = true)
            }
            else -> {
                SearchField(state.text, vm, Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = spacing) {
                    Box(Modifier.weight(1f)) { SortButton(state.query.sort, vm::sort) }
                    ViewSwitch(choice, words = false)
                }
            }
        }
        if (counts != null) {
            FanousChipRow(sidePadding = 0.dp) {
                FilterChip(R.string.subs_filter_all, counts.all, SubscriptionFilter.ALL, state, vm)
                FilterChip(R.string.subs_filter_new, counts.new, SubscriptionFilter.NEW, state, vm)
                FilterChip(R.string.subs_filter_live, counts.live, SubscriptionFilter.LIVE, state, vm)
            }
        }
        state.error?.let {
            Text(stringResource(it), Modifier.testTag("subscriptions-error"), color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun FilterChip(label: Int, count: Int, filter: SubscriptionFilter, state: SubscriptionsState, vm: SubscriptionsViewModel) {
    val name = stringResource(label)
    // A count of zero is left out
    val text = if (count > 0) aunString(R.string.subs_filter_count, name, numberLabel(count.toLong())) else name
    FanousChip(
        text,
        selected = state.query.filter == filter,
        onClick = { vm.filter(filter) },
        modifier = Modifier.focusRing(CircleShape).testTag("subscriptions-filter-${filter.apiValue}")
    )
}

@Composable
private fun SearchField(text: String, vm: SubscriptionsViewModel, modifier: Modifier) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = text,
        onValueChange = vm::search,
        modifier = modifier.testTag("subscriptions-search"),
        placeholder = { Text(stringResource(R.string.subs_search), maxLines = 1) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = if (text.isEmpty()) {
            null
        } else {
            {
                IconButton(vm::clearSearch, Modifier.focusRing(CircleShape)) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.subs_clear_search))
                }
            }
        },
        singleLine = true,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() })
    )
}

private val SubscriptionSort.label: Int get() = when (this) {
    SubscriptionSort.ACTIVITY -> R.string.subs_sort_activity
    SubscriptionSort.NAME -> R.string.subs_sort_name
    SubscriptionSort.RECENT -> R.string.subs_sort_recent
    SubscriptionSort.OLDEST -> R.string.subs_sort_oldest
}

@Composable
private fun SortButton(sort: SubscriptionSort, onSort: (SubscriptionSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FanousButton(
            aunString(R.string.subs_sort, stringResource(sort.label)),
            { open = true },
            Modifier.focusRing(CircleShape).testTag("subscriptions-sort"),
            trailingIcon = Icons.Filled.ArrowDropDown
        )
        DropdownMenu(open, onDismissRequest = { open = false }) {
            SubscriptionSort.entries.forEach { choice ->
                DropdownMenuItem(
                    text = { Text(stringResource(choice.label)) },
                    onClick = {
                        open = false
                        onSort(choice)
                    },
                    modifier = Modifier
                        .semantics { selected = choice == sort }
                        .background(
                            if (choice ==
                                sort
                            ) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            }
                        )
                )
            }
        }
    }
}

/** One group of two named choices. On a phone the icons stand alone; their names stay for a screen reader. */
@Composable
private fun ViewSwitch(choice: ChannelViewStore, words: Boolean) {
    val group = stringResource(R.string.subs_view)
    val fanous = LocalFanous.current
    Row(
        Modifier
            .border(1.dp, fanous.parts.buttonSecondaryBorder.color, CircleShape)
            .padding(2.dp)
            .selectableGroup()
            .semantics { contentDescription = group }
            .testTag("subscriptions-view")
    ) {
        listOf(
            Triple(ChannelView.Grid, R.string.subs_view_grid, Icons.Outlined.GridView),
            Triple(ChannelView.List, R.string.subs_view_list, Icons.AutoMirrored.Outlined.ViewList)
        ).forEach { (view, label, icon) ->
            val on = choice.view == view
            val name = stringResource(label)
            val tint = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
            Row(
                Modifier
                    .heightIn(min = 44.dp)
                    .widthIn(min = 48.dp)
                    .focusRing(CircleShape)
                    .clip(CircleShape)
                    .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.background.copy(alpha = 0f))
                    .selectable(on, role = Role.RadioButton) { choice.choose(view) }
                    .semantics { if (!words) contentDescription = name }
                    .padding(horizontal = 12.dp)
                    .testTag("subscriptions-view-${view.stored}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
                if (words) {
                    Spacer(Modifier.size(6.dp))
                    Text(name, color = tint, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
