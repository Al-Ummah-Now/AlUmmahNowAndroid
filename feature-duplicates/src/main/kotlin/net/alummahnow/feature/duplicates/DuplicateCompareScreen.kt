package net.alummahnow.feature.duplicates

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import net.alummahnow.core.bridge.duplicates.DuplicateGroup
import net.alummahnow.core.bridge.duplicates.DuplicateVideoSummary
import net.alummahnow.core.bridge.duplicates.DuplicateVisibility
import net.alummahnow.design.components.ConfirmDialog
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FanousCard
import net.alummahnow.design.components.FanousCardShape
import net.alummahnow.design.components.FullScreenLoading
import net.alummahnow.design.components.Thumbnail
import net.alummahnow.design.format.StudioLabels
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.durationLabel
import net.alummahnow.design.format.fileSizeLabel
import net.alummahnow.design.format.listLabel
import net.alummahnow.design.format.viewsLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

/**
 * Side-by-side (tablet / >= 600dp) or stacked-with-repeated-labels (phone / < 600dp) video comparison screen
 * for a duplicate group (`AUN-DUPLICATES` §Review, remove and restore).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DuplicateCompareScreen(
    group: DuplicateGroup?,
    loading: Boolean,
    errorRes: Int?,
    selectedRemoveIds: Set<String>,
    busy: Boolean,
    canEdit: Boolean,
    canDelete: Boolean,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onPinKeeper: (String?) -> Unit,
    onToggleRemove: (String) -> Unit,
    onMoveToTrash: () -> Unit,
    onNotDuplicates: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    var confirmRemove by remember { mutableStateOf(false) }
    var confirmDismiss by remember { mutableStateOf(false) }
    val pane = stringResource(R.string.dup_compare_videos)
    val f = LocalFanous.current

    Surface(
        modifier = modifier
            .fillMaxSize()
            .semantics { paneTitle = pane }
            .testTag("duplicates-compare-screen"),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(Modifier.fillMaxSize()) {
            CompareTopBar(group = group, onBack = onBack)
            when {
                loading && group == null -> FullScreenLoading(Modifier.weight(1f))
                errorRes != null && group == null -> DuplicateErrorCard(
                    message = stringResource(errorRes),
                    onRetry = onRetry,
                    modifier = Modifier.weight(1f)
                )
                group != null -> {
                    val effectiveKeeper = group.effectiveKeeperId
                    val directlyMatched = remember(group, effectiveKeeper) { group.directlyMatchedTo(effectiveKeeper) }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.md),
                        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg)
                    ) {
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val wide = maxWidth >= COMPARE_WIDE_BREAKPOINT_DP.dp
                            if (wide) {
                                if (group.members.size <= 2) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
                                    ) {
                                        group.members.forEach { member ->
                                            CompareVideoCard(
                                                member = member,
                                                group = group,
                                                isKeeper = member.id == effectiveKeeper,
                                                isPinned = member.id == group.pinnedKeeperId,
                                                isSelectedToRemove = member.id in selectedRemoveIds,
                                                isDirectlyMatched = member.id in directlyMatched,
                                                canEdit = canEdit,
                                                canDelete = canDelete,
                                                busy = busy,
                                                onPinKeeper = onPinKeeper,
                                                onToggleRemove = onToggleRemove,
                                                compactThumb = true,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
                                    ) {
                                        group.members.forEach { member ->
                                            CompareVideoCard(
                                                member = member,
                                                group = group,
                                                isKeeper = member.id == effectiveKeeper,
                                                isPinned = member.id == group.pinnedKeeperId,
                                                isSelectedToRemove = member.id in selectedRemoveIds,
                                                isDirectlyMatched = member.id in directlyMatched,
                                                canEdit = canEdit,
                                                canDelete = canDelete,
                                                busy = busy,
                                                onPinKeeper = onPinKeeper,
                                                onToggleRemove = onToggleRemove,
                                                compactThumb = true,
                                                modifier = Modifier.width(WIDE_COMPARE_CARD_WIDTH)
                                            )
                                        }
                                    }
                                }
                            } else {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
                                ) {
                                    group.members.forEach { member ->
                                        CompareVideoCard(
                                            member = member,
                                            group = group,
                                            isKeeper = member.id == effectiveKeeper,
                                            isPinned = member.id == group.pinnedKeeperId,
                                            isSelectedToRemove = member.id in selectedRemoveIds,
                                            isDirectlyMatched = member.id in directlyMatched,
                                            canEdit = canEdit,
                                            canDelete = canDelete,
                                            busy = busy,
                                            onPinKeeper = onPinKeeper,
                                            onToggleRemove = onToggleRemove,
                                            compactThumb = false,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(FanousTokens.Spacing.sm))
                    }

                    // Pinned action footer: always reachable on phone and tablet, wraps cleanly at 200% font scale
                    HorizontalDivider(color = f.colors.divider.color)
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.md),
                        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
                    ) {
                        if (canDelete && group.canRemove && !group.crossChannel) {
                            FanousButton(
                                text = stringResource(R.string.dup_move_to_trash),
                                onClick = { confirmRemove = true },
                                kind = FanousButtonKind.Destructive,
                                enabled = selectedRemoveIds.isNotEmpty() && !busy,
                                wrap = true,
                                modifier = Modifier.testTag("compare-move-to-trash")
                            )
                        }
                        if (canEdit) {
                            FanousButton(
                                text = stringResource(R.string.dup_not_duplicates),
                                onClick = { confirmDismiss = true },
                                kind = FanousButtonKind.Secondary,
                                enabled = !busy,
                                wrap = true,
                                modifier = Modifier.testTag("compare-not-duplicates")
                            )
                        }
                        if (canEdit && !group.crossChannel && group.pinnedKeeperId != null) {
                            FanousButton(
                                text = stringResource(R.string.dup_clear_pin),
                                onClick = { onPinKeeper(null) },
                                kind = FanousButtonKind.Ghost,
                                enabled = !busy,
                                wrap = true,
                                modifier = Modifier.testTag("compare-clear-pin")
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmRemove && group != null) {
        val count = selectedRemoveIds.size
        val retentionDays = aunPlural(R.plurals.dup_days, DUPLICATES_RETENTION_DAYS, DUPLICATES_RETENTION_DAYS)
        ConfirmDialog(
            title = aunPlural(R.plurals.dup_confirm_remove_title, count, count),
            message = aunString(R.string.dup_confirm_remove_body, retentionDays),
            confirmLabel = stringResource(R.string.dup_move_to_trash),
            onConfirm = {
                confirmRemove = false
                onMoveToTrash()
            },
            onDismiss = { confirmRemove = false },
            destructive = true
        )
    }

    if (confirmDismiss && group != null) {
        ConfirmDialog(
            title = stringResource(R.string.dup_confirm_dismiss_title),
            message = stringResource(R.string.dup_confirm_dismiss_body),
            confirmLabel = stringResource(R.string.dup_not_duplicates),
            onConfirm = {
                confirmDismiss = false
                onNotDuplicates()
            },
            onDismiss = { confirmDismiss = false },
            destructive = false
        )
    }
}

@Composable
private fun CompareTopBar(group: DuplicateGroup?, onBack: () -> Unit) {
    val f = LocalFanous.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = FanousTokens.Spacing.sm, vertical = FanousTokens.Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        IconButton(onClick = onBack, modifier = Modifier.testTag("compare-back")) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.dup_back_cd),
                tint = f.colors.textPrimary.color
            )
        }
        Text(
            text = stringResource(R.string.dup_compare_videos),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = f.colors.textPrimary.color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() }
        )
        if (group != null) {
            ConfidenceBadge(group.confidence)
        }
    }
}

@Composable
private fun CompareVideoCard(
    member: DuplicateVideoSummary,
    group: DuplicateGroup,
    isKeeper: Boolean,
    isPinned: Boolean,
    isSelectedToRemove: Boolean,
    isDirectlyMatched: Boolean,
    canEdit: Boolean,
    canDelete: Boolean,
    busy: Boolean,
    onPinKeeper: (String?) -> Unit,
    onToggleRemove: (String) -> Unit,
    compactThumb: Boolean = false,
    modifier: Modifier = Modifier
) {
    val f = LocalFanous.current
    val locale = currentLocale()
    val unavailable = stringResource(R.string.dup_unavailable)
    val none = stringResource(R.string.dup_none)
    val borderMod = if (isKeeper) Modifier.border(2.dp, f.colors.primary.color, FanousCardShape) else Modifier

    FanousCard(modifier = modifier.then(borderMod).testTag("compare-card-${member.id}")) {
        val thumbMod = if (compactThumb) Modifier.widthIn(max = COMPACT_COMPARE_THUMB_WIDTH).fillMaxWidth() else Modifier.fillMaxWidth()
        Thumbnail(member.thumbnailUrl, member.durationSeconds, thumbMod)
        Spacer(Modifier.height(FanousTokens.Spacing.sm))

        if (isKeeper) {
            StatusPill(
                text = stringResource(if (isPinned) R.string.dup_pinned_keeper else R.string.dup_suggested_keeper),
                borderColor = f.colors.successText.color,
                textColor = f.colors.successText.color,
                modifier = Modifier
                    .padding(bottom = FanousTokens.Spacing.xs)
                    .testTag("keeper-badge-${member.id}")
            )
        } else if (compactThumb) {
            Spacer(Modifier.height(KEEPER_BADGE_RESERVE_HEIGHT))
        }

        BilingualTitleBlock(preview = member.preview, showSecondary = false, maxPrimaryLines = 3)
        Spacer(Modifier.height(FanousTokens.Spacing.sm))

        val secondaryTitle = member.preview.secondaryTitle(locale.language)
        if (secondaryTitle != null) {
            val secondaryLang = if (locale.language == "ar") "en" else "ar"
            val secondaryLabel = stringResource(
                if (secondaryLang == "ar") R.string.dup_title_lang_ar else R.string.dup_title_lang_en
            )
            val secondaryDir = if (secondaryLang == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr
            MetadataRow(
                label = secondaryLabel,
                value = secondaryTitle,
                valueLayoutDirection = secondaryDir
            )
        }

        val durationText = member.durationSeconds?.let { durationLabel(it) } ?: unavailable
        val sizeText = member.sizeBytes?.let { fileSizeLabel(it) } ?: unavailable
        val viewsText = viewsLabel(member.views)
        val uploadedText = formatDuplicateDate(member.uploadedAt)
        val visibilityText = stringResource(
            when {
                member.isDraft -> R.string.dup_visibility_draft
                member.visibility == DuplicateVisibility.PUBLIC -> R.string.dup_visibility_public
                member.visibility == DuplicateVisibility.UNLISTED -> R.string.dup_visibility_unlisted
                else -> R.string.dup_visibility_private
            }
        )
        val captionsList = member.captionLanguages.map { code ->
            StudioLabels.language(code)?.let { stringResource(it) } ?: code
        }
        val captionsText = if (captionsList.isEmpty()) none else listLabel(captionsList)
        val playlistsList = member.playlists.map { it.displayTitle(locale.language) }
        val playlistsText = if (playlistsList.isEmpty()) none else listLabel(playlistsList)

        MetadataRow(stringResource(R.string.dup_field_duration), durationText)
        MetadataRow(stringResource(R.string.dup_field_size), sizeText)
        MetadataRow(stringResource(R.string.dup_field_views), viewsText)
        MetadataRow(stringResource(R.string.dup_field_uploaded), uploadedText)
        MetadataRow(stringResource(R.string.dup_field_visibility), visibilityText)
        MetadataRow(stringResource(R.string.dup_field_captions), captionsText)
        MetadataRow(stringResource(R.string.dup_field_playlists), playlistsText, showDivider = false)

        Spacer(Modifier.height(FanousTokens.Spacing.sm))

        // Keep this one selector
        val canPin = canEdit && !group.crossChannel && !busy
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = canPin && !isKeeper, role = Role.RadioButton) { onPinKeeper(member.id) }
                .padding(vertical = FanousTokens.Spacing.xs)
                .testTag("keep-radio-${member.id}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)
        ) {
            RadioButton(
                selected = isKeeper,
                onClick = if (canPin && !isKeeper) ({ onPinKeeper(member.id) }) else null,
                enabled = canPin
            )
            Text(
                text = stringResource(R.string.dup_keep_this_one),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isKeeper) FontWeight.SemiBold else FontWeight.Normal,
                color = f.colors.textPrimary.color
            )
        }

        // Remove checkbox for non-keeper members
        val canSelectRemoval = !isKeeper && canDelete && group.canRemove && !group.crossChannel
        if (canSelectRemoval) {
            if (isDirectlyMatched && member.canRemove) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !busy, role = Role.Checkbox) { onToggleRemove(member.id) }
                        .padding(vertical = FanousTokens.Spacing.xs)
                        .testTag("compare-select-${member.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)
                ) {
                    Checkbox(
                        checked = isSelectedToRemove,
                        onCheckedChange = if (!busy) ({ onToggleRemove(member.id) }) else null,
                        enabled = !busy
                    )
                    Text(
                        text = stringResource(R.string.dup_select_to_remove),
                        style = MaterialTheme.typography.bodyMedium,
                        color = f.colors.textSecondary.color
                    )
                }
            } else if (!isDirectlyMatched) {
                Text(
                    text = stringResource(R.string.dup_direct_match_required),
                    style = MaterialTheme.typography.bodySmall,
                    color = f.colors.textMuted.color,
                    modifier = Modifier.padding(top = FanousTokens.Spacing.xs)
                )
            }
        }
    }
}

@Composable
private fun MetadataRow(
    label: String,
    value: String,
    showDivider: Boolean = true,
    valueLayoutDirection: LayoutDirection? = null
) {
    val f = LocalFanous.current
    val outerDir = LocalLayoutDirection.current
    val columnAlign = if (outerDir == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md),
            verticalAlignment = Alignment.Top
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = f.colors.textSecondary.color,
                modifier = Modifier.weight(0.42f)
            )
            Box(Modifier.weight(0.58f)) {
                val content: @Composable () -> Unit = {
                    Text(
                        text = value,
                        style = MaterialTheme.typography.bodySmall,
                        color = f.colors.textPrimary.color,
                        textAlign = columnAlign,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (valueLayoutDirection != null) {
                    CompositionLocalProvider(LocalLayoutDirection provides valueLayoutDirection, content = content)
                } else {
                    content()
                }
            }
        }
        if (showDivider) {
            HorizontalDivider(color = f.colors.divider.color)
        }
    }
}

private val WIDE_COMPARE_CARD_WIDTH = 360.dp
private val COMPACT_COMPARE_THUMB_WIDTH = 188.dp
private val KEEPER_BADGE_RESERVE_HEIGHT = 28.dp
