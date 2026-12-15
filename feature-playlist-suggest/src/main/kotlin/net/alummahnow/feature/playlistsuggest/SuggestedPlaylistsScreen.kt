package net.alummahnow.feature.playlistsuggest

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import net.alummahnow.core.bridge.playlistsuggest.SuggestVisibility
import net.alummahnow.core.bridge.playlistsuggest.SuggestionStatus
import net.alummahnow.core.bridge.playlistsuggest.SuggestionSummary
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FanousCard
import net.alummahnow.design.components.FanousChip
import net.alummahnow.design.components.FanousMaterialKind
import net.alummahnow.design.components.Thumbnail
import net.alummahnow.design.components.fanousMaterial
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.isolate
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

/** What the Suggested playlists screen can do; [SuggestedPlaylistsViewModel] implements it in the app. */
interface SuggestedPlaylistsActions {
    fun selectStatus(status: SuggestionStatus)
    fun retry()
    fun loadMore()
    fun findSuggestions()
    fun toggleReview(id: String)
    fun retryReview()
    fun toggleMember(videoId: String)
    fun setAllTicked(ticked: Boolean)
    fun setTitleEn(text: String)
    fun setTitleAr(text: String)
    fun setVisibility(visibility: SuggestVisibility)
    fun create()
    fun notNow(summary: SuggestionSummary)
    fun showAgain(summary: SuggestionSummary)
    fun clearNotice()
}

private fun SuggestedPlaylistsViewModel.asActions() = object : SuggestedPlaylistsActions {
    private val vm = this@asActions
    override fun selectStatus(status: SuggestionStatus) = vm.selectStatus(status)
    override fun retry() = vm.retry()
    override fun loadMore() = vm.loadMore()
    override fun findSuggestions() = vm.findSuggestions()
    override fun toggleReview(id: String) = vm.toggleReview(id)
    override fun retryReview() = vm.retryReview()
    override fun toggleMember(videoId: String) = vm.toggleMember(videoId)
    override fun setAllTicked(ticked: Boolean) = vm.setAllTicked(ticked)
    override fun setTitleEn(text: String) = vm.setTitleEn(text)
    override fun setTitleAr(text: String) = vm.setTitleAr(text)
    override fun setVisibility(visibility: SuggestVisibility) = vm.setVisibility(visibility)
    override fun create() = vm.create()
    override fun notNow(summary: SuggestionSummary) = vm.notNow(summary)
    override fun showAgain(summary: SuggestionSummary) = vm.showAgain(summary)
    override fun clearNotice() = vm.clearNotice()
}

/** Studio › Playlists › Suggested. [onOpenPlaylist] opens a playlist just created from a suggestion. */
@Composable
fun SuggestedPlaylistsRoute(
    viewModel: SuggestedPlaylistsViewModel,
    onBack: () -> Unit,
    onOpenPlaylist: (id: String, name: String) -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val language = currentLocale().language
    SuggestedPlaylistsScreen(
        state = state,
        actions = viewModel.asActions(),
        onBack = onBack,
        onOpenPlaylist = { created ->
            viewModel.clearCreated()
            onOpenPlaylist(created.playlistId, created.nameIn(language))
        }
    )
}

@Composable
fun SuggestedPlaylistsScreen(
    state: SuggestedPlaylistsUiState,
    actions: SuggestedPlaylistsActions,
    onBack: () -> Unit,
    onOpenPlaylist: (CreatedNotice) -> Unit,
    modifier: Modifier = Modifier,
    now: Instant = Instant.now()
) {
    val f = LocalFanous.current
    LaunchedEffect(state.notice) {
        if (state.notice != null) {
            kotlinx.coroutines.delay(NOTICE_MS)
            actions.clearNotice()
        }
    }
    Surface(modifier = modifier.fillMaxSize().testTag("suggested-playlists-screen"), color = MaterialTheme.colorScheme.background) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val wide = maxWidth >= WIDE_DP.dp
            val listState = rememberLazyListState()
            // A new playlist's confirmation is the list's second item: bring it into view, wherever the form was scrolled.
            val createdId = state.created?.playlistId
            LaunchedEffect(createdId) {
                if (createdId != null) listState.animateScrollToItem(1)
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().widthIn(max = MAX_CONTENT_DP.dp).testTag("suggest-list"),
                contentPadding = PaddingValues(
                    start = FanousTokens.Spacing.lg,
                    end = FanousTokens.Spacing.lg,
                    top = FanousTokens.Spacing.lg,
                    bottom = FanousTokens.Spacing.xxl
                ),
                verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
            ) {
                item(key = "header") { Header(state, actions, onBack, now, wide) }
                state.created?.let { created -> item(key = "created") { CreatedCard(created, onOpenPlaylist) } }
                state.notice?.let { res ->
                    item(key = "notice") {
                        Text(
                            text = stringResource(res),
                            style = MaterialTheme.typography.bodyMedium,
                            color = f.colors.textSecondary.color,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("suggest-notice")
                        )
                    }
                }
                when {
                    state.loading && state.items.isEmpty() -> items(SKELETONS) { SuggestionSkeleton() }
                    state.loadError != null && state.items.isEmpty() -> item(key = "error") {
                        MessageCard(
                            title = stringResource(state.loadError),
                            body = null,
                            action = stringResource(R.string.pls_try_again),
                            onAction = actions::retry,
                            tag = "suggest-load-error"
                        )
                    }
                    state.items.isEmpty() -> item(key = "empty") {
                        if (state.status == SuggestionStatus.DISMISSED) {
                            MessageCard(stringResource(R.string.pls_empty_dismissed), null, null, null, "suggest-empty")
                        } else {
                            MessageCard(
                                title = stringResource(R.string.pls_empty_title),
                                body = stringResource(R.string.pls_empty_body),
                                action = null,
                                onAction = null,
                                tag = "suggest-empty"
                            )
                        }
                    }
                    else -> {
                        items(state.items, key = { it.id }) { summary ->
                            SuggestionCard(
                                summary = summary,
                                review = state.review?.takeIf { it.id == summary.id },
                                busy = summary.id in state.busyIds,
                                wide = wide,
                                actions = actions
                            )
                        }
                        if (state.nextCursor != null) {
                            item(key = "more") {
                                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    FanousButton(
                                        text = stringResource(R.string.pls_load_more),
                                        onClick = actions::loadMore,
                                        enabled = !state.loadingMore,
                                        modifier = Modifier.testTag("suggest-load-more")
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Header(state: SuggestedPlaylistsUiState, actions: SuggestedPlaylistsActions, onBack: () -> Unit, now: Instant, wide: Boolean) {
    val f = LocalFanous.current
    Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
        Row(
            Modifier
                .heightIn(min = 44.dp)
                .clickable(role = Role.Button, onClick = onBack)
                .padding(end = FanousTokens.Spacing.sm)
                .testTag("suggest-back"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = f.colors.textSecondary.color)
            Text(
                stringResource(R.string.pls_back_to_playlists),
                style = MaterialTheme.typography.bodyMedium,
                color = f.colors.textSecondary.color
            )
        }
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)) {
                Text(
                    text = stringResource(R.string.pls_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = f.colors.textPrimary.color,
                    modifier = Modifier.semantics { heading() }
                )
                Text(stringResource(R.string.pls_intro), style = MaterialTheme.typography.bodyMedium, color = f.colors.textSecondary.color)
                Text(
                    text = lastCheckedLabel(state.lastScannedAt, now),
                    style = MaterialTheme.typography.bodySmall,
                    color = f.colors.textMuted.color,
                    modifier = Modifier.testTag("suggest-last-checked")
                )
            }
            if (wide) FindButton(state, actions)
        }
        if (!wide) FindButton(state, actions)
        if (state.scanning) ScanningBanner()
        if (state.scanFailed && !state.scanning) {
            MessageCard(
                title = stringResource(R.string.pls_scan_failed),
                body = null,
                action = stringResource(R.string.pls_try_again),
                onAction = actions::findSuggestions,
                tag = "suggest-scan-failed"
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
            modifier = Modifier.padding(top = FanousTokens.Spacing.xs)
        ) {
            FanousChip(
                text = stringResource(R.string.pls_filter_open),
                selected = state.status == SuggestionStatus.OPEN,
                onClick = { actions.selectStatus(SuggestionStatus.OPEN) },
                modifier = Modifier.testTag("suggest-filter-open")
            )
            FanousChip(
                text = stringResource(R.string.pls_filter_dismissed),
                selected = state.status == SuggestionStatus.DISMISSED,
                onClick = { actions.selectStatus(SuggestionStatus.DISMISSED) },
                modifier = Modifier.testTag("suggest-filter-dismissed")
            )
        }
    }
}

@Composable
private fun FindButton(state: SuggestedPlaylistsUiState, actions: SuggestedPlaylistsActions) {
    FanousButton(
        text = stringResource(R.string.pls_find),
        onClick = actions::findSuggestions,
        icon = Icons.Filled.Refresh,
        enabled = !state.scanning,
        wrap = true,
        modifier = Modifier.testTag("suggest-find")
    )
}

@Composable
private fun ScanningBanner() {
    val f = LocalFanous.current
    Column(
        Modifier
            .fillMaxWidth()
            .fanousMaterial(FanousMaterialKind.Raised, androidx.compose.foundation.shape.RoundedCornerShape(FanousTokens.Radius.lg))
            .padding(FanousTokens.Spacing.md)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag("suggest-scanning"),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        Text(
            stringResource(R.string.pls_searching),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = f.colors.textPrimary.color
        )
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = f.colors.primary.color)
    }
}

@Composable
private fun CreatedCard(created: CreatedNotice, onOpenPlaylist: (CreatedNotice) -> Unit) {
    val f = LocalFanous.current
    FanousCard(
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }.testTag("suggest-created"),
        actions = {
            FanousButton(
                text = stringResource(R.string.pls_open_playlist),
                onClick = { onOpenPlaylist(created) },
                kind = FanousButtonKind.Primary,
                wrap = true,
                modifier = Modifier.testTag("suggest-open-playlist")
            )
        }
    ) {
        Text(
            text = aunString(R.string.pls_created, isolate(created.nameIn(currentLocale().language))),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = f.colors.successText.color
        )
    }
}

@Composable
private fun MessageCard(title: String, body: String?, action: String?, onAction: (() -> Unit)?, tag: String) {
    val f = LocalFanous.current
    FanousCard(
        modifier = Modifier.fillMaxWidth().testTag(tag),
        actions = if (action != null && onAction != null) {
            {
                FanousButton(
                    text = action,
                    onClick = onAction,
                    kind = FanousButtonKind.Primary,
                    wrap = true,
                    modifier = Modifier.testTag("$tag-action")
                )
            }
        } else {
            null
        }
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = f.colors.textPrimary.color)
        if (body != null) {
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = f.colors.textSecondary.color,
                modifier = Modifier.padding(top = FanousTokens.Spacing.xs)
            )
        }
    }
}

@Composable
private fun SuggestionCard(
    summary: SuggestionSummary,
    review: SuggestionReview?,
    busy: Boolean,
    wide: Boolean,
    actions: SuggestedPlaylistsActions
) {
    val f = LocalFanous.current
    val language = currentLocale().language
    FanousCard(
        modifier = Modifier.fillMaxWidth().testTag("suggestion-${summary.id}"),
        actions = {
            if (summary.dismissed) {
                FanousButton(
                    text = stringResource(R.string.pls_show_again),
                    onClick = { actions.showAgain(summary) },
                    kind = FanousButtonKind.Primary,
                    enabled = !busy,
                    wrap = true,
                    modifier = Modifier.testTag("suggest-show-again-${summary.id}")
                )
            } else {
                FanousButton(
                    text = stringResource(R.string.pls_not_now),
                    onClick = { actions.notNow(summary) },
                    kind = FanousButtonKind.Ghost,
                    enabled = !busy && review?.creating != true,
                    wrap = true,
                    modifier = Modifier.testTag("suggest-not-now-${summary.id}")
                )
                Spacer(Modifier.padding(start = FanousTokens.Spacing.xs))
                FanousButton(
                    text = stringResource(if (review != null) R.string.pls_hide else R.string.pls_review),
                    onClick = { actions.toggleReview(summary.id) },
                    kind = FanousButtonKind.Primary,
                    enabled = !busy && review?.creating != true,
                    wrap = true,
                    modifier = Modifier.testTag("suggest-review-${summary.id}")
                )
            }
        }
    ) {
        val info: @Composable (Modifier) -> Unit = { m ->
            Column(m, verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
                    KindBadge(summary.kind)
                    Text(
                        text = suggestionMeta(summary),
                        style = MaterialTheme.typography.bodySmall,
                        color = f.colors.textSecondary.color,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                Text(
                    text = isolate(summary.titleIn(language)),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = f.colors.textPrimary.color,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                summary.otherTitle(language)?.let { other ->
                    Text(
                        text = isolate(other),
                        style = MaterialTheme.typography.bodySmall,
                        color = f.colors.textSecondary.color,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("suggestion-other-title-${summary.id}")
                    )
                }
            }
        }
        if (wide) {
            Row(horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg), verticalAlignment = Alignment.Top) {
                ThumbGrid(summary, columns = 2, modifier = Modifier.widthIn(max = 200.dp).weight(0.3f))
                info(Modifier.weight(0.7f))
            }
        } else {
            ThumbGrid(summary, columns = 4)
            Spacer(Modifier.padding(top = FanousTokens.Spacing.sm))
            info(Modifier.fillMaxWidth())
        }
        if (review != null) ReviewForm(review, wide, actions)
    }
}

@Composable
private fun ThumbGrid(summary: SuggestionSummary, columns: Int, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)) {
        summary.previews.take(4).chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)) {
                row.forEach { p -> Thumbnail(p.thumbnailUrl, null, Modifier.weight(1f)) }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewForm(review: SuggestionReview, wide: Boolean, actions: SuggestedPlaylistsActions) {
    val f = LocalFanous.current
    Column(
        Modifier.fillMaxWidth().padding(top = FanousTokens.Spacing.lg).testTag("suggest-review-form"),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
    ) {
        val suggestion = review.suggestion
        when {
            review.loading -> LinearProgressIndicator(Modifier.fillMaxWidth(), color = f.colors.primary.color)
            review.loadError != null || suggestion == null -> MessageCard(
                title = stringResource(review.loadError ?: R.string.pls_load_failed),
                body = null,
                action = stringResource(R.string.pls_try_again),
                onAction = actions::retryReview,
                tag = "suggest-review-error"
            )
            else -> {
                val enabled = !review.creating
                val en: @Composable (Modifier) -> Unit = { m ->
                    NameField(
                        review.titleEn,
                        actions::setTitleEn,
                        stringResource(R.string.pls_title_en),
                        LayoutDirection.Ltr,
                        enabled,
                        "suggest-title-en",
                        m
                    )
                }
                val ar: @Composable (Modifier) -> Unit = { m ->
                    NameField(
                        review.titleAr,
                        actions::setTitleAr,
                        stringResource(R.string.pls_title_ar),
                        LayoutDirection.Rtl,
                        enabled,
                        "suggest-title-ar",
                        m
                    )
                }
                if (wide) {
                    Row(horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)) {
                        en(Modifier.weight(1f))
                        ar(Modifier.weight(1f))
                    }
                } else {
                    en(Modifier.fillMaxWidth())
                    ar(Modifier.fillMaxWidth())
                }
                Text(
                    stringResource(R.string.pls_visibility),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = f.colors.textPrimary.color
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
                ) {
                    listOf(
                        SuggestVisibility.PUBLIC to R.string.pls_public,
                        SuggestVisibility.UNLISTED to R.string.pls_unlisted,
                        SuggestVisibility.PRIVATE to R.string.pls_private
                    ).forEach { (v, label) ->
                        FanousChip(
                            text = stringResource(label),
                            selected = review.visibility == v,
                            onClick = { actions.setVisibility(v) },
                            modifier = Modifier.testTag("suggest-visibility-${v.name.lowercase()}")
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.pls_videos_heading),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = f.colors.textPrimary.color,
                        modifier = Modifier.weight(1f)
                    )
                    Row(
                        Modifier
                            .heightIn(min = 44.dp)
                            .clickable(enabled = enabled, role = Role.Checkbox) { actions.setAllTicked(!review.allTicked) }
                            .testTag("suggest-select-all"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = review.allTicked,
                            onCheckedChange = null,
                            enabled = enabled,
                            colors = CheckboxDefaults.colors(
                                checkedColor = f.colors.primary.color,
                                checkmarkColor = f.colors.onPrimary.color
                            ),
                            modifier = Modifier.padding(end = FanousTokens.Spacing.sm)
                        )
                        Text(
                            stringResource(R.string.pls_select_all),
                            style = MaterialTheme.typography.bodyMedium,
                            color = f.colors.textPrimary.color
                        )
                    }
                }
                val rows = suggestion.members
                val columns = if (wide) 2 else 1
                rows.chunked(columns).forEach { pair ->
                    // Both cells of a pair share one height, whichever carries badges.
                    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
                        pair.forEach { m ->
                            MemberCheckRow(
                                member = m,
                                checked = m.id in review.ticked,
                                onToggle = { actions.toggleMember(m.id) },
                                overline = m.number?.let { aunString(R.string.pls_number, it) },
                                enabled = enabled,
                                thumbWidth = if (wide) 104.dp else 96.dp,
                                modifier = Modifier.weight(1f).fillMaxHeight()
                            )
                        }
                        repeat(columns - pair.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                if (suggestion.moreCount > 0) {
                    Text(
                        aunString(R.string.pls_more, suggestion.moreCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = f.colors.textSecondary.color
                    )
                }
                val message = review.validation ?: review.createError
                if (message != null) {
                    Text(
                        text = stringResource(message),
                        style = MaterialTheme.typography.bodyMedium,
                        color = f.colors.errorText.color,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive }.testTag("suggest-form-error")
                    )
                }
                Row(Modifier.fillMaxWidth()) {
                    Spacer(Modifier.weight(1f))
                    FanousButton(
                        text = if (review.creating) {
                            stringResource(R.string.pls_creating)
                        } else {
                            aunString(R.string.pls_create_count, review.ticked.size)
                        },
                        onClick = actions::create,
                        kind = FanousButtonKind.Primary,
                        enabled = enabled,
                        wrap = true,
                        modifier = Modifier.testTag("suggest-create")
                    )
                }
            }
        }
    }
}

@Composable
private fun NameField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    direction: LayoutDirection,
    enabled: Boolean,
    tag: String,
    modifier: Modifier
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = LocalFanous.current.colors.textPrimary.color
        )
        // The field's text runs in its own language's direction, whatever the UI language.
        CompositionLocalProvider(LocalLayoutDirection provides direction) {
            OutlinedTextField(
                value = value,
                onValueChange = onChange,
                enabled = enabled,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.merge(
                    TextStyle(textDirection = if (direction == LayoutDirection.Rtl) TextDirection.Rtl else TextDirection.Ltr)
                ),
                modifier = Modifier.fillMaxWidth().testTag(tag)
            )
        }
    }
}

private const val WIDE_DP = 600
private const val MAX_CONTENT_DP = 1_000
private const val SKELETONS = 3
private const val NOTICE_MS = 6_000L
