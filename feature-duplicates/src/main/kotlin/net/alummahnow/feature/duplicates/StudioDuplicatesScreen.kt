package net.alummahnow.feature.duplicates

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.alummahnow.core.bridge.duplicates.DuplicateConfidence
import net.alummahnow.core.bridge.duplicates.DuplicateGroupSummary
import net.alummahnow.core.bridge.duplicates.DuplicateTrashItem
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FanousCard
import net.alummahnow.design.components.FanousChip
import net.alummahnow.design.components.FanousChipRow
import net.alummahnow.design.components.FanousTabRow
import net.alummahnow.design.components.FullScreenLoading
import net.alummahnow.design.components.Thumbnail
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.joinMeta
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

class StudioDuplicatesActions(
    val onSelectSection: (DuplicatesSection) -> Unit = {},
    val onSelectConfidence: (DuplicateConfidence?) -> Unit = {},
    val onSelectChannel: (String?) -> Unit = {},
    val onScanNow: () -> Unit = {},
    val onOpenGroup: (String) -> Unit = {},
    val onCloseGroup: () -> Unit = {},
    val onRetryGroups: () -> Unit = {},
    val onLoadMoreGroups: () -> Unit = {},
    val onOpenBulkPreview: () -> Unit = {},
    val onDismissBulkPreview: () -> Unit = {},
    val onConfirmBulkRemove: () -> Unit = {},
    val onPinKeeper: (String?) -> Unit = {},
    val onToggleRemoveMember: (String) -> Unit = {},
    val onRemoveSelected: () -> Unit = {},
    val onDismissGroup: () -> Unit = {},
    val onRetryTrash: () -> Unit = {},
    val onLoadMoreTrash: () -> Unit = {},
    val onRestore: (String) -> Unit = {},
    val onRetryFailedJob: () -> Unit = {}
)

fun StudioDuplicatesViewModel.actions() = StudioDuplicatesActions(
    onSelectSection = ::selectSection,
    onSelectConfidence = ::setConfidenceFilter,
    onSelectChannel = ::setChannelFilter,
    onScanNow = ::startScan,
    onOpenGroup = ::openGroup,
    onCloseGroup = ::closeGroup,
    onRetryGroups = ::loadGroups,
    onLoadMoreGroups = ::loadMoreGroups,
    onOpenBulkPreview = ::openBulkPreview,
    onDismissBulkPreview = ::dismissBulkPreview,
    onConfirmBulkRemove = ::confirmBulkRemove,
    onPinKeeper = ::pinKeeper,
    onToggleRemoveMember = ::toggleRemoveMember,
    onRemoveSelected = ::removeSelected,
    onDismissGroup = ::dismissActiveGroup,
    onRetryTrash = ::loadTrash,
    onLoadMoreTrash = ::loadMoreTrash,
    onRestore = ::restore,
    onRetryFailedJob = ::retryFailedJob
)

@Composable
fun StudioDuplicatesRoute(
    viewModel: StudioDuplicatesViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current

    LaunchedEffect(state.noticeRes) {
        val id = state.noticeRes ?: return@LaunchedEffect
        val text = resources.getString(id)
        viewModel.consumeNotice()
        snackbar.showSnackbar(text)
    }

    if (!state.featureEnabled) return

    Box(modifier.fillMaxSize()) {
        StudioDuplicatesScreen(state = state, actions = viewModel.actions())
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
fun StudioDuplicatesScreen(
    state: StudioDuplicatesUiState,
    actions: StudioDuplicatesActions,
    modifier: Modifier = Modifier
) {
    if (!state.featureEnabled) return

    if (state.activeGroup != null || state.groupLoading || state.groupError != null) {
        DuplicateCompareScreen(
            group = state.activeGroup,
            loading = state.groupLoading,
            errorRes = state.groupError,
            selectedRemoveIds = state.selectedRemoveIds,
            busy = state.busy,
            canEdit = state.canEdit,
            canDelete = state.canDelete,
            onBack = actions.onCloseGroup,
            onRetry = { state.activeGroup?.id?.let(actions.onOpenGroup) ?: actions.onCloseGroup() },
            onPinKeeper = actions.onPinKeeper,
            onToggleRemove = actions.onToggleRemoveMember,
            onMoveToTrash = actions.onRemoveSelected,
            onNotDuplicates = actions.onDismissGroup,
            modifier = modifier
        )
        return
    }

    Surface(
        modifier = modifier
            .fillMaxSize()
            .testTag("studio-duplicates-screen"),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(Modifier.fillMaxSize()) {
            DuplicatesHeader(state = state, onScanNow = actions.onScanNow)

            val sections = DuplicatesSection.entries
            FanousTabRow(
                labels = listOf(stringResource(R.string.dup_title), stringResource(R.string.dup_trash)),
                selected = sections.indexOf(state.section),
                onSelect = { actions.onSelectSection(sections[it]) },
                tag = { i ->
                    when (i) {
                        0 -> "dup-tab-groups"
                        1 -> "dup-tab-trash"
                        else -> "dup-tab-more"
                    }
                }
            )

            when (state.section) {
                DuplicatesSection.GROUPS -> GroupsTabContent(state = state, actions = actions, modifier = Modifier.weight(1f))
                DuplicatesSection.TRASH -> TrashTabContent(state = state, actions = actions, modifier = Modifier.weight(1f))
            }
        }
    }

    state.bulkPreview?.let { previewState ->
        BulkRemoveConfirmDialog(
            state = previewState,
            onRetry = actions.onOpenBulkPreview,
            onConfirm = actions.onConfirmBulkRemove,
            onDismiss = actions.onDismissBulkPreview
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DuplicatesHeader(
    state: StudioDuplicatesUiState,
    onScanNow: () -> Unit
) {
    val f = LocalFanous.current
    val scannedText = state.lastScannedAt?.let {
        aunString(R.string.dup_last_scanned_at, formatDuplicateDateTime(it))
    } ?: stringResource(R.string.dup_never_scanned)

    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.sm),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        Column(
            modifier = Modifier.padding(end = FanousTokens.Spacing.md),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = stringResource(R.string.dup_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = f.colors.textPrimary.color,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = scannedText,
                style = MaterialTheme.typography.bodySmall,
                color = f.colors.textSecondary.color,
                modifier = Modifier.testTag("dup-last-scanned")
            )
        }
        if (state.canEdit) {
            FanousButton(
                text = stringResource(if (state.hasActiveScan) R.string.dup_scan_in_progress else R.string.dup_scan_now),
                onClick = onScanNow,
                kind = FanousButtonKind.Primary,
                enabled = !state.busy && !state.hasActiveScan,
                wrap = true,
                modifier = Modifier.testTag("dup-scan-now")
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupsTabContent(
    state: StudioDuplicatesUiState,
    actions: StudioDuplicatesActions,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val wide = maxWidth >= COMPARE_WIDE_BREAKPOINT_DP.dp
        val columns = if (wide) 2 else 1

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("dup-groups-list"),
            contentPadding = PaddingValues(
                start = FanousTokens.Spacing.lg,
                end = FanousTokens.Spacing.lg,
                bottom = FanousTokens.Spacing.xl
            ),
            verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
        ) {
            item(key = "filters") {
                Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
                    FanousChipRow(sidePadding = 0.dp) {
                        val options = listOf<DuplicateConfidence?>(null) + DuplicateConfidence.entries
                        options.forEach { conf ->
                            val labelRes = when (conf) {
                                null -> R.string.dup_confidence_all
                                DuplicateConfidence.EXACT -> R.string.dup_confidence_exact
                                DuplicateConfidence.LIKELY -> R.string.dup_confidence_likely
                                DuplicateConfidence.POSSIBLE -> R.string.dup_confidence_possible
                            }
                            FanousChip(
                                text = stringResource(labelRes),
                                selected = state.confidenceFilter == conf,
                                onClick = { actions.onSelectConfidence(conf) },
                                modifier = Modifier.testTag("dup-filter-${conf?.apiValue ?: "all"}")
                            )
                        }
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
                    ) {
                        if (state.availableChannels.size > 1) {
                            ChannelFilterPicker(
                                channels = state.availableChannels,
                                selectedId = state.selectedChannelId,
                                onSelect = actions.onSelectChannel
                            )
                        }
                        if (state.showBulkRemove) {
                            FanousButton(
                                text = stringResource(R.string.dup_remove_all_exact),
                                onClick = actions.onOpenBulkPreview,
                                kind = FanousButtonKind.Destructive,
                                enabled = !state.busy,
                                wrap = true,
                                modifier = Modifier.testTag("dup-bulk-remove")
                            )
                        }
                    }
                }
            }

            items(state.activeJobs, key = { "job-${it.id}" }) { job ->
                ActiveJobBanner(job = job)
            }

            state.failedJob?.let { failed ->
                item(key = "failed-job") {
                    FailedJobBanner(failed = failed, onRetry = actions.onRetryFailedJob)
                }
            }

            when {
                state.groupsError != null && state.groups.isEmpty() -> {
                    item(key = "error") {
                        DuplicateErrorCard(message = stringResource(state.groupsError), onRetry = actions.onRetryGroups)
                    }
                }
                state.groupsLoading && state.groups.isEmpty() -> {
                    item(key = "loading") {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(220.dp),
                            contentAlignment = Alignment.Center
                        ) { FullScreenLoading() }
                    }
                }
                state.groups.isEmpty() -> {
                    item(key = "empty") {
                        DuplicateEmptyState(message = stringResource(R.string.dup_empty_groups))
                    }
                }
                columns > 1 -> {
                    items(state.groups.chunked(columns), key = { row -> row.joinToString("-") { it.id } }) { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
                        ) {
                            row.forEach { group ->
                                DuplicateGroupCard(
                                    group = group,
                                    onCompare = { actions.onOpenGroup(group.id) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                else -> {
                    items(state.groups, key = { it.id }) { group ->
                        DuplicateGroupCard(group = group, onCompare = { actions.onOpenGroup(group.id) })
                    }
                }
            }

            if (state.groupsCursor != null) {
                item(key = "load-more-groups") {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        TextButton(onClick = actions.onLoadMoreGroups, enabled = !state.groupsLoadingMore) {
                            Text(stringResource(R.string.dup_load_more))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelFilterPicker(
    channels: List<StudioChannel>,
    selectedId: String?,
    onSelect: (String?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val language = currentLocale().language
    val label = channels.firstOrNull { it.id == selectedId }?.localizedName(language)
        ?: stringResource(R.string.dup_all_channels)
    Box {
        FanousButton(
            text = label,
            onClick = { expanded = true },
            kind = FanousButtonKind.Secondary,
            modifier = Modifier.testTag("dup-channel-filter")
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.dup_all_channels)) },
                onClick = {
                    expanded = false
                    onSelect(null)
                },
                modifier = Modifier.testTag("dup-channel-all")
            )
            channels.forEach { ch ->
                DropdownMenuItem(
                    text = { Text(ch.localizedName(language)) },
                    onClick = {
                        expanded = false
                        onSelect(ch.id)
                    },
                    modifier = Modifier.testTag("dup-channel-${ch.id}")
                )
            }
        }
    }
}

@Composable
private fun DuplicateGroupCard(
    group: DuplicateGroupSummary,
    onCompare: () -> Unit,
    modifier: Modifier = Modifier
) {
    val f = LocalFanous.current
    val keeperLabel = stringResource(
        if (group.pinnedKeeperId != null) R.string.dup_pinned_keeper else R.string.dup_suggested_keeper
    )
    val countLabel = aunPlural(R.plurals.dup_video_count, group.memberCount, group.memberCount)
    val metaLine = joinMeta(keeperLabel, countLabel)

    FanousCard(
        modifier = modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onCompare)
            .testTag("dup-group-${group.id}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md),
            verticalAlignment = Alignment.Top
        ) {
            Thumbnail(group.keeper.thumbnailUrl, group.keeper.durationSeconds, Modifier.width(GROUP_THUMB_WIDTH))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ConfidenceBadge(group.confidence)
                    if (group.crossChannel) {
                        StatusPill(
                            text = stringResource(R.string.dup_cross_channel_badge),
                            borderColor = f.colors.outline.color,
                            textColor = f.colors.textSecondary.color
                        )
                    }
                }
                BilingualTitleBlock(preview = group.keeper, showSecondary = false, maxPrimaryLines = 2)
                Text(
                    text = metaLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = f.colors.textSecondary.color,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.height(FanousTokens.Spacing.sm))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            FanousButton(
                text = stringResource(R.string.dup_compare_action),
                onClick = onCompare,
                kind = FanousButtonKind.Secondary,
                modifier = Modifier.testTag("dup-compare-${group.id}")
            )
        }
    }
}

@Composable
private fun TrashTabContent(
    state: StudioDuplicatesUiState,
    actions: StudioDuplicatesActions,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val columns = if (maxWidth >= COMPARE_WIDE_BREAKPOINT_DP.dp) 2 else 1

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("dup-trash-list"),
            contentPadding = PaddingValues(
                start = FanousTokens.Spacing.lg,
                end = FanousTokens.Spacing.lg,
                top = FanousTokens.Spacing.sm,
                bottom = FanousTokens.Spacing.xl
            ),
            verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
        ) {
            items(state.activeJobs, key = { "trash-job-${it.id}" }) { job ->
                ActiveJobBanner(job = job)
            }

            state.failedJob?.let { failed ->
                item(key = "trash-failed-job") {
                    FailedJobBanner(failed = failed, onRetry = actions.onRetryFailedJob)
                }
            }

            when {
                state.trashError != null && state.trash.isEmpty() -> {
                    item(key = "trash-error") {
                        DuplicateErrorCard(message = stringResource(state.trashError), onRetry = actions.onRetryTrash)
                    }
                }
                state.trashLoading && state.trash.isEmpty() -> {
                    item(key = "trash-loading") {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(220.dp),
                            contentAlignment = Alignment.Center
                        ) { FullScreenLoading() }
                    }
                }
                state.trash.isEmpty() -> {
                    item(key = "trash-empty") {
                        DuplicateEmptyState(message = stringResource(R.string.dup_trash_empty))
                    }
                }
                columns > 1 -> {
                    items(state.trash.chunked(columns), key = { row -> row.joinToString("-") { it.video.id } }) { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
                        ) {
                            row.forEach { item ->
                                TrashItemCard(
                                    item = item,
                                    busy = state.busy,
                                    canDelete = state.canDelete,
                                    onRestore = { actions.onRestore(item.video.id) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                else -> {
                    items(state.trash, key = { it.video.id }) { item ->
                        TrashItemCard(
                            item = item,
                            busy = state.busy,
                            canDelete = state.canDelete,
                            onRestore = { actions.onRestore(item.video.id) }
                        )
                    }
                }
            }

            if (state.trashCursor != null) {
                item(key = "load-more-trash") {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        TextButton(onClick = actions.onLoadMoreTrash, enabled = !state.trashLoadingMore) {
                            Text(stringResource(R.string.dup_load_more))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrashItemCard(
    item: DuplicateTrashItem,
    busy: Boolean,
    canDelete: Boolean,
    onRestore: () -> Unit,
    modifier: Modifier = Modifier
) {
    val f = LocalFanous.current
    val language = currentLocale().language
    val restoreUntil = aunString(R.string.dup_trash_restore_until, formatDuplicateDate(item.restorableUntil))
    val keeperTitle = item.displayKeeperTitle(language)
    val keeperLine = when {
        item.keeperDeleted -> stringResource(R.string.dup_trash_keeper_deleted)
        keeperTitle != null -> aunString(R.string.dup_trash_kept_video, isolate(keeperTitle))
        else -> null
    }

    FanousCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("dup-trash-${item.video.id}"),
        actions = if (canDelete && item.canRestore) {
            {
                FanousButton(
                    text = stringResource(R.string.dup_restore),
                    onClick = onRestore,
                    kind = FanousButtonKind.Secondary,
                    enabled = !busy,
                    modifier = Modifier.testTag("dup-restore-${item.video.id}")
                )
            }
        } else {
            null
        }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md),
            verticalAlignment = Alignment.Top
        ) {
            Thumbnail(item.video.thumbnailUrl, item.video.durationSeconds, Modifier.width(GROUP_THUMB_WIDTH))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                BilingualTitleBlock(preview = item.video.preview, showSecondary = false, maxPrimaryLines = 2)
                Text(
                    text = restoreUntil,
                    style = MaterialTheme.typography.bodySmall,
                    color = f.colors.textSecondary.color
                )
                if (keeperLine != null) {
                    Text(
                        text = keeperLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = f.colors.textMuted.color,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun BulkRemoveConfirmDialog(
    state: BulkPreviewState,
    onRetry: () -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val cancelFocus = remember { FocusRequester() }
    val title = stringResource(R.string.dup_bulk_title)

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .padding(horizontal = 24.dp)
            .widthIn(max = 440.dp)
            .semantics { paneTitle = title }
            .testTag("bulk-confirm-dialog"),
        title = { Text(title) },
        text = {
            when (state) {
                BulkPreviewState.Loading -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
                ) {
                    CircularProgressIndicator()
                    Text(stringResource(R.string.dup_bulk_loading))
                }
                is BulkPreviewState.Failed -> Text(stringResource(state.errorRes))
                is BulkPreviewState.Ready -> {
                    val preview = state.preview
                    if (!preview.hasMatches) {
                        Text(
                            text = stringResource(R.string.dup_bulk_zero),
                            modifier = Modifier.testTag("bulk-zero-match")
                        )
                    } else {
                        val videos = aunPlural(R.plurals.dup_video_count, preview.videoCount, preview.videoCount)
                        val groups = aunPlural(R.plurals.dup_group_count, preview.groupCount, preview.groupCount)
                        val retentionDays = aunPlural(
                            R.plurals.dup_days,
                            DUPLICATES_RETENTION_DAYS,
                            DUPLICATES_RETENTION_DAYS
                        )
                        Text(
                            text = aunString(R.string.dup_bulk_summary, videos, groups, retentionDays),
                            modifier = Modifier.testTag("bulk-preview-counts")
                        )
                    }
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .focusRequester(cancelFocus)
                    .testTag("bulk-cancel")
            ) {
                Text(stringResource(DesignR.string.aun_cancel))
            }
        },
        confirmButton = {
            when (state) {
                BulkPreviewState.Loading -> Unit
                is BulkPreviewState.Failed -> TextButton(
                    onClick = onRetry,
                    modifier = Modifier.testTag("bulk-retry")
                ) { Text(stringResource(R.string.dup_retry)) }
                is BulkPreviewState.Ready -> TextButton(
                    onClick = onConfirm,
                    enabled = state.preview.hasMatches,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("bulk-confirm-ok")
                ) { Text(stringResource(R.string.dup_move_to_trash)) }
            }
        }
    )
    LaunchedEffect(Unit) { runCatching { cancelFocus.requestFocus() } }
}

private val GROUP_THUMB_WIDTH = 104.dp
