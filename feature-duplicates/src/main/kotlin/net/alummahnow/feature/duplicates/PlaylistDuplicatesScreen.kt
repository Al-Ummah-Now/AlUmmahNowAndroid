package net.alummahnow.feature.duplicates

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.alummahnow.core.bridge.duplicates.DuplicatePlaylistCollectionType
import net.alummahnow.core.bridge.duplicates.PlaylistDuplicateGroup
import net.alummahnow.core.bridge.duplicates.ViewerLibraryCollection
import net.alummahnow.core.bridge.studio.StudioPlaylist
import net.alummahnow.design.components.ConfirmDialog
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FanousCard
import net.alummahnow.design.components.FullScreenLoading
import net.alummahnow.design.components.Thumbnail
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

@Composable
fun PlaylistDuplicatesRoute(
    viewModel: PlaylistDuplicatesViewModel,
    onBack: () -> Unit,
    applySystemBarPadding: Boolean = false,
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
        PlaylistDuplicatesScreen(
            state = state,
            onBack = onBack,
            onRetry = viewModel::load,
            onLoadMore = viewModel::loadMore,
            onChooseKeeper = viewModel::chooseKeeper,
            onToggleRemove = viewModel::toggleRemoveEntry,
            onRemoveSelected = viewModel::removeSelected,
            onRetryFailedJob = viewModel::retryFailedJob,
            applySystemBarPadding = applySystemBarPadding
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

/**
 * Shared playlist duplicates cleanup screen for Studio playlist editor (`CHANNEL`) and Viewer library
 * (`PERSONAL` and `WATCH_LATER`).
 */
@Composable
fun PlaylistDuplicatesScreen(
    state: PlaylistDuplicatesUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onChooseKeeper: (videoId: String, entryId: String) -> Unit,
    onToggleRemove: (videoId: String, entryId: String) -> Unit,
    onRemoveSelected: () -> Unit,
    onRetryFailedJob: () -> Unit,
    applySystemBarPadding: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (!state.featureEnabled) return
    BackHandler(onBack = onBack)
    var confirmRemove by remember { mutableStateOf(false) }
    val f = LocalFanous.current
    val headingText = stringResource(
        if (state.collectionType == DuplicatePlaylistCollectionType.CHANNEL) {
            R.string.dup_find_duplicates
        } else {
            R.string.dup_remove_duplicates
        }
    )

    Surface(
        modifier = modifier
            .fillMaxSize()
            .then(if (applySystemBarPadding) Modifier.windowInsetsPadding(WindowInsets.systemBars) else Modifier)
            .semantics { paneTitle = headingText }
            .testTag("playlist-duplicates-screen"),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = FanousTokens.Spacing.sm, vertical = FanousTokens.Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("playlist-dup-back")) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.dup_back_cd),
                        tint = f.colors.textPrimary.color
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = state.collectionTitle.ifBlank { headingText },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = f.colors.textPrimary.color,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = stringResource(R.string.dup_playlist_heading),
                        style = MaterialTheme.typography.bodySmall,
                        color = f.colors.textSecondary.color
                    )
                }
            }

            BoxWithConstraints(Modifier.weight(1f)) {
                val columns = if (maxWidth >= COMPARE_WIDE_BREAKPOINT_DP.dp) 2 else 1

                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("playlist-dup-list"),
                    contentPadding = PaddingValues(
                        start = FanousTokens.Spacing.lg,
                        end = FanousTokens.Spacing.lg,
                        top = FanousTokens.Spacing.sm,
                        bottom = FanousTokens.Spacing.xl
                    ),
                    verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
                ) {
                    items(state.activeJobs, key = { "pl-job-${it.id}" }) { job ->
                        ActiveJobBanner(job = job)
                    }

                    state.failedJob?.let { failed ->
                        item(key = "pl-failed-job") {
                            FailedJobBanner(failed = failed, onRetry = onRetryFailedJob)
                        }
                    }

                    when {
                        state.errorRes != null && state.groups.isEmpty() -> {
                            item(key = "pl-error") {
                                DuplicateErrorCard(message = stringResource(state.errorRes), onRetry = onRetry)
                            }
                        }
                        state.loading && state.groups.isEmpty() -> {
                            item(key = "pl-loading") {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(220.dp),
                                    contentAlignment = Alignment.Center
                                ) { FullScreenLoading() }
                            }
                        }
                        state.groups.isEmpty() -> {
                            item(key = "pl-empty") {
                                DuplicateEmptyState(message = stringResource(R.string.dup_empty_playlist))
                            }
                        }
                        else -> {
                            item(key = "pl-hint") {
                                Text(
                                    text = stringResource(R.string.dup_playlist_choose_keeper),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = f.colors.textSecondary.color
                                )
                            }
                            if (columns > 1) {
                                items(state.groups.chunked(columns), key = { r -> r.joinToString("-") { it.videoId } }) { row ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
                                    ) {
                                        row.forEach { group ->
                                            PlaylistGroupCard(
                                                group = group,
                                                keeperEntryId = state.keepersByVideo[group.videoId] ?: group.suggestedKeeperEntryId,
                                                selectedRemovals = state.removalsByVideo[group.videoId].orEmpty(),
                                                busy = state.busy || state.hasActiveJob,
                                                onChooseKeeper = { entryId -> onChooseKeeper(group.videoId, entryId) },
                                                onToggleRemove = { entryId -> onToggleRemove(group.videoId, entryId) },
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            } else {
                                items(state.groups, key = { it.videoId }) { group ->
                                    PlaylistGroupCard(
                                        group = group,
                                        keeperEntryId = state.keepersByVideo[group.videoId] ?: group.suggestedKeeperEntryId,
                                        selectedRemovals = state.removalsByVideo[group.videoId].orEmpty(),
                                        busy = state.busy || state.hasActiveJob,
                                        onChooseKeeper = { entryId -> onChooseKeeper(group.videoId, entryId) },
                                        onToggleRemove = { entryId -> onToggleRemove(group.videoId, entryId) }
                                    )
                                }
                            }
                        }
                    }

                    if (state.nextCursor != null) {
                        item(key = "pl-more") {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                TextButton(onClick = onLoadMore, enabled = !state.loadingMore) {
                                    Text(stringResource(R.string.dup_load_more))
                                }
                            }
                        }
                    }
                }
            }

            if (state.groups.isNotEmpty()) {
                val count = state.totalSelectedRemovals
                HorizontalDivider(color = f.colors.divider.color)
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.md)
                ) {
                    val wide = maxWidth >= COMPARE_WIDE_BREAKPOINT_DP.dp
                    FanousButton(
                        text = aunPlural(R.plurals.dup_remove_entries_button, count, count),
                        onClick = { confirmRemove = true },
                        kind = FanousButtonKind.Destructive,
                        enabled = count > 0 && !state.busy && !state.hasActiveJob,
                        wrap = true,
                        modifier = Modifier
                            .align(if (wide) Alignment.CenterEnd else Alignment.Center)
                            .then(if (wide) Modifier.widthIn(min = 220.dp, max = 360.dp) else Modifier.fillMaxWidth())
                            .testTag("playlist-dup-remove-submit")
                    )
                }
            }
        }
    }

    if (confirmRemove) {
        val count = state.totalSelectedRemovals
        ConfirmDialog(
            title = aunPlural(R.plurals.dup_confirm_playlist_remove_title, count, count),
            message = stringResource(R.string.dup_confirm_playlist_remove_body),
            confirmLabel = stringResource(R.string.dup_remove_duplicates),
            onConfirm = {
                confirmRemove = false
                onRemoveSelected()
            },
            onDismiss = { confirmRemove = false },
            destructive = true
        )
    }
}

@Composable
private fun PlaylistGroupCard(
    group: PlaylistDuplicateGroup,
    keeperEntryId: String,
    selectedRemovals: Set<String>,
    busy: Boolean,
    onChooseKeeper: (String) -> Unit,
    onToggleRemove: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val f = LocalFanous.current
    FanousCard(modifier = modifier.fillMaxWidth().testTag("playlist-dup-group-${group.videoId}")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (group.available && group.video != null) {
                Thumbnail(group.video!!.thumbnailUrl, group.video!!.durationSeconds, Modifier.width(PLAYLIST_THUMB_WIDTH))
                BilingualTitleBlock(
                    preview = group.video!!,
                    showSecondary = false,
                    maxPrimaryLines = 2,
                    modifier = Modifier.weight(1f)
                )
            } else {
                Text(
                    text = stringResource(R.string.dup_playlist_unavailable_video),
                    style = MaterialTheme.typography.titleSmall,
                    color = f.colors.textSecondary.color,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Spacer(Modifier.height(FanousTokens.Spacing.sm))
        HorizontalDivider(color = f.colors.divider.color)

        group.entries.forEachIndexed { idx, entry ->
            val isKeeper = entry.id == keeperEntryId
            val isRemoving = entry.id in selectedRemovals
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !busy && !isKeeper, role = Role.RadioButton) { onChooseKeeper(entry.id) }
                    .padding(vertical = FanousTokens.Spacing.xs)
                    .testTag("playlist-entry-${entry.id}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)
            ) {
                RadioButton(
                    selected = isKeeper,
                    onClick = if (!busy && !isKeeper) ({ onChooseKeeper(entry.id) }) else null,
                    enabled = !busy,
                    modifier = Modifier.testTag("playlist-keep-${entry.id}")
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = aunString(R.string.dup_playlist_position, entry.position),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isKeeper) FontWeight.SemiBold else FontWeight.Normal,
                        color = f.colors.textPrimary.color
                    )
                    entry.addedAt?.let { added ->
                        Text(
                            text = aunString(R.string.dup_playlist_added, formatDuplicateDate(added)),
                            style = MaterialTheme.typography.bodySmall,
                            color = f.colors.textSecondary.color
                        )
                    }
                }
                if (isKeeper) {
                    StatusBadge(
                        text = stringResource(R.string.dup_playlist_kept_badge),
                        tintColor = f.colors.successText.color
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .clickable(enabled = !busy, role = Role.Checkbox) { onToggleRemove(entry.id) }
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.dup_playlist_remove_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = f.colors.textSecondary.color
                        )
                        Checkbox(
                            checked = isRemoving,
                            onCheckedChange = if (!busy) ({ onToggleRemove(entry.id) }) else null,
                            enabled = !busy,
                            modifier = Modifier.testTag("playlist-remove-check-${entry.id}")
                        )
                    }
                }
            }
            if (idx < group.entries.lastIndex) {
                HorizontalDivider(color = f.colors.divider.color)
            }
        }
    }
}

/**
 * Studio playlist editor list with the `Find duplicates` action (visible only when `duplicatesEnabled` is true).
 */
@Composable
fun StudioPlaylistsScreen(
    playlists: List<StudioPlaylist>,
    loading: Boolean,
    errorRes: Int?,
    duplicatesEnabled: Boolean,
    onRetry: () -> Unit,
    onFindDuplicates: (StudioPlaylist) -> Unit,
    modifier: Modifier = Modifier,
    header: (@Composable () -> Unit)? = null,
    onAddVideos: ((StudioPlaylist) -> Unit)? = null,
    addVideosLabel: String? = null
) {
    val language = currentLocale().language

    Surface(
        modifier = modifier
            .fillMaxSize()
            .testTag("studio-playlists-screen"),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(Modifier.fillMaxSize()) {
            if (header != null) {
                Box(Modifier.padding(start = FanousTokens.Spacing.lg, end = FanousTokens.Spacing.lg, top = FanousTokens.Spacing.lg)) {
                    header()
                }
            }
            Box(Modifier.weight(1f)) {
                StudioPlaylistsBody(
                    playlists,
                    loading,
                    errorRes,
                    duplicatesEnabled,
                    onRetry,
                    onFindDuplicates,
                    onAddVideos,
                    addVideosLabel,
                    language
                )
            }
        }
    }
}

@Composable
private fun StudioPlaylistsBody(
    playlists: List<StudioPlaylist>,
    loading: Boolean,
    errorRes: Int?,
    duplicatesEnabled: Boolean,
    onRetry: () -> Unit,
    onFindDuplicates: (StudioPlaylist) -> Unit,
    onAddVideos: ((StudioPlaylist) -> Unit)?,
    addVideosLabel: String?,
    language: String
) {
    when {
        errorRes != null && playlists.isEmpty() -> DuplicateErrorCard(stringResource(errorRes), onRetry)
        loading && playlists.isEmpty() -> FullScreenLoading()
        playlists.isEmpty() -> DuplicateEmptyState(stringResource(R.string.dup_studio_playlists_empty))
        else -> BoxWithConstraints(Modifier.fillMaxSize()) {
            val columns = if (maxWidth >= COMPARE_WIDE_BREAKPOINT_DP.dp) 2 else 1
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(FanousTokens.Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
            ) {
                if (columns > 1) {
                    items(playlists.chunked(columns), key = { row -> row.joinToString("-") { it.id } }) { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
                        ) {
                            row.forEach { playlist ->
                                StudioPlaylistCard(
                                    playlist = playlist,
                                    language = language,
                                    duplicatesEnabled = duplicatesEnabled,
                                    onFindDuplicates = { onFindDuplicates(playlist) },
                                    onAddVideos = onAddVideos?.let { add -> { add(playlist) } },
                                    addVideosLabel = addVideosLabel,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                } else {
                    items(playlists, key = { it.id }) { playlist ->
                        StudioPlaylistCard(
                            playlist = playlist,
                            language = language,
                            duplicatesEnabled = duplicatesEnabled,
                            onFindDuplicates = { onFindDuplicates(playlist) },
                            onAddVideos = onAddVideos?.let { add -> { add(playlist) } },
                            addVideosLabel = addVideosLabel
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioPlaylistCard(
    playlist: StudioPlaylist,
    language: String,
    duplicatesEnabled: Boolean,
    onFindDuplicates: () -> Unit,
    modifier: Modifier = Modifier,
    onAddVideos: (() -> Unit)? = null,
    addVideosLabel: String? = null
) {
    val f = LocalFanous.current
    val canAdd = onAddVideos != null && addVideosLabel != null
    FanousCard(
        modifier = modifier.fillMaxWidth().testTag("studio-playlist-${playlist.id}"),
        actions = if (duplicatesEnabled || canAdd) {
            {
                if (canAdd) {
                    FanousButton(
                        text = addVideosLabel.orEmpty(),
                        onClick = { onAddVideos?.invoke() },
                        kind = if (duplicatesEnabled) FanousButtonKind.Secondary else FanousButtonKind.Primary,
                        wrap = true,
                        modifier = Modifier.testTag("studio-playlist-add-videos-${playlist.id}")
                    )
                }
                if (canAdd && duplicatesEnabled) Spacer(Modifier.width(FanousTokens.Spacing.sm))
                if (duplicatesEnabled) {
                    FanousButton(
                        text = stringResource(R.string.dup_find_duplicates),
                        onClick = onFindDuplicates,
                        kind = FanousButtonKind.Primary,
                        wrap = true,
                        modifier = Modifier.testTag("studio-playlist-find-dup-${playlist.id}")
                    )
                }
            }
        } else {
            null
        }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
        ) {
            Icon(Icons.AutoMirrored.Filled.PlaylistPlay, contentDescription = null, tint = f.colors.primary.color)
            Column(Modifier.weight(1f)) {
                Text(
                    text = playlist.localizedTitle(language),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = f.colors.textPrimary.color,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(if (playlist.isPublic) R.string.dup_visibility_public else R.string.dup_visibility_private),
                    style = MaterialTheme.typography.bodySmall,
                    color = f.colors.textSecondary.color
                )
            }
        }
    }
}

/**
 * Signed-in viewer library showing eligible collections (Watch later + personal playlists) with the
 * `Remove duplicates` action when `duplicates` feature is enabled.
 */
@Composable
fun ViewerLibraryScreen(
    state: ViewerLibraryUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onRemoveDuplicates: (ViewerLibraryCollection) -> Unit,
    applySystemBarPadding: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (!state.featureEnabled) return
    BackHandler(onBack = onBack)
    val f = LocalFanous.current
    val language = currentLocale().language

    Surface(
        modifier = modifier
            .fillMaxSize()
            .then(if (applySystemBarPadding) Modifier.windowInsetsPadding(WindowInsets.systemBars) else Modifier)
            .testTag("viewer-library-screen"),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = FanousTokens.Spacing.sm, vertical = FanousTokens.Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("viewer-library-back")) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.dup_back_cd),
                        tint = f.colors.textPrimary.color
                    )
                }
                Text(
                    text = stringResource(R.string.dup_viewer_library_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = f.colors.textPrimary.color,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() }
                )
            }

            when {
                state.errorRes != null && state.collections.isEmpty() -> DuplicateErrorCard(
                    message = stringResource(state.errorRes),
                    onRetry = onRetry,
                    modifier = Modifier.weight(1f)
                )
                state.loading && state.collections.isEmpty() -> FullScreenLoading(Modifier.weight(1f))
                state.collections.isEmpty() -> DuplicateEmptyState(
                    message = stringResource(R.string.dup_viewer_library_empty),
                    modifier = Modifier.weight(1f)
                )
                else -> BoxWithConstraints(Modifier.weight(1f)) {
                    val columns = if (maxWidth >= COMPARE_WIDE_BREAKPOINT_DP.dp) 2 else 1
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("viewer-library-list"),
                        contentPadding = PaddingValues(FanousTokens.Spacing.lg),
                        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
                    ) {
                        if (columns > 1) {
                            items(state.collections.chunked(columns), key = { r -> r.joinToString("-") { it.id } }) { row ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
                                ) {
                                    row.forEach { collection ->
                                        ViewerCollectionCard(
                                            collection = collection,
                                            language = language,
                                            onRemoveDuplicates = { onRemoveDuplicates(collection) },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        } else {
                            items(state.collections, key = { "${it.type.apiValue}-${it.id}" }) { collection ->
                                ViewerCollectionCard(
                                    collection = collection,
                                    language = language,
                                    onRemoveDuplicates = { onRemoveDuplicates(collection) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewerCollectionCard(
    collection: ViewerLibraryCollection,
    language: String,
    onRemoveDuplicates: () -> Unit,
    modifier: Modifier = Modifier
) {
    val f = LocalFanous.current
    val isWatchLater = collection.type == DuplicatePlaylistCollectionType.WATCH_LATER
    val title = if (isWatchLater) {
        stringResource(R.string.dup_viewer_watch_later)
    } else {
        collection.displayTitle(language)
    }

    FanousCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("viewer-collection-${collection.type.apiValue}-${collection.id}"),
        actions = {
            FanousButton(
                text = stringResource(R.string.dup_remove_duplicates),
                onClick = onRemoveDuplicates,
                kind = FanousButtonKind.Primary,
                wrap = true,
                modifier = Modifier.testTag("viewer-remove-dup-${collection.id}")
            )
        }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
        ) {
            Icon(
                imageVector = if (isWatchLater) Icons.Filled.WatchLater else Icons.AutoMirrored.Filled.PlaylistPlay,
                contentDescription = null,
                tint = f.colors.primary.color
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = f.colors.textPrimary.color,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                collection.itemCount?.let { count ->
                    Text(
                        text = aunPlural(R.plurals.dup_video_count, count, count),
                        style = MaterialTheme.typography.bodySmall,
                        color = f.colors.textSecondary.color
                    )
                }
            }
        }
    }
}

private val PLAYLIST_THUMB_WIDTH = 88.dp
