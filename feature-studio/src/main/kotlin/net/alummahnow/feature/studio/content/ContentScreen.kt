package net.alummahnow.feature.studio.content

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.ZoneId
import net.alummahnow.core.bridge.studio.AttentionReason
import net.alummahnow.core.bridge.studio.BulkChanges
import net.alummahnow.core.bridge.studio.ContentSort
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.FailureRetry
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.core.bridge.studio.UploadItem
import net.alummahnow.design.components.ConfirmDialog
import net.alummahnow.design.components.ErrorState
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FanousMaterialKind
import net.alummahnow.design.components.Thumbnail
import net.alummahnow.design.components.fanousMaterial
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.localizedDigits
import net.alummahnow.design.format.ownDirection
import net.alummahnow.design.format.viewsLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.feature.studio.PullableMessage
import net.alummahnow.feature.studio.R
import net.alummahnow.feature.studio.Refreshable
import net.alummahnow.feature.studio.studioText

/**
 * Wires [ContentViewModel]; [onEdit] opens the single-video editor, [onOpenDuplicates] the duplicates review at a group
 * (null where this role or plan has none: a Possible duplicate chip then opens the editor).
 */
@Composable
fun ContentRoute(
    viewModel: ContentViewModel,
    onEdit: (String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenDuplicates: ((groupId: String?) -> Unit)? = null,
    onUploadAgain: ((StudioVideo) -> Unit)? = null,
    reuploadOf: (String) -> UploadItem? = { null }
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    LaunchedEffect(state.notice) {
        val n = state.notice ?: return@LaunchedEffect
        val text = when (n) {
            is ContentNotice.Deleted -> partial(resources, R.plurals.studio_deleted, n.count, n.failed)
            is ContentNotice.Restored -> partial(resources, R.plurals.studio_restored, n.count, n.failed)
            is ContentNotice.Updated -> partial(resources, R.plurals.studio_updated, n.count, n.failed)
            is ContentNotice.Failed -> resources.studioText(n.message)
            is ContentNotice.Review -> resources.getString(n.message)
        }
        viewModel.consumeNotice()
        snackbar.showSnackbar(text)
    }
    Box(modifier.fillMaxSize()) {
        ContentScreen(state, viewModel.actions(onEdit, onOpenDuplicates, onUploadAgain, reuploadOf))
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

private fun partial(resources: android.content.res.Resources, plural: Int, ok: Int, failed: Int): String =
    if (failed == 0) resources.aunPlural(plural, ok, ok) else resources.aunString(R.string.studio_bulk_partial, ok, failed)

/** One change for the videos that were selected when its sheet was opened. */
data class BulkEdit(val ids: Set<String>, val changes: BulkChanges)

class ContentActions(
    val onStatus: (ContentStatus) -> Unit,
    val onQuery: (String) -> Unit,
    val onPickSuggestion: (net.alummahnow.core.bridge.studio.StudioSuggestion) -> Unit,
    val onToggle: (String) -> Unit,
    val onSelectAll: () -> Unit,
    val onClearSelection: () -> Unit,
    val onEdit: (String) -> Unit,
    val onBulkEdit: (BulkEdit) -> Unit,
    /** The videos that were selected when the question was asked, whatever a reload has done to the list since. */
    val onDelete: (Set<String>) -> Unit,
    val onRestore: () -> Unit,
    val onDeleteForever: (String) -> Unit,
    val onRetry: () -> Unit,
    val onLoadMore: () -> Unit,
    val onResubmit: (String) -> Unit = {},
    val onAppeal: (String) -> Unit = {},
    val onSendAppeal: (String) -> Unit = {},
    val onCloseAppeal: () -> Unit = {},
    val onFilter: (VideoFilterKey, String) -> Unit = { _, _ -> },
    val onClearFilter: (VideoFilterKey) -> Unit = {},
    val onClearAll: () -> Unit = {},
    val onSort: (ContentSort) -> Unit = {},
    /** Opens where [AttentionReason] of a video is fixed. */
    val onReason: (StudioVideo, AttentionReason) -> Unit = { _, _ -> },
    /** Whether that place can be opened here (an editor for a role that can't edit can't). */
    val canOpenReason: (StudioVideo, AttentionReason) -> Boolean = { _, _ -> false },
    /** "Upload again" on a failed upload; null where this role or plan can't upload. */
    val onUploadAgain: ((StudioVideo) -> Unit)? = null,
    /** The queue's row of a file going back into a video, while there is one. */
    val reuploadOf: (String) -> UploadItem? = { null },
    /** Processes a failed video again, or publishes it again. */
    val onRetryFailed: (StudioVideo) -> Unit = {},
    /** Pulling the list down reads it again; null leaves that out. */
    val onPull: (suspend () -> Unit)? = null
)

fun ContentViewModel.actions(
    onEdit: (String) -> Unit,
    onOpenDuplicates: ((String?) -> Unit)? = null,
    onUploadAgain: ((StudioVideo) -> Unit)? = null,
    reuploadOf: (String) -> UploadItem? = { null }
) = ContentActions(
    onStatus = ::setStatus,
    onQuery = ::setQuery,
    // A video suggestion opens that video when editable; otherwise searches for its text.
    onPickSuggestion = { s ->
        val id = s.videoId
        if (id != null && state.value.canEdit) {
            clearSuggestions()
            onEdit(id)
        } else {
            pickSuggestion(s)
        }
    },
    onToggle = ::toggle,
    onSelectAll = ::selectAll,
    onClearSelection = ::clearSelection,
    onEdit = onEdit,
    onBulkEdit = { bulkEdit(it.changes, it.ids) },
    onDelete = ::delete,
    onRestore = { restore() },
    onDeleteForever = ::deleteForever,
    onRetry = ::load,
    onLoadMore = ::loadMore,
    onResubmit = ::resubmit,
    onAppeal = { openAppeal(it) },
    onSendAppeal = ::sendAppeal,
    onCloseAppeal = { closeAppeal() },
    onFilter = ::setFilter,
    onClearFilter = ::clearFilter,
    onClearAll = ::clearAllFilters,
    onSort = ::setSort,
    onReason = { v, r ->
        when {
            r == AttentionReason.DUPLICATE && onOpenDuplicates != null -> onOpenDuplicates(v.duplicateGroupId)
            openReasonList(r) -> Unit
            state.value.canEdit -> onEdit(v.id)
        }
    },
    canOpenReason = { _, r ->
        (r == AttentionReason.DUPLICATE && onOpenDuplicates != null) ||
            r in setOf(AttentionReason.FAILED, AttentionReason.NOT_APPROVED, AttentionReason.STUCK) ||
            state.value.canEdit
    },
    onUploadAgain = onUploadAgain,
    reuploadOf = reuploadOf,
    onRetryFailed = ::retry,
    onPull = ::pull
)

@Composable
fun ContentScreen(state: ContentUiState, actions: ContentActions, modifier: Modifier = Modifier) {
    // What the sheet or the question is about: the list can reload under it, and a video that left it (its processing
    // ended, say) also leaves the selection. The answer is still about the videos it was asked for.
    // Saved with what is typed in the sheet: a rotation keeps both
    var bulkEditing by rememberSaveable { mutableStateOf<ArrayList<String>?>(null) }
    var confirmDelete by remember { mutableStateOf<Set<String>?>(null) }
    var confirmForever by remember { mutableStateOf<StudioVideo?>(null) }
    val deleted = state.status == ContentStatus.DELETED
    val wide = LocalConfiguration.current.screenWidthDp >= WIDE_DP

    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            // One filter bar (docs/studio/VIDEO-FILTERS.md): status, every filter and sort behind one Filter control.
            if (state.selecting) {
                SelectionBar(
                    state,
                    deleted,
                    onBulkEdit = { bulkEditing = ArrayList(state.selected) },
                    onDelete = { confirmDelete = state.selected },
                    actions = actions
                )
            } else {
                VideoFilterBar(state, actions, wide) { SearchBox(state, actions, it) }
            }
            Refreshable(actions.onPull) {
                when {
                    state.error != null && state.videos.isEmpty() -> PullableMessage {
                        ErrorState(studioText(state.error), actions.onRetry)
                    }
                    state.loading && state.videos.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    state.videos.isEmpty() -> PullableMessage {
                        Box(Modifier.padding(FanousTokens.Spacing.xl), contentAlignment = Alignment.Center) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
                            ) {
                                Text(
                                    when {
                                        state.activeFilters.isNotEmpty() -> stringResource(R.string.studio_empty_filtered)
                                        state.query.isNotBlank() -> aunString(R.string.studio_content_empty_search, isolate(state.query))
                                        else -> stringResource(
                                            when (state.status) {
                                                ContentStatus.PUBLISHED -> R.string.studio_empty_published
                                                ContentStatus.SCHEDULED -> R.string.studio_empty_scheduled
                                                ContentStatus.DRAFTS -> R.string.studio_empty_drafts
                                                ContentStatus.PROCESSING -> R.string.studio_empty_processing
                                                ContentStatus.FAILED -> R.string.studio_empty_failed
                                                ContentStatus.IN_REVIEW -> R.string.studio_empty_in_review
                                                ContentStatus.NOT_APPROVED -> R.string.studio_empty_not_approved
                                                ContentStatus.NEEDS_ATTENTION -> R.string.studio_empty_needs_attention
                                                ContentStatus.ALL -> R.string.studio_empty_all
                                                else -> R.string.studio_content_empty
                                            }
                                        )
                                    },
                                    style = MaterialTheme.typography.bodyLarge,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.testTag("content-empty")
                                )
                                if (state.activeFilters.isNotEmpty() || state.query.isNotBlank()) {
                                    FanousButton(
                                        stringResource(R.string.studio_filter_clear_all),
                                        actions.onClearAll,
                                        modifier = Modifier.testTag("empty-clear-all")
                                    )
                                }
                            }
                        }
                    }
                    else -> VideoList(state, actions, onDeleteForever = { confirmForever = it })
                }
            }
        }
    }

    state.appeal?.let { AppealDialog(it, onSend = actions.onSendAppeal, onClose = actions.onCloseAppeal) }
    bulkEditing?.let { ids ->
        BulkEditSheet(count = ids.size, onApply = {
            bulkEditing = null
            actions.onBulkEdit(BulkEdit(ids.toSet(), it))
        }, onDismiss = { bulkEditing = null })
    }
    confirmDelete?.let { ids ->
        val n = ids.size
        ConfirmDialog(
            title = aunPlural(R.plurals.studio_delete_title, n, n),
            message = studioText(if (state.softDelete) R.string.studio_delete_body_soft else R.string.studio_delete_body_hard),
            confirmLabel = stringResource(R.string.studio_delete),
            onConfirm = {
                confirmDelete = null
                actions.onDelete(ids)
            },
            onDismiss = { confirmDelete = null }
        )
    }
    confirmForever?.let { v ->
        ConfirmDialog(
            title = aunString(R.string.studio_delete_forever_title, isolate(v.title)),
            message = stringResource(R.string.studio_delete_body_hard),
            confirmLabel = stringResource(R.string.studio_delete_forever),
            onConfirm = {
                confirmForever = null
                actions.onDeleteForever(v.id)
            },
            onDismiss = { confirmForever = null }
        )
    }
}

@Composable
private fun SearchBox(state: ContentUiState, actions: ContentActions, modifier: Modifier = Modifier) {
    val resources = LocalResources.current
    Column(modifier) {
        OutlinedTextField(
            value = state.query,
            onValueChange = actions.onQuery,
            // One line: a long hint (Arabic on a narrow phone) ellipsizes instead of growing the field into a box
            placeholder = { Text(stringResource(R.string.studio_search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (state.query.isNotEmpty()) {
                    IconButton(onClick = {
                        actions.onQuery("")
                    }) { Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.studio_search_clear_cd)) }
                }
            },
            singleLine = true,
            shape = CircleShape,
            modifier = Modifier.fillMaxWidth().testTag("content-search")
        )
        if (state.suggestions.isNotEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                modifier = Modifier.fillMaxWidth().testTag("content-suggestions").semantics {
                    liveRegion = LiveRegionMode.Polite
                    val count = state.suggestions.size
                    contentDescription = resources.aunPlural(R.plurals.studio_suggestions_count, count, count)
                }
            ) {
                state.suggestions.forEachIndexed { i, s ->
                    if (i > 0) HorizontalDivider()
                    Column(
                        Modifier.fillMaxWidth()
                            .combinedClickable(role = Role.Button, onClick = { actions.onPickSuggestion(s) })
                            .padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.md)
                    ) {
                        Text(s.text, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        s.subtitle?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectionBar(state: ContentUiState, deleted: Boolean, onBulkEdit: () -> Unit, onDelete: () -> Unit, actions: ContentActions) {
    // A raised card; the one gold action (Bulk edit, or Restore) at the end.
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = FanousTokens.Spacing.md, vertical = FanousTokens.Spacing.xs)
            .fanousMaterial(FanousMaterialKind.Raised, RoundedCornerShape(FanousTokens.Radius.lg))
            .padding(horizontal = FanousTokens.Spacing.sm, vertical = FanousTokens.Spacing.xs)
            .testTag("selection-bar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)
    ) {
        val f = LocalFanous.current
        IconButton(onClick = actions.onClearSelection) {
            Icon(
                Icons.Filled.Clear,
                contentDescription = stringResource(R.string.studio_clear_selection),
                tint = f.colors.textPrimary.color
            )
        }
        Text(
            aunPlural(R.plurals.studio_selected_count, state.selected.size, state.selected.size),
            style = MaterialTheme.typography.titleSmall,
            color = f.colors.textPrimary.color,
            modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }
        )
        IconButton(onClick = actions.onSelectAll) {
            Icon(
                Icons.Filled.SelectAll,
                contentDescription = stringResource(R.string.studio_select_all),
                tint = f.colors.textPrimary.color
            )
        }
        if (deleted) {
            if (state.canDelete) {
                FanousButton(
                    stringResource(R.string.studio_restore),
                    actions.onRestore,
                    kind = FanousButtonKind.Primary,
                    icon = Icons.Filled.Restore,
                    enabled = !state.busy,
                    modifier = Modifier.testTag("bulk-restore")
                )
            }
        } else {
            if (state.canDelete) {
                FanousButton(
                    stringResource(R.string.studio_delete),
                    onDelete,
                    kind = FanousButtonKind.Destructive,
                    enabled = !state.busy,
                    modifier = Modifier.testTag("bulk-delete")
                )
            }
            if (state.canEdit) {
                FanousButton(
                    stringResource(R.string.studio_bulk_edit),
                    onBulkEdit,
                    kind = FanousButtonKind.Primary,
                    icon = Icons.Filled.Edit,
                    enabled = !state.busy,
                    modifier = Modifier.testTag("bulk-edit")
                )
            }
        }
    }
}

@Composable
private fun VideoList(state: ContentUiState, actions: ContentActions, onDeleteForever: (StudioVideo) -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("content-list"),
        contentPadding = PaddingValues(FanousTokens.Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        items(state.videos, key = { it.id }) { v ->
            VideoRow(
                v,
                selected = v.id in state.selected,
                selecting = state.selecting,
                deleted = state.status == ContentStatus.DELETED,
                busy = state.busy,
                canEdit = state.canEdit,
                canDelete = state.canDelete,
                canSelect = state.canSelect,
                queueMinutes = state.reviewQueueMinutes,
                // A list that mixes statuses (All, Needs attention) says each row's own (VIDEO-FILTERS.md §2)
                showStatus = state.status == ContentStatus.ALL || state.status == ContentStatus.NEEDS_ATTENTION,
                showReasons = state.showsReasons,
                retry = state.retryOffered(v),
                actions = actions,
                onDeleteForever = { onDeleteForever(v) }
            )
        }
        if (state.cursor != null) {
            item {
                TextButton(onClick = actions.onLoadMore, enabled = !state.loadingMore) { Text(stringResource(R.string.studio_load_more)) }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VideoRow(
    v: StudioVideo,
    selected: Boolean,
    selecting: Boolean,
    deleted: Boolean,
    busy: Boolean,
    canEdit: Boolean,
    canDelete: Boolean,
    canSelect: Boolean,
    queueMinutes: Int?,
    showStatus: Boolean,
    showReasons: Boolean,
    retry: FailureRetry?,
    actions: ContentActions,
    onDeleteForever: () -> Unit
) {
    val language = currentLocale().language
    val title = v.titleLocalized[language]?.takeIf { it.isNotBlank() } ?: v.title
    val selectLabel = aunString(R.string.studio_selection_cd, isolate(title))
    val selectedState = aunPlural(R.plurals.studio_selected_count, 1, 1)
    val f = LocalFanous.current
    val shape = RoundedCornerShape(FanousTokens.Radius.lg)
    val canTap = if (selecting || deleted) canSelect else canEdit
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .fanousMaterial(FanousMaterialKind.Card, shape)
            .then(if (selected) Modifier.border(2.dp, f.colors.primary.color, shape) else Modifier)
            .clip(shape)
            .then(
                when {
                    canTap -> Modifier.combinedClickable(
                        onClick = { if (selecting || deleted) actions.onToggle(v.id) else actions.onEdit(v.id) },
                        onLongClick = if (canSelect) ({ actions.onToggle(v.id) }) else null
                    )
                    canSelect -> Modifier.pointerInput(v.id) {
                        detectTapGestures(onLongPress = { actions.onToggle(v.id) })
                    }
                    else -> Modifier
                }
            )
            .semantics {
                if (selected) stateDescription = selectedState
                if (canSelect) {
                    onLongClick(label = selectLabel) {
                        actions.onToggle(v.id)
                        true
                    }
                }
            }
            .testTag("video-${v.id}")
    ) {
        // At a large font on a phone the words go under the thumbnail, with the card's whole width: beside it they break.
        val config = LocalConfiguration.current
        val stacked = config.fontScale >= LARGE_FONT && config.screenWidthDp < WIDE_DP
        // Reserve more width for titles alongside thumbnails on phones.
        val compact = !stacked && config.screenWidthDp < COMPACT_DP
        val thumbnail = when {
            compact -> 64.dp
            !stacked && config.screenWidthDp < WIDE_DP -> 80.dp
            else -> 120.dp
        }
        val gap = if (compact) FanousTokens.Spacing.sm else FanousTokens.Spacing.md
        val words: @Composable (Modifier) -> Unit = { VideoWords(v, title, deleted, queueMinutes, if (stacked) 4 else 2, showStatus, it) }
        Column {
            // No end padding: the trailing icon button's own 48dp target is its margin, the title gets the rest
            Row(
                Modifier.padding(start = FanousTokens.Spacing.sm, top = FanousTokens.Spacing.sm, bottom = FanousTokens.Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(gap)
            ) {
                if (canSelect) {
                    Checkbox(
                        checked = selected,
                        onCheckedChange = { actions.onToggle(v.id) },
                        modifier = Modifier.testTag("select-${v.id}").semantics { contentDescription = selectLabel }
                    )
                }
                Thumbnail(v.thumbnailUrl, v.durationSeconds?.toLong(), Modifier.width(thumbnail))
                if (stacked) Spacer(Modifier.weight(1f)) else words(Modifier.weight(1f))
                if (deleted) {
                    if (canDelete) {
                        IconButton(onClick = onDeleteForever, modifier = Modifier.testTag("forever-${v.id}")) {
                            Icon(
                                Icons.Filled.DeleteForever,
                                contentDescription = stringResource(R.string.studio_delete_forever),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                } else if (!selecting && canEdit) {
                    IconButton(onClick = { actions.onEdit(v.id) }) {
                        Icon(
                            Icons.Filled.Edit,
                            contentDescription = aunString(R.string.studio_video_edit_cd, isolate(title)),
                            tint = f.colors.textPrimary.color
                        )
                    }
                }
            }
            if (stacked) {
                words(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = FanousTokens.Spacing.md, end = FanousTokens.Spacing.md, bottom = FanousTokens.Spacing.md)
                )
            }
            if (showReasons && !deleted) {
                AttentionChips(v.attention, { actions.canOpenReason(v, it) }, { actions.onReason(v, it) }, "attention-${v.id}")
            }
            if (!selecting && canEdit && v.status == ContentStatus.NOT_APPROVED) ReviewActions(v, enabled = !busy, actions)
            if (!deleted) {
                FailureNotice(v, retry.takeIf { !selecting }, enabled = !busy, FailureRowPadding) { actions.onRetryFailed(v) }
            }
            val uploadAgain = actions.onUploadAgain != null && v.needsUploadAgain
            if (!selecting && !deleted && uploadAgain) UploadAgainAction(v, actions)
        }
    }
}

@Composable
private fun VideoTitle(title: String, id: String, lines: Int) {
    // The title's own direction: an English title in the Arabic UI ends with its "…" on its own end.
    val style = MaterialTheme.typography.titleSmall.copy(lineHeight = 18.sp, lineBreak = LineBreak.Heading).ownDirection()
    BoxWithConstraints {
        val displayTitle = if (lines == 2) keepLastTwoWordsTogether(title, style, constraints.maxWidth) else title
        Text(
            displayTitle,
            style = style,
            color = LocalFanous.current.colors.textPrimary.color,
            maxLines = lines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("title-$id")
        )
    }
}

@Composable
private fun keepLastTwoWordsTogether(title: String, style: TextStyle, width: Int): String {
    val measurer = rememberTextMeasurer()
    return remember(title, style, width, measurer) {
        val constraints = Constraints(maxWidth = width)
        val original = measurer.measure(title, style, maxLines = 2, constraints = constraints)
        if (original.lineCount != 2 || original.hasVisualOverflow || original.getParagraphDirection(0) != ResolvedTextDirection.Ltr) {
            return@remember title
        }

        val breakBeforeLastWord = original.getLineStart(1) - 1
        if (title.getOrNull(breakBeforeLastWord) != ' ' || title.substring(breakBeforeLastWord + 1).trimEnd().any(Char::isWhitespace)) {
            return@remember title
        }

        val joined = title.replaceRange(breakBeforeLastWord, breakBeforeLastWord + 1, "\u00A0")
        val wrapped = measurer.measure(joined, style, maxLines = 2, constraints = constraints)
        if (wrapped.hasVisualOverflow || wrapped.lineCount != 2) return@remember title
        val newBreak = wrapped.getLineStart(1)
        // Never leave one word alone on the first line ("Friday" / "khutbah: patience"): balanced is better
        val firstLineWords = joined.substring(0, newBreak).trim().split(' ').size
        if (newBreak < breakBeforeLastWord && title.getOrNull(newBreak - 1) == ' ' && firstLineWords >= 2) joined else title
    }
}

/** A row's title, where its review is, its details and its date. */
@Composable
private fun VideoWords(
    v: StudioVideo,
    title: String,
    deleted: Boolean,
    queueMinutes: Int?,
    lines: Int,
    showStatus: Boolean,
    modifier: Modifier = Modifier
) {
    val f = LocalFanous.current
    Column(modifier) {
        VideoTitle(title, v.id, lines)
        reviewLine(v.review, queueMinutes).takeIf { !deleted }?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = f.colors.textPrimary.color,
                modifier = Modifier.padding(vertical = 2.dp).testTag("review-${v.id}")
            )
        }
        MetaText(metaItems(v, deleted, showStatus), lines, f.colors.textSecondary.color, Modifier.testTag("meta-${v.id}"))
        // The date on its own line under the details: a separate column left phones no room for the title.
        // A video without a date keeps the line (empty), so every row has the same height.
        if (!deleted) {
            val date = v.createdAt?.let { formatDate(it) }
            Text(
                date.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = f.colors.textMuted.color,
                modifier = if (date == null) Modifier.clearAndSetSemantics {} else Modifier.testTag("date-${v.id}")
            )
        }
    }
}

/**
 * A row's details, wrapped by hand so a separator never ends a line: an item that does not fit starts the next line
 * without its separator ("Published · Public" / "1.8K views", not "Published · Public ·" / "1.8K views").
 */
@Composable
private fun MetaText(items: List<String>, lines: Int, color: Color, modifier: Modifier) {
    // The font's own line height: the row's lines are separate texts trimmed to their glyphs, so an 18sp line height
    // spread the wrapped details further apart than the date below them
    val style = MaterialTheme.typography.bodySmall.copy(lineHeight = TextUnit.Unspecified)
    val separator = AunFormat.separator(currentLocale())
    val measurer = rememberTextMeasurer()
    BoxWithConstraints {
        val width = constraints.maxWidth
        val text = remember(items, separator, style, width, measurer) {
            metaLines(items, separator) { line ->
                !constraints.hasBoundedWidth || measurer.measure(line, style, maxLines = 1, softWrap = false).size.width <= width
            }
        }
        Text(text, style = style, color = color, maxLines = lines, overflow = TextOverflow.Ellipsis, modifier = modifier)
    }
}

/**
 * Joins [items] with [separator] (each item a direction isolate, as `joinMeta` does), starting a new line wherever the
 * next item would not [fit]: the separator before it is dropped, so no line ends or starts with one.
 */
internal fun metaLines(items: List<String>, separator: String, fits: (String) -> Boolean): String {
    val lines = mutableListOf<String>()
    var line = ""
    for (item in items.filter(String::isNotBlank).map(AunFormat::isolate)) {
        line = when {
            line.isEmpty() -> item
            fits(line + separator + item) -> line + separator + item
            else -> {
                lines += line
                item
            }
        }
    }
    if (line.isNotEmpty()) lines += line
    return lines.joinToString("\n")
}

@Composable
private fun metaItems(v: StudioVideo, deleted: Boolean, showStatus: Boolean): List<String> {
    val parts = mutableListOf<String>()
    // A list that mixes statuses (All, Needs attention) says each row's own first
    // A draft says Draft below
    v.status?.takeIf { showStatus && !deleted && !v.isDraft }?.let { statusLabels[it] }?.let { parts += stringResource(it) }
    if (deleted) {
        v.restorableUntil?.let { parts += aunString(R.string.studio_restorable_until, formatDate(it)) }
    } else {
        parts += stringResource(
            when {
                v.isDraft -> R.string.studio_draft
                v.isPublic -> R.string.studio_visibility_public
                else -> R.string.studio_visibility_private
            }
        )
        parts += viewsLabel(v.views)
    }
    // Each item stays whole ("8K views", «٨ آلاف مشاهدة»): a line breaks only between items
    return parts.map { it.replace(' ', NBSP) }
}

@Composable
internal fun formatDate(iso: String): String {
    val locale = currentLocale()
    return runCatching { AunFormat.date(Instant.parse(iso).atZone(ZoneId.systemDefault()).toLocalDate(), locale) }
        .getOrDefault(localizedDigits(iso.take(DATE_CHARS)))
}

private const val DATE_CHARS = 10
private const val NBSP = '\u00A0'

private const val LARGE_FONT = 1.3f
private const val COMPACT_DP = 400
private const val WIDE_DP = 600
