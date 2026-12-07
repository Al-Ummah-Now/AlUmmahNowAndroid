package net.alummahnow.feature.studio.content

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.ZoneId
import net.alummahnow.core.bridge.studio.BulkChanges
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.design.components.ConfirmDialog
import net.alummahnow.design.components.ErrorState
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FanousMaterialKind
import net.alummahnow.design.components.FanousTabRow
import net.alummahnow.design.components.Thumbnail
import net.alummahnow.design.components.fanousMaterial
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.joinMeta
import net.alummahnow.design.format.localizedDigits
import net.alummahnow.design.format.viewsLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.feature.studio.R
import net.alummahnow.feature.studio.studioText

/** Wires [ContentViewModel]; [onEdit] opens the single-video editor. */
@Composable
fun ContentRoute(viewModel: ContentViewModel, onEdit: (String) -> Unit, modifier: Modifier = Modifier) {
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
        ContentScreen(state, viewModel.actions(onEdit))
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

private fun partial(resources: android.content.res.Resources, plural: Int, ok: Int, failed: Int): String =
    if (failed == 0) resources.aunPlural(plural, ok, ok) else resources.aunString(R.string.studio_bulk_partial, ok, failed)

class ContentActions(
    val onStatus: (ContentStatus) -> Unit,
    val onQuery: (String) -> Unit,
    val onPickSuggestion: (net.alummahnow.core.bridge.studio.StudioSuggestion) -> Unit,
    val onToggle: (String) -> Unit,
    val onSelectAll: () -> Unit,
    val onClearSelection: () -> Unit,
    val onEdit: (String) -> Unit,
    val onBulkEdit: (BulkChanges) -> Unit,
    val onDelete: () -> Unit,
    val onRestore: () -> Unit,
    val onDeleteForever: (String) -> Unit,
    val onRetry: () -> Unit,
    val onLoadMore: () -> Unit,
    val onResubmit: (String) -> Unit = {},
    val onAppeal: (String) -> Unit = {},
    val onSendAppeal: (String) -> Unit = {},
    val onCloseAppeal: () -> Unit = {}
)

fun ContentViewModel.actions(onEdit: (String) -> Unit) = ContentActions(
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
    onBulkEdit = ::bulkEdit,
    onDelete = { delete() },
    onRestore = { restore() },
    onDeleteForever = ::deleteForever,
    onRetry = ::load,
    onLoadMore = ::loadMore,
    onResubmit = ::resubmit,
    onAppeal = { openAppeal(it) },
    onSendAppeal = ::sendAppeal,
    onCloseAppeal = { closeAppeal() }
)

private val tabLabels = mapOf(
    ContentStatus.PUBLISHED to R.string.studio_status_published,
    ContentStatus.SCHEDULED to R.string.studio_status_scheduled,
    ContentStatus.DRAFTS to R.string.studio_status_drafts,
    ContentStatus.PROCESSING to R.string.studio_status_processing,
    ContentStatus.IN_REVIEW to R.string.studio_status_in_review,
    ContentStatus.NOT_APPROVED to R.string.studio_status_not_approved,
    ContentStatus.FAILED to R.string.studio_status_failed,
    ContentStatus.DELETED to R.string.studio_status_deleted
)

@Composable
fun ContentScreen(state: ContentUiState, actions: ContentActions, modifier: Modifier = Modifier) {
    var bulkOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmForever by remember { mutableStateOf<StudioVideo?>(null) }
    val deleted = state.status == ContentStatus.DELETED
    val tabs = state.tabs.map { it to tabLabels.getValue(it) }

    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            // Status chips, the selected one gold (as Apple's), in one row; those without room are under More.
            FanousTabRow(
                labels = tabs.map { (_, label) -> stringResource(label) },
                selected = tabs.indexOfFirst { (status, _) -> status == state.status },
                onSelect = { actions.onStatus(tabs[it].first) },
                tag = { if (it == null) "status-more" else "status-${tabs[it].first.apiValue}" }
            )
            if (state.selecting) {
                SelectionBar(state, deleted, onBulkEdit = { bulkOpen = true }, onDelete = { confirmDelete = true }, actions = actions)
            } else {
                SearchBox(state, actions)
            }
            when {
                state.error != null && state.videos.isEmpty() -> ErrorState(studioText(state.error), actions.onRetry)
                state.loading && state.videos.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                state.videos.isEmpty() -> Box(
                    Modifier.fillMaxSize().padding(FanousTokens.Spacing.xl),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (state.query.isBlank()) {
                            stringResource(
                                when (state.status) {
                                    ContentStatus.IN_REVIEW -> R.string.studio_empty_in_review
                                    ContentStatus.NOT_APPROVED -> R.string.studio_empty_not_approved
                                    else -> R.string.studio_content_empty
                                }
                            )
                        } else {
                            aunString(R.string.studio_content_empty_search, isolate(state.query))
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.testTag("content-empty")
                    )
                }
                else -> VideoList(state, actions, onDeleteForever = { confirmForever = it })
            }
        }
    }

    state.appeal?.let { AppealDialog(it, onSend = actions.onSendAppeal, onClose = actions.onCloseAppeal) }
    if (bulkOpen) {
        BulkEditSheet(count = state.selected.size, onApply = {
            bulkOpen = false
            actions.onBulkEdit(it)
        }, onDismiss = { bulkOpen = false })
    }
    if (confirmDelete) {
        val n = state.selected.size
        ConfirmDialog(
            title = aunPlural(R.plurals.studio_delete_title, n, n),
            message = studioText(if (state.softDelete) R.string.studio_delete_body_soft else R.string.studio_delete_body_hard),
            confirmLabel = stringResource(R.string.studio_delete),
            onConfirm = {
                confirmDelete = false
                actions.onDelete()
            },
            onDismiss = { confirmDelete = false }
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
private fun SearchBox(state: ContentUiState, actions: ContentActions) {
    val resources = LocalResources.current
    Column(Modifier.padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.sm)) {
        OutlinedTextField(
            value = state.query,
            onValueChange = actions.onQuery,
            placeholder = { Text(stringResource(R.string.studio_search_hint)) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (state.query.isNotEmpty()) {
                    IconButton(onClick = {
                        actions.onQuery("")
                    }) { Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.studio_search_clear_cd)) }
                }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("content-search")
        )
        if (state.suggestions.isNotEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                modifier = Modifier.fillMaxWidth().testTag("content-suggestions").semantics {
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = resources.aunString(R.string.studio_suggestions_count, state.suggestions.size)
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
                if (canTap || canSelect) {
                    Modifier.combinedClickable(
                        enabled = canTap || canSelect,
                        onClick = {
                            if (selecting || deleted) {
                                if (canSelect) actions.onToggle(v.id)
                            } else if (canEdit) {
                                actions.onEdit(v.id)
                            }
                        },
                        onLongClick = if (canSelect) ({ actions.onToggle(v.id) }) else null
                    )
                } else {
                    Modifier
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
        val words: @Composable (Modifier) -> Unit = { VideoWords(v, title, deleted, queueMinutes, if (stacked) 4 else 2, it) }
        Column {
            Row(
                Modifier.padding(FanousTokens.Spacing.sm),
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
            if (!selecting && canEdit && v.status == ContentStatus.NOT_APPROVED) ReviewActions(v, enabled = !busy, actions)
        }
    }
}

@Composable
private fun VideoTitle(title: String, id: String, lines: Int) {
    val style = MaterialTheme.typography.titleSmall.copy(lineHeight = 18.sp, lineBreak = LineBreak.Heading)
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
        if (newBreak < breakBeforeLastWord && title.getOrNull(newBreak - 1) == ' ') joined else title
    }
}

/** A row's title, where its review is, its details and its date. */
@Composable
private fun VideoWords(v: StudioVideo, title: String, deleted: Boolean, queueMinutes: Int?, lines: Int, modifier: Modifier = Modifier) {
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
        Text(
            meta(v, deleted),
            style = MaterialTheme.typography.bodySmall,
            color = f.colors.textSecondary.color,
            maxLines = lines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("meta-${v.id}")
        )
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

@Composable
private fun meta(v: StudioVideo, deleted: Boolean): String {
    val parts = mutableListOf<String>()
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
    return joinMeta(parts)
}

@Composable
internal fun formatDate(iso: String): String {
    val locale = currentLocale()
    return runCatching { AunFormat.date(Instant.parse(iso).atZone(ZoneId.systemDefault()).toLocalDate(), locale) }
        .getOrDefault(localizedDigits(iso.take(DATE_CHARS)))
}

private const val DATE_CHARS = 10

private const val LARGE_FONT = 1.3f
private const val COMPACT_DP = 400
private const val WIDE_DP = 600
