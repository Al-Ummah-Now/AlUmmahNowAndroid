package net.alummahnow.feature.studio.content

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import net.alummahnow.core.bridge.studio.AttentionReason
import net.alummahnow.core.bridge.studio.ContentSort
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.ContentTypeFilter
import net.alummahnow.core.bridge.studio.DurationFilter
import net.alummahnow.core.bridge.studio.UploadedFilter
import net.alummahnow.core.bridge.studio.VideoCategories
import net.alummahnow.core.bridge.studio.VisibilityFilter
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.format.StudioLabels
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.compactCount
import net.alummahnow.design.format.numberLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.SheetStatusBarFollowsHeader
import net.alummahnow.design.theme.color
import net.alummahnow.feature.studio.R

/** One of the Filter menu's groups: the status, or one of the filters. */
sealed interface FilterGroup {
    data object Status : FilterGroup

    data class Filter(val key: VideoFilterKey) : FilterGroup
}

/** One choice of a group: its value ("" or "all" is All) and its label. */
data class FilterOption(val value: String, val label: String)

/** Languages a creator can filter by, each named in its own language (as the web's FILTER_LANGUAGES). */
private val FILTER_LANGUAGES = listOf(
    "ar" to R.string.studio_language_name_ar,
    "en" to R.string.studio_language_name_en,
    "ur" to R.string.studio_language_name_ur,
    "fr" to R.string.studio_language_name_fr
)

internal val statusLabels = mapOf(
    ContentStatus.ALL to R.string.studio_status_all,
    ContentStatus.PUBLISHED to R.string.studio_status_published,
    ContentStatus.SCHEDULED to R.string.studio_status_scheduled,
    ContentStatus.DRAFTS to R.string.studio_status_drafts,
    ContentStatus.PROCESSING to R.string.studio_status_processing,
    ContentStatus.IN_REVIEW to R.string.studio_status_in_review,
    ContentStatus.NOT_APPROVED to R.string.studio_status_not_approved,
    ContentStatus.FAILED to R.string.studio_status_failed,
    ContentStatus.NEEDS_ATTENTION to R.string.studio_status_needs_attention,
    ContentStatus.DELETED to R.string.studio_status_deleted
)

internal val attentionLabels = mapOf(
    AttentionReason.FAILED to R.string.studio_attention_failed,
    AttentionReason.NOT_APPROVED to R.string.studio_attention_not_approved,
    AttentionReason.STUCK to R.string.studio_attention_stuck,
    AttentionReason.DELIVERY to R.string.studio_attention_delivery,
    AttentionReason.CAPTION_FAILED to R.string.studio_attention_caption_failed,
    AttentionReason.PLACEHOLDER_TITLE to R.string.studio_attention_placeholder_title,
    AttentionReason.MISSING_THUMBNAIL to R.string.studio_attention_missing_thumbnail,
    AttentionReason.THUMBNAIL_MISMATCH to R.string.studio_attention_thumbnail_mismatch,
    AttentionReason.DUPLICATE to R.string.studio_attention_duplicate
)

private val filterNames = mapOf(
    VideoFilterKey.VISIBILITY to R.string.studio_filter_visibility,
    VideoFilterKey.TYPE to R.string.studio_filter_type,
    VideoFilterKey.DURATION to R.string.studio_filter_duration,
    VideoFilterKey.UPLOADED to R.string.studio_filter_uploaded,
    VideoFilterKey.CATEGORY to R.string.studio_filter_category,
    VideoFilterKey.LANGUAGE to R.string.studio_filter_language,
    VideoFilterKey.HAS_TITLE_SUGGESTION to R.string.studio_filter_has_title_suggestion,
    VideoFilterKey.HAS_DUPLICATES to R.string.studio_filter_has_duplicates
)

private val sortLabels = mapOf(
    ContentSort.NEWEST to R.string.studio_sort_newest,
    ContentSort.OLDEST to R.string.studio_sort_oldest,
    ContentSort.VIEWS to R.string.studio_sort_views,
    ContentSort.TITLE to R.string.studio_sort_title
)

@Composable
private fun groupName(group: FilterGroup): String = when (group) {
    FilterGroup.Status -> stringResource(R.string.studio_filter_status)
    is FilterGroup.Filter -> stringResource(filterNames.getValue(group.key))
}

/** A status with its count from the summary ("Needs attention (4)"); Recently deleted has none. */
@Composable
private fun statusLabel(state: ContentUiState, status: ContentStatus): String {
    val name = stringResource(statusLabels.getValue(status))
    val count = state.counts?.of(status) ?: return name
    return aunString(R.string.studio_filter_count_value, name, compactCount(count.toLong()))
}

/** The choices of [group], All first (its default). */
@Composable
private fun options(state: ContentUiState, group: FilterGroup): List<FilterOption> {
    val any = stringResource(R.string.studio_filter_any)
    return when (group) {
        FilterGroup.Status -> state.tabs.map { FilterOption(it.apiValue, statusLabel(state, it)) }
        is FilterGroup.Filter -> when (group.key) {
            VideoFilterKey.VISIBILITY -> VisibilityFilter.entries.map {
                FilterOption(
                    it.apiValue,
                    when (it) {
                        VisibilityFilter.ALL -> any
                        VisibilityFilter.PUBLIC -> stringResource(R.string.studio_visibility_public)
                        VisibilityFilter.PRIVATE -> stringResource(R.string.studio_visibility_private)
                    }
                )
            }
            VideoFilterKey.TYPE -> ContentTypeFilter.entries.map {
                FilterOption(
                    it.apiValue,
                    when (it) {
                        ContentTypeFilter.ALL -> any
                        ContentTypeFilter.VIDEOS -> stringResource(R.string.studio_filter_videos)
                        ContentTypeFilter.SHORTS -> stringResource(R.string.studio_filter_shorts)
                    }
                )
            }
            VideoFilterKey.DURATION -> DurationFilter.entries.map {
                FilterOption(
                    it.apiValue,
                    when (it) {
                        DurationFilter.ALL -> any
                        DurationFilter.SHORT -> aunString(R.string.studio_filter_duration_short, DurationFilter.MEDIUM_MINUTES)
                        DurationFilter.MEDIUM -> aunString(
                            R.string.studio_filter_duration_medium,
                            DurationFilter.MEDIUM_MINUTES,
                            DurationFilter.LONG_MINUTES
                        )
                        DurationFilter.LONG -> aunString(R.string.studio_filter_duration_long, DurationFilter.LONG_MINUTES)
                    }
                )
            }
            VideoFilterKey.UPLOADED -> UploadedFilter.entries.map {
                FilterOption(
                    it.apiValue,
                    when (it) {
                        UploadedFilter.ALL -> any
                        UploadedFilter.DAYS_7 -> aunPlural(R.plurals.studio_filter_uploaded_days, DAYS_7, DAYS_7)
                        UploadedFilter.DAYS_30 -> aunPlural(R.plurals.studio_filter_uploaded_days, DAYS_30, DAYS_30)
                        UploadedFilter.DAYS_90 -> aunPlural(R.plurals.studio_filter_uploaded_days, DAYS_90, DAYS_90)
                        UploadedFilter.DAYS_365 -> stringResource(R.string.studio_filter_uploaded_365d)
                    }
                )
            }
            VideoFilterKey.CATEGORY -> listOf(FilterOption("", any)) + VideoCategories.all.map { value ->
                FilterOption(value, StudioLabels.category(value)?.let { stringResource(it) } ?: value)
            }
            VideoFilterKey.LANGUAGE -> listOf(FilterOption("", any)) + FILTER_LANGUAGES.map { (value, label) ->
                FilterOption(value, stringResource(label))
            }
            VideoFilterKey.HAS_TITLE_SUGGESTION, VideoFilterKey.HAS_DUPLICATES -> emptyList()
        }
    }
}

private fun currentValue(state: ContentUiState, group: FilterGroup): String = when (group) {
    FilterGroup.Status -> state.status.apiValue
    is FilterGroup.Filter -> state.filters.valueOf(group.key)
}

/** A toggle's name, with its count where the summary has one ("Has duplicates (2)"). */
@Composable
private fun toggleLabel(state: ContentUiState, key: VideoFilterKey): String {
    val name = stringResource(filterNames.getValue(key))
    val count = if (key == VideoFilterKey.HAS_DUPLICATES) state.counts?.duplicates else null
    return count?.let { aunString(R.string.studio_filter_count_value, name, compactCount(it.toLong())) } ?: name
}

/** A set filter's chip text: "Visibility: Public", "Status: Drafts", or a toggle's own name. */
@Composable
private fun chipLabel(state: ContentUiState, group: FilterGroup): String {
    if (group is FilterGroup.Filter && group.key.toggle) return stringResource(filterNames.getValue(group.key))
    val value = when (group) {
        FilterGroup.Status -> stringResource(statusLabels.getValue(state.status))
        else -> options(state, group).firstOrNull { it.value == currentValue(state, group) }?.label ?: currentValue(state, group)
    }
    return aunString(R.string.studio_filter_chip, groupName(group), value)
}

/** The chips that are set, status first, in menu order. */
private fun ContentUiState.chips(): List<FilterGroup> =
    (if (statusSet) listOf(FilterGroup.Status) else emptyList()) + activeFilters.map { FilterGroup.Filter(it) }

/** Applies one choice of [group]; the chosen one again deselects it, back to All / Any (owner 2026-12-15). */
private fun ContentActions.choose(state: ContentUiState, group: FilterGroup, value: String) {
    if (value == currentValue(state, group)) {
        remove(state, group)
        return
    }
    when (group) {
        FilterGroup.Status -> ContentStatus.from(value)?.let(onStatus)
        is FilterGroup.Filter -> onFilter(group.key, value)
    }
}

private fun ContentActions.remove(state: ContentUiState, group: FilterGroup) = when (group) {
    FilterGroup.Status -> onStatus(state.defaultStatus)
    is FilterGroup.Filter -> onClearFilter(group.key)
}

/**
 * Studio Videos' one filter bar (docs/studio/VIDEO-FILTERS.md §1). Tablet: `[Filter ▾] [Search…] [chip ×] … [Clear all]`
 * on the start side and a small Sort at the end, wrapping only past a few chips. Phone: `[Search…] [⚟ n]`, a round
 * Filters icon button (its name says "Filters (n)") and nothing else; status, every filter and sort are in one Filters sheet.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VideoFilterBar(state: ContentUiState, actions: ContentActions, wide: Boolean, search: @Composable (Modifier) -> Unit) {
    val barLabel = stringResource(R.string.studio_filter_bar_cd)
    if (!wide) {
        var sheet by remember { mutableStateOf(false) }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.sm)
                .semantics { contentDescription = barLabel }
                .testTag("filter-bar"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
        ) {
            // The search takes the row; Filters is a round icon button the field's height, so neither squeezes the other
            search(Modifier.weight(1f))
            FiltersIconButton(state.chipCount) { sheet = true }
        }
        if (sheet) FiltersSheet(state, actions) { sheet = false }
        return
    }
    val chips = state.chips()
    val clear: @Composable () -> Unit = {
        if (state.anythingToClear) {
            FanousButton(
                stringResource(R.string.studio_filter_clear_all),
                actions.onClearAll,
                kind = FanousButtonKind.Ghost,
                modifier = Modifier.testTag("filter-clear-all")
            )
        }
    }
    val barModifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.sm)
        .semantics { contentDescription = barLabel }
        .testTag("filter-bar")
    if (chips.size <= ONE_LINE_CHIPS) {
        // One line (VIDEO-FILTERS.md §1): the search gives way first, down to about 96dp, and grows back into free room
        Row(barModifier, verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
            ) {
                FilterMenuButton(state, actions)
                search(Modifier.weight(1f, fill = false).widthIn(min = SEARCH_MIN, max = SEARCH_WIDTH))
                chips.forEach { FilterChipSet(state, actions, it) }
                clear()
            }
            Spacer(Modifier.width(FanousTokens.Spacing.sm))
            SortMenu(state, actions)
        }
    } else {
        // Past three chips the start side wraps; sort stays at the end of the first line
        Row(barModifier, verticalAlignment = Alignment.Top) {
            FlowRow(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
            ) {
                FilterMenuButton(state, actions)
                search(Modifier.widthIn(min = SEARCH_MIN, max = SEARCH_WIDTH))
                chips.forEach { FilterChipSet(state, actions, it) }
                clear()
            }
            Spacer(Modifier.width(FanousTokens.Spacing.sm))
            SortMenu(state, actions)
        }
    }
}

/** The Filter button and its menu: every group, then that group's choices. */
@Composable
private fun FilterMenuButton(state: ContentUiState, actions: ContentActions) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterPill(
            text = stringResource(R.string.studio_filter_add),
            active = false,
            icon = Icons.Filled.FilterList,
            onClick = { open = true },
            // As tall as the search beside it, so the two read as one row of pills
            modifier = Modifier.heightIn(min = FIELD_HEIGHT).testTag("filter-menu")
        )
        GroupsMenu(open, state, actions) { open = false }
    }
}

/**
 * The Filter menu: the groups (the status first, the yes/no filters as checks). A group's choices open in a submenu
 * beside it (the end side; mirrored in Arabic), never inside or over it (VIDEO-FILTERS.md §1).
 */
@Composable
private fun GroupsMenu(open: Boolean, state: ContentUiState, actions: ContentActions, onDismiss: () -> Unit) {
    var sub by remember(open) { mutableStateOf<Pair<FilterGroup, Int>?>(null) }
    val close = {
        sub = null
        onDismiss()
    }
    DropdownMenu(expanded = open, onDismissRequest = close, modifier = Modifier.width(MENU_WIDTH).testTag("filter-menu-list")) {
        val groups = listOf<FilterGroup>(FilterGroup.Status) + state.offeredFilters.filterNot { it.toggle }.map { FilterGroup.Filter(it) }
        groups.forEachIndexed { i, g ->
            val set = when (g) {
                FilterGroup.Status -> state.statusSet
                is FilterGroup.Filter -> state.filters.isSet(g.key)
            }
            val value = when {
                g == FilterGroup.Status -> stringResource(statusLabels.getValue(state.status))
                set -> options(state, g).firstOrNull { it.value == currentValue(state, g) }?.label
                else -> null
            }
            MenuRow(groupName(g), set, "filter-group-${tagOf(g)}", value = value, opened = sub?.first == g) { sub = g to i }
        }
        val toggles = state.offeredFilters.filter { it.toggle }
        if (toggles.isNotEmpty()) HorizontalDivider()
        toggles.forEach { key ->
            val on = state.filters.isSet(key)
            CheckItem(toggleLabel(state, key), on, "filter-toggle-${key.name.lowercase()}") {
                actions.onFilter(key, if (on) "" else TRUE)
                close()
            }
        }
    }
    val (g, row) = sub ?: return
    DropdownMenu(
        expanded = open,
        onDismissRequest = { sub = null },
        offset = DpOffset(MENU_WIDTH, MENU_ITEM_HEIGHT * row),
        modifier = Modifier.testTag("filter-submenu")
    ) {
        OptionItems(state, actions, g, close)
    }
}

/** A chip's own choices, under the chip. */
@Composable
private fun OptionsMenu(open: Boolean, state: ContentUiState, actions: ContentActions, group: FilterGroup, onDismiss: () -> Unit) {
    DropdownMenu(expanded = open, onDismissRequest = onDismiss, modifier = Modifier.testTag("filter-menu-list")) {
        OptionItems(state, actions, group, onDismiss)
    }
}

/** The choices of [g], a check on the chosen one; picking the chosen one again turns it off. */
@Composable
private fun OptionItems(state: ContentUiState, actions: ContentActions, g: FilterGroup, onDone: () -> Unit) {
    val chosen = currentValue(state, g)
    options(state, g).forEach { o ->
        if (g == FilterGroup.Status && o.value == ContentStatus.DELETED.apiValue) HorizontalDivider()
        CheckItem(o.label, chosen == o.value, "filter-option-${tagOf(g)}-${o.value.ifEmpty { "any" }}") {
            actions.choose(state, g, o.value)
            onDone()
        }
    }
}

private fun tagOf(group: FilterGroup) = when (group) {
    FilterGroup.Status -> "status"
    is FilterGroup.Filter -> group.key.name.lowercase()
}

@Composable
private fun MenuRow(name: String, set: Boolean, tag: String, value: String?, opened: Boolean = false, onClick: () -> Unit) {
    DropdownMenuItem(
        text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, fontWeight = if (set) FontWeight.SemiBold else null, modifier = Modifier.weight(1f, fill = false))
                if (value != null) {
                    Spacer(Modifier.width(FanousTokens.Spacing.md))
                    Text(value, style = MaterialTheme.typography.bodySmall, color = LocalFanous.current.colors.textSecondary.color)
                }
            }
        },
        trailingIcon = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
        onClick = onClick,
        modifier = Modifier
            .heightIn(min = MIN_TOUCH)
            .then(if (opened) Modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest) else Modifier)
            .testTag(tag)
    )
}

/** A menu choice with a leading check on the chosen one (logical sides: Arabic mirrors). */
@Composable
private fun CheckItem(label: String, checked: Boolean, tag: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label) },
        leadingIcon = {
            Icon(
                Icons.Filled.Check,
                contentDescription = null,
                modifier = Modifier.size(CHECK_SIZE),
                tint = if (checked) LocalFanous.current.colors.textPrimary.color else androidx.compose.ui.graphics.Color.Transparent
            )
        },
        onClick = onClick,
        modifier = Modifier.heightIn(min = MIN_TOUCH).semantics { selected = checked }.testTag(tag)
    )
}

/** A set filter: its text reopens its choices, × removes only it. */
@Composable
private fun FilterChipSet(state: ContentUiState, actions: ContentActions, group: FilterGroup) {
    val label = chipLabel(state, group)
    val toggle = group is FilterGroup.Filter && group.key.toggle
    var open by remember { mutableStateOf(false) }
    val changeCd = aunString(R.string.studio_filter_change_cd, label)
    val removeCd = aunString(R.string.studio_filter_remove_cd, label)
    Box {
        Row(
            Modifier.setLook(CircleShape).testTag("filter-chip-${tagOf(group)}"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = LocalFanous.current.colors.textPrimary.color,
                modifier = Modifier
                    .clip(CircleShape)
                    .then(
                        if (toggle) {
                            Modifier
                        } else {
                            Modifier.clickable(role = Role.Button, onClickLabel = changeCd) { open = true }
                        }
                    )
                    .padding(start = FanousTokens.Spacing.md, end = FanousTokens.Spacing.xs, top = CHIP_PAD_V, bottom = CHIP_PAD_V)
                    .testTag("filter-chip-label-${tagOf(group)}")
            )
            Box(
                Modifier
                    .size(MIN_TOUCH)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { actions.remove(state, group) }
                    .semantics { contentDescription = removeCd }
                    .testTag("filter-remove-${tagOf(group)}"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = null,
                    modifier = Modifier.size(CHECK_SIZE),
                    tint = LocalFanous.current.colors.textPrimary.color
                )
            }
        }
        if (!toggle) OptionsMenu(open, state, actions, group) { open = false }
    }
}

/** The "set" look (VIDEO-FILTERS.md §1): a 2dp primary edge, a 14 % primary tint over the surface. */
@Composable
private fun Modifier.setLook(shape: androidx.compose.ui.graphics.Shape): Modifier {
    val f = LocalFanous.current
    return this
        .clip(shape)
        .background(f.colors.surface.color)
        .background(f.colors.primary.color.copy(alpha = SET_TINT))
        .border(2.dp, f.colors.primaryEdge.color, shape)
}

/** An outlined pill, or with the set look while [active] (the phone's Filters (n)). */
@Composable
private fun FilterPill(
    text: String,
    active: Boolean,
    icon: ImageVector?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: ImageVector? = null
) {
    val f = LocalFanous.current
    val base = if (active) {
        Modifier.setLook(CircleShape)
    } else {
        Modifier.clip(CircleShape).border(1.dp, f.parts.buttonSecondaryBorder.color, CircleShape)
    }
    Row(
        modifier
            .heightIn(min = MIN_TOUCH)
            .then(base)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = FanousTokens.Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)
    ) {
        if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(CHECK_SIZE), tint = f.colors.textPrimary.color)
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (active) FontWeight.SemiBold else null,
            color = f.colors.textPrimary.color,
            maxLines = 1
        )
        if (trailing !=
            null
        ) {
            Icon(trailing, contentDescription = null, modifier = Modifier.size(CHECK_SIZE), tint = f.colors.textPrimary.color)
        }
    }
}

/** Phone Filters: a round icon button as tall as the search field, with the active count in a badge at its top end. */
@Composable
private fun FiltersIconButton(n: Int, onClick: () -> Unit) {
    val f = LocalFanous.current
    val label = if (n > 0) aunString(R.string.studio_filters_active, n) else stringResource(R.string.studio_filters)
    val look = if (n > 0) {
        Modifier.setLook(CircleShape)
    } else {
        Modifier.clip(CircleShape).border(1.dp, f.parts.buttonSecondaryBorder.color, CircleShape)
    }
    Box(
        Modifier
            .size(FIELD_HEIGHT)
            // The tag goes outside: clearAndSetSemantics drops everything to its right, a tag included
            .testTag("filters-button")
            .clearAndSetSemantics {
                contentDescription = label
                role = Role.Button
                onClick {
                    onClick()
                    true
                }
            }
    ) {
        Box(Modifier.matchParentSize().then(look).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.FilterList, contentDescription = null, tint = f.colors.textPrimary.color)
        }
        if (n > 0) {
            Text(
                numberLabel(n.toLong()),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimary,
                maxLines = 1,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .heightIn(min = BADGE)
                    .widthIn(min = BADGE)
                    .background(MaterialTheme.colorScheme.primary, CircleShape)
                    .padding(horizontal = FanousTokens.Spacing.xs)
                    .wrapContentHeight(Alignment.CenterVertically),
                textAlign = TextAlign.Center
            )
        }
    }
}

/** Sort: a small control of its own, its icon and the order (`[⇅ Newest]`); its name says "Sort by: Newest". */
@Composable
private fun SortMenu(state: ContentUiState, actions: ContentActions) {
    var open by remember { mutableStateOf(false) }
    val order = stringResource(sortLabels.getValue(state.sort))
    val name = aunString(R.string.studio_sort_value, order)
    Box {
        FanousButton(
            order,
            { open = true },
            kind = FanousButtonKind.Ghost,
            icon = Icons.AutoMirrored.Filled.Sort,
            modifier = Modifier.semantics { contentDescription = name }.testTag("sort-menu")
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            ContentSort.entries.forEach { s ->
                CheckItem(stringResource(sortLabels.getValue(s)), state.sort == s, "sort-${s.apiValue}") {
                    actions.onSort(s)
                    open = false
                }
            }
        }
    }
}

/**
 * The phone's one Filters sheet (VIDEO-FILTERS.md §6): Status (with counts), each filter, the yes/no filters, then Sort.
 * Each choice is a pill, filled when chosen, and applies at once; Clear all and Show videos at the bottom.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FiltersSheet(state: ContentUiState, actions: ContentActions, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.testTag("filters-sheet")
    ) {
        SheetStatusBarFollowsHeader(sheetState)
        val n = state.chipCount
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            Text(
                if (n > 0) aunString(R.string.studio_filters_active, n) else stringResource(R.string.studio_filters),
                style = MaterialTheme.typography.titleLarge,
                color = LocalFanous.current.colors.textPrimary.color,
                modifier = Modifier.padding(horizontal = FanousTokens.Spacing.lg).semantics { heading() }
            )
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(FanousTokens.Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg)
            ) {
                val groups = listOf<FilterGroup>(FilterGroup.Status) +
                    state.offeredFilters.filterNot { it.toggle }.map { FilterGroup.Filter(it) }
                groups.forEach { g ->
                    val chosen = currentValue(state, g)
                    SheetGroup(groupName(g)) {
                        options(state, g).forEach { o ->
                            Choice(
                                o.label,
                                chosen == o.value,
                                "sheet-${tagOf(g)}-${o.value.ifEmpty {
                                    "any"
                                }}"
                            ) { actions.choose(state, g, o.value) }
                        }
                    }
                }
                val toggles = state.offeredFilters.filter { it.toggle }
                if (toggles.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
                        toggles.forEach { key ->
                            val on = state.filters.isSet(key)
                            Choice(toggleLabel(state, key), on, "sheet-toggle-${key.name.lowercase()}") {
                                actions.onFilter(key, if (on) "" else TRUE)
                            }
                        }
                    }
                }
                SheetGroup(stringResource(R.string.studio_sort)) {
                    ContentSort.entries.forEach { s ->
                        Choice(stringResource(sortLabels.getValue(s)), state.sort == s, "sheet-sort-${s.apiValue}") { actions.onSort(s) }
                    }
                }
            }
            HorizontalDivider()
            Row(
                Modifier.fillMaxWidth().padding(FanousTokens.Spacing.lg),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FanousButton(
                    stringResource(R.string.studio_filter_clear_all),
                    actions.onClearAll,
                    kind = FanousButtonKind.Ghost,
                    enabled = state.anythingToClear,
                    modifier = Modifier.testTag("sheet-clear-all")
                )
                FanousButton(
                    stringResource(R.string.studio_filter_done),
                    onDismiss,
                    kind = FanousButtonKind.Primary,
                    modifier = Modifier.testTag("sheet-done")
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SheetGroup(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = LocalFanous.current.colors.textPrimary.color,
            modifier = Modifier.semantics { heading() }
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
        ) { content() }
    }
}

/** A choice in the sheet: filled like a primary button when chosen, outlined when not. */
@Composable
private fun Choice(label: String, chosen: Boolean, tag: String, onClick: () -> Unit) {
    val on = stringResource(R.string.studio_filter_chosen)
    FanousButton(
        label,
        onClick,
        kind = if (chosen) FanousButtonKind.Primary else FanousButtonKind.Secondary,
        modifier = Modifier
            .semantics {
                selected = chosen
                role = Role.RadioButton
                if (chosen) stateDescription = on
            }
            .testTag(tag)
    )
}

/**
 * Why a row needs attention: one chip per reason, most blocking first, each opening where it is fixed
 * (VIDEO-FILTERS.md §5). A reason this role can't open is shown, not offered.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AttentionChips(
    reasons: List<AttentionReason>,
    canOpen: (AttentionReason) -> Boolean,
    onOpen: (AttentionReason) -> Unit,
    tag: String
) {
    if (reasons.isEmpty()) return
    val f = LocalFanous.current
    val label = stringResource(R.string.studio_attention_label)
    FlowRow(
        Modifier
            .padding(start = FanousTokens.Spacing.md, end = FanousTokens.Spacing.md, bottom = FanousTokens.Spacing.sm)
            .semantics { contentDescription = label }
            .testTag(tag),
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)
    ) {
        reasons.forEach { r ->
            val name = stringResource(attentionLabels.getValue(r))
            val open = canOpen(r)
            val cd = aunString(R.string.studio_attention_open_cd, name)
            Text(
                name,
                style = MaterialTheme.typography.labelMedium,
                color = f.colors.errorText.color,
                // A small pill to look at, a 48dp target to tap (minimumInteractiveComponentSize pads around it)
                modifier = Modifier
                    .then(if (open) Modifier.minimumInteractiveComponentSize() else Modifier)
                    .clip(CircleShape)
                    .border(1.dp, f.colors.errorText.color, CircleShape)
                    .then(if (open) Modifier.clickable(role = Role.Button, onClickLabel = cd) { onOpen(r) } else Modifier)
                    .padding(horizontal = FanousTokens.Spacing.sm, vertical = REASON_PAD_V)
                    .testTag("$tag-${r.apiValue}")
            )
        }
    }
}

private const val DAYS_7 = 7
private const val DAYS_30 = 30
private const val DAYS_90 = 90
private const val SET_TINT = 0.14f
private val SEARCH_WIDTH = 280.dp
private val SEARCH_MIN = 96.dp
private val MENU_WIDTH = 240.dp
private val MENU_ITEM_HEIGHT = 48.dp
private const val ONE_LINE_CHIPS = 3
private val MIN_TOUCH = 48.dp
private val CHECK_SIZE = 18.dp

/** Material's outlined text field height, so the phone Filters button lines up with the search beside it. */
private val FIELD_HEIGHT = 56.dp
private val BADGE = 18.dp
private val CHIP_PAD_V = 10.dp
private val REASON_PAD_V = 4.dp
