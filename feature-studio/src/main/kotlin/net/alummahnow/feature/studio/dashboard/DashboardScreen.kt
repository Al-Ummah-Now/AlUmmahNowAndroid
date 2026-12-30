package net.alummahnow.feature.studio.dashboard

import androidx.annotation.StringRes
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.alummahnow.core.bridge.studio.ContentCounts
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.design.components.ErrorState
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FanousCard
import net.alummahnow.design.components.FanousMaterialKind
import net.alummahnow.design.components.FullScreenLoading
import net.alummahnow.design.components.Thumbnail
import net.alummahnow.design.components.fanousLayers
import net.alummahnow.design.components.fanousMaterial
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.compactCount
import net.alummahnow.design.format.countLabel
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.numberLabel
import net.alummahnow.design.format.ownDirection
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.feature.studio.PullableMessage
import net.alummahnow.feature.studio.R
import net.alummahnow.feature.studio.Refreshable
import net.alummahnow.feature.studio.content.formatDate
import net.alummahnow.feature.studio.studioText

/**
 * The Dashboard: the upload note (only for someone who can upload), the counts, then recent uploads, comments
 * awaiting review, drafts and scheduled. A section that is off or outside the tier is not there at all; one that
 * failed says so in its own card with Try again.
 */
@Composable
fun DashboardScreen(
    state: DashboardUiState,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onCommentAction: (String, HeldCommentAction) -> Unit = { _, _ -> },
    onMoreComments: () -> Unit = {},
    onOpenVideo: ((String) -> Unit)? = null,
    /** Opens Content on the videos a tile or a section counts; null leaves them plain. */
    onOpenStatus: ((ContentStatus) -> Unit)? = null,
    /** Pulling the page down reads it again; null leaves that out. */
    onPull: (suspend () -> Unit)? = null
) {
    // The page paints its own background in every state (as Content and Analytics), whatever draws behind it.
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        when (state) {
            DashboardUiState.Loading -> FullScreenLoading()
            is DashboardUiState.Error -> Refreshable(onPull) {
                PullableMessage { ErrorState(studioText(state.message), onRetry) }
            }
            is DashboardUiState.Content -> Refreshable(onPull) {
                BoxWithConstraints(Modifier.fillMaxSize().testTag("dashboard")) {
                    val wide = maxWidth >= WIDE
                    val columns = when {
                        maxWidth >= WIDE -> STATUSES
                        maxWidth >= MEDIUM -> 3
                        else -> 2
                    }
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(if (wide) FanousTokens.Spacing.xl else FanousTokens.Spacing.lg),
                        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg)
                    ) {
                        // Identity lives only in the navigation (the header avatar or the rail), never on the page. No "you can
                        // upload" note: it told nothing (the Upload tab says so), and without uploads there is none either.
                        state.counts?.let { c -> Counts(c, columns, onOpenStatus) }
                        val recent: @Composable (Modifier) -> Unit = {
                            VideosSection(
                                it,
                                R.string.studio_dashboard_recent,
                                R.string.studio_dashboard_recent_empty,
                                state.recent,
                                onRetry,
                                onOpenVideo,
                                "recent",
                                onOpenStatus?.let { open -> { open(ContentStatus.ALL) } }
                            )
                        }
                        val comments: @Composable (Modifier) -> Unit = {
                            CommentsSection(it, state, onRetry, onCommentAction, onMoreComments)
                        }
                        val drafts: @Composable (Modifier) -> Unit = {
                            VideosSection(
                                it,
                                R.string.studio_status_drafts,
                                R.string.studio_dashboard_drafts_empty,
                                state.drafts,
                                onRetry,
                                onOpenVideo,
                                "drafts",
                                onOpenStatus?.let { open -> { open(ContentStatus.DRAFTS) } }
                            )
                        }
                        val scheduled: @Composable (Modifier) -> Unit = {
                            VideosSection(
                                it,
                                R.string.studio_status_scheduled,
                                R.string.studio_dashboard_scheduled_empty,
                                state.scheduled,
                                onRetry,
                                onOpenVideo,
                                "scheduled",
                                onOpenStatus?.let { open -> { open(ContentStatus.SCHEDULED) } }
                            )
                        }
                        // Tablets: recent uploads on one side, and comments, drafts and scheduled stacked on the other, so the whole
                        // page fits one screen in both languages (Arabic lines are taller). Phones: one card under another.
                        if (wide && state.recent != DashboardSection.Hidden) {
                            Row(horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg), verticalAlignment = Alignment.Top) {
                                recent(Modifier.weight(1f))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg)) {
                                    comments(Modifier.fillMaxWidth())
                                    drafts(Modifier.fillMaxWidth())
                                    scheduled(Modifier.fillMaxWidth())
                                }
                            }
                        } else {
                            recent(Modifier.fillMaxWidth())
                            comments(Modifier.fillMaxWidth())
                            drafts(Modifier.fillMaxWidth())
                            scheduled(Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Counts(c: ContentCounts, columns: Int, onOpen: ((ContentStatus) -> Unit)?) {
    Text(
        stringResource(R.string.studio_dashboard_counts),
        style = MaterialTheme.typography.titleMedium,
        color = LocalFanous.current.colors.textPrimary.color,
        modifier = Modifier.semantics { heading() }
    )
    // In review and Not approved only with a video in them, as Content's tabs.
    val tiles = listOfNotNull(
        Triple(ContentStatus.PUBLISHED, R.string.studio_status_published, c.published),
        Triple(ContentStatus.SCHEDULED, R.string.studio_status_scheduled, c.scheduled),
        Triple(ContentStatus.DRAFTS, R.string.studio_status_drafts, c.drafts),
        Triple(ContentStatus.PROCESSING, R.string.studio_status_processing, c.processing),
        Triple(ContentStatus.IN_REVIEW, R.string.studio_status_in_review, c.inReview).takeIf { c.inReview > 0 },
        Triple(ContentStatus.NOT_APPROVED, R.string.studio_status_not_approved, c.notApproved).takeIf { c.notApproved > 0 },
        Triple(ContentStatus.FAILED, R.string.studio_status_failed, c.failed)
    )
    // Equal tiles in rows that fill the width: five across on tablets (more make two even rows), three or two on phones.
    val across = if (columns < STATUSES || tiles.size <= STATUSES) columns else (tiles.size + 1) / 2
    tiles.chunked(across).forEach { chunk ->
        Row(horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)) {
            chunk.forEach { (status, label, value) ->
                StatTile(
                    stringResource(label),
                    value,
                    Modifier.weight(1f).testTag("dashboard-count-${status.name.lowercase()}"),
                    alert = status == ContentStatus.FAILED && value > 0,
                    onClick = onOpen?.let { open -> { open(status) } }
                )
            }
            repeat(across - chunk.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun SectionTitle(@StringRes title: Int) {
    Text(
        stringResource(title),
        style = MaterialTheme.typography.titleMedium,
        color = LocalFanous.current.colors.textPrimary.color,
        modifier = Modifier.padding(bottom = FanousTokens.Spacing.sm).semantics { heading() }
    )
}

/** A section card; its footer has See all, or Try again when it failed (the whole Dashboard reloads). */
@Composable
private fun SectionCard(
    modifier: Modifier,
    @StringRes title: Int,
    failed: Boolean,
    onRetry: () -> Unit,
    seeAll: (@Composable RowScope.() -> Unit)? = null,
    body: @Composable () -> Unit
) {
    FanousCard(
        modifier,
        actions = if (failed) {
            { FanousButton(stringResource(net.alummahnow.design.R.string.aun_retry), onRetry, kind = FanousButtonKind.Ghost) }
        } else {
            seeAll
        }
    ) {
        SectionTitle(title)
        body()
    }
}

@Composable
private fun QuietLine(text: String, modifier: Modifier = Modifier) {
    Text(text, color = LocalFanous.current.colors.textSecondary.color, modifier = modifier)
}

@Composable
private fun VideosSection(
    modifier: Modifier,
    @StringRes title: Int,
    @StringRes empty: Int,
    section: DashboardSection<List<StudioVideo>>,
    onRetry: () -> Unit,
    onOpenVideo: ((String) -> Unit)?,
    tag: String,
    onSeeAll: (() -> Unit)?
) {
    if (section == DashboardSection.Hidden) return
    val seeAll: (@Composable RowScope.() -> Unit)? = onSeeAll
        ?.takeIf { (section as? DashboardSection.Ready)?.value?.isNotEmpty() == true }
        ?.let { open ->
            {
                val label = aunString(R.string.studio_dashboard_see_all_cd, stringResource(title))
                FanousButton(
                    stringResource(R.string.studio_dashboard_see_all),
                    open,
                    Modifier.testTag("dashboard-$tag-all").semantics { contentDescription = label },
                    kind = FanousButtonKind.Ghost
                )
            }
        }
    SectionCard(modifier.testTag("dashboard-$tag"), title, section is DashboardSection.Failed, onRetry, seeAll) {
        when (section) {
            is DashboardSection.Failed -> {
                QuietLine(stringResource(R.string.studio_dashboard_section_failed))
                QuietLine(stringResource(section.message))
            }
            is DashboardSection.Ready -> if (section.value.isEmpty()) {
                QuietLine(stringResource(empty), Modifier.testTag("dashboard-$tag-empty"))
            } else {
                section.value.forEach { v -> DashboardVideoRow(v, onOpenVideo) }
            }
            DashboardSection.Hidden -> Unit
        }
    }
}

/**
 * A video in a section: its thumbnail, title, status, and the date on its own line (kept, empty, when a video has no
 * date, so rows match in height); the whole row opens the video's editor.
 */
@Composable
private fun DashboardVideoRow(v: StudioVideo, onOpenVideo: ((String) -> Unit)?) {
    val f = LocalFanous.current
    val title = v.titleLocalized[currentLocale().language]?.takeIf { it.isNotBlank() } ?: v.title
    val narrow = LocalConfiguration.current.screenWidthDp < NARROW_DP
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onOpenVideo != null) Modifier.clickable(role = Role.Button) { onOpenVideo(v.id) } else Modifier)
            .padding(vertical = FanousTokens.Spacing.sm)
            .testTag("dashboard-video-${v.id}"),
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Thumbnail(v.thumbnailUrl, v.durationSeconds?.toLong(), Modifier.width(if (narrow) 80.dp else 96.dp))
        Column(Modifier.weight(1f)) {
            // A tighter line height, so a title that wraps reads as one title.
            Text(
                title,
                style = LocalTextStyle.current.ownDirection(),
                color = f.colors.textPrimary.color,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            v.status?.let {
                Text(stringResource(statusLabel(it)), style = MaterialTheme.typography.bodySmall, color = f.colors.textSecondary.color)
            }
            val date = v.createdAt?.let { formatDate(it) }
            Text(
                date.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = f.colors.textMuted.color,
                maxLines = 1,
                modifier = if (date == null) Modifier.clearAndSetSemantics {} else Modifier
            )
        }
    }
}

@StringRes
private fun statusLabel(s: ContentStatus): Int = when (s) {
    ContentStatus.PUBLISHED -> R.string.studio_status_published
    ContentStatus.SCHEDULED -> R.string.studio_status_scheduled
    ContentStatus.DRAFTS -> R.string.studio_draft
    ContentStatus.PROCESSING -> R.string.studio_status_processing
    ContentStatus.IN_REVIEW -> R.string.studio_status_in_review
    ContentStatus.NOT_APPROVED -> R.string.studio_status_not_approved
    ContentStatus.FAILED -> R.string.studio_status_failed
    ContentStatus.DELETED -> R.string.studio_status_deleted
    ContentStatus.ALL -> R.string.studio_status_all
    ContentStatus.NEEDS_ATTENTION -> R.string.studio_status_needs_attention
}

@Composable
private fun CommentsSection(
    modifier: Modifier,
    state: DashboardUiState.Content,
    onRetry: () -> Unit,
    onAction: (String, HeldCommentAction) -> Unit,
    onMore: () -> Unit
) {
    val section = state.comments
    if (section == DashboardSection.Hidden) return
    SectionCard(modifier.testTag("dashboard-comments"), R.string.studio_dashboard_comments, section is DashboardSection.Failed, onRetry) {
        state.commentMessage?.let {
            val colors = LocalFanous.current.colors
            Text(
                studioText(it),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = if (state.commentError) colors.errorText.color else colors.textPrimary.color
            )
        }
        when (section) {
            is DashboardSection.Failed -> {
                QuietLine(stringResource(R.string.studio_dashboard_section_failed))
                QuietLine(stringResource(section.message))
            }
            is DashboardSection.Ready -> if (section.value.held == 0 && section.value.nextCursor == null) {
                QuietLine(stringResource(R.string.studio_dashboard_comments_empty), Modifier.testTag("dashboard-comments-empty"))
            } else {
                Text(
                    countLabel(R.plurals.studio_dashboard_comments_held, section.value.held.toLong()),
                    // Accent text uses link (readable in every theme), never the button gold.
                    color = LocalFanous.current.colors.link.color,
                    fontWeight = FontWeight.SemiBold
                )
                HeldCommentRows(section.value.items, state.pendingComments, state.changedComments, state.loadingMoreComments, onAction)
                if (section.value.nextCursor != null) {
                    FanousButton(
                        stringResource(if (state.loadingMoreComments) R.string.studio_held_pending else R.string.studio_held_more),
                        onMore,
                        enabled = state.pendingComments.isEmpty() && !state.loadingMoreComments
                    )
                }
            }
            DashboardSection.Hidden -> Unit
        }
    }
}

/**
 * A count: the number large, the status under it, on the card material; `alert` turns the number red. A count of 1,000 or
 * more is compact ("4.8K", «٤٫٨ ألف»; owner 2026-11-21); `exact` shows the full value of measures such as watch hours.
 * With [onClick] it is a button to what it counts: a chevron, and the hover material while pressed or pointed at.
 */
@Composable
fun StatTile(
    label: String,
    value: Number,
    modifier: Modifier = Modifier,
    alert: Boolean = false,
    exact: Boolean = false,
    onClick: (() -> Unit)? = null,
    /** The value in its own words, such as a length of time. */
    shown: String? = null
) {
    val f = LocalFanous.current
    val shape = RoundedCornerShape(FanousTokens.Radius.lg)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val opens = if (onClick == null) {
        Modifier.semantics(mergeDescendants = true) {}
    } else {
        Modifier
            .heightIn(min = 48.dp)
            .then(if (pressed || hovered) Modifier.fanousLayers(f.material.hover, shape) else Modifier)
            .clip(shape)
            .clickable(interaction, LocalIndication.current, role = Role.Button, onClick = onClick)
    }
    Column(modifier.fanousMaterial(FanousMaterialKind.Card, shape).then(opens).padding(FanousTokens.Spacing.lg)) {
        // Fixed line heights: the Arabic font's taller metrics otherwise make Arabic tiles taller than English ones.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                when {
                    shown != null -> shown
                    exact && value is Double -> AunFormat.number(value, currentLocale(), minFraction = 1)
                    exact || value.toLong() < COMPACT_FROM -> numberLabel(value.toLong())
                    else -> compactCount(value.toLong())
                },
                fontSize = 26.sp,
                lineHeight = 32.sp,
                style = LocalTextStyle.current.copy(lineHeightStyle = TIGHT),
                fontWeight = FontWeight.Bold,
                color = if (alert) f.colors.errorText.color else f.colors.textPrimary.color,
                modifier = Modifier.weight(1f)
            )
            if (onClick != null) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = f.colors.textSecondary.color,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Text(
            label,
            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp, lineHeightStyle = TIGHT),
            color = f.colors.textSecondary.color,
            maxLines = 1
        )
    }
}

private val WIDE = 840.dp
private val MEDIUM = 520.dp
private const val STATUSES = 5
private const val COMPACT_FROM = 1_000L
private const val NARROW_DP = 400
private val TIGHT = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both)
