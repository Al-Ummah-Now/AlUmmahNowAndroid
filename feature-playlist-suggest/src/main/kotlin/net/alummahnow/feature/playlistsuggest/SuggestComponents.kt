package net.alummahnow.feature.playlistsuggest

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.alummahnow.core.bridge.playlistsuggest.SuggestVisibility
import net.alummahnow.core.bridge.playlistsuggest.SuggestionKind
import net.alummahnow.core.bridge.playlistsuggest.SuggestionMember
import net.alummahnow.design.components.Thumbnail
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.isolate
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

/** A small tinted label (kind, Private, Draft, "In «name»"): never a button outline. */
@Composable
fun SuggestBadge(text: String, tint: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .background(tint.copy(alpha = 0.16f), RoundedCornerShape(FanousTokens.Radius.sm))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun KindBadge(kind: SuggestionKind, modifier: Modifier = Modifier) {
    val f = LocalFanous.current
    when (kind) {
        SuggestionKind.SERIES -> SuggestBadge(
            stringResource(R.string.pls_kind_series),
            f.colors.successText.color,
            modifier.testTag("kind-series")
        )
        else -> SuggestBadge(stringResource(R.string.pls_kind_topic), f.colors.textSecondary.color, modifier.testTag("kind-topic"))
    }
}

/** The member's badges: Private, Unlisted, Draft, Scheduled, Short, "In «playlist»" (one per playlist). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MemberBadges(member: SuggestionMember, modifier: Modifier = Modifier) {
    val f = LocalFanous.current
    val muted = f.colors.textSecondary.color
    val labels = buildList {
        when (member.visibility) {
            SuggestVisibility.PRIVATE -> add(stringResource(R.string.pls_badge_private))
            SuggestVisibility.UNLISTED -> add(stringResource(R.string.pls_badge_unlisted))
            else -> Unit
        }
        if (member.isDraft) add(stringResource(R.string.pls_badge_draft))
        if (member.scheduledPublishAt != null) add(stringResource(R.string.pls_badge_scheduled))
        if (member.isShort) add(stringResource(R.string.pls_badge_short))
        member.playlists.forEach { add(aunString(R.string.pls_in_playlist, isolate(it.title))) }
    }
    if (labels.isEmpty()) return
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)
    ) {
        labels.forEach { SuggestBadge(it, muted) }
    }
}

/**
 * One video as a checkbox row: thumbnail with its duration, an optional line above the title (number, reason) and
 * the badges. The whole row toggles; a ticked row carries the accent bar on its start edge.
 */
@Composable
fun MemberCheckRow(
    member: SuggestionMember,
    checked: Boolean,
    onToggle: () -> Unit,
    overline: String?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    thumbWidth: Dp = 112.dp,
    trailingNote: String? = null,
    tag: String = "member-${member.id}"
) {
    val f = LocalFanous.current
    val language = currentLocale().language
    val title = member.preview.titleIn(language)
    val cd = aunString(if (checked) R.string.pls_remove_video_cd else R.string.pls_add_video_cd, title)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(RoundedCornerShape(FanousTokens.Radius.md))
            .background(f.colors.surfaceRaised.color.copy(alpha = if (checked) 0.9f else 0.55f))
            .clickable(enabled = enabled, role = Role.Checkbox, onClick = onToggle)
            .semantics(mergeDescendants = true) { contentDescription = cd }
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(56.dp)
                .background(if (checked) f.colors.primary.color else Color.Transparent)
        )
        Checkbox(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = CheckboxDefaults.colors(
                checkedColor = f.colors.primary.color,
                checkmarkColor = f.colors.onPrimary.color,
                uncheckedColor = f.colors.outline.color
            ),
            modifier = Modifier.padding(horizontal = FanousTokens.Spacing.xs).testTag("$tag-check")
        )
        Thumbnail(
            url = member.preview.thumbnailUrl,
            durationSeconds = member.preview.durationSeconds?.toLong(),
            modifier = Modifier.width(thumbWidth).padding(vertical = FanousTokens.Spacing.sm)
        )
        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = FanousTokens.Spacing.md, vertical = FanousTokens.Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            if (overline != null) {
                Text(
                    text = overline,
                    style = MaterialTheme.typography.labelSmall,
                    color = f.colors.textSecondary.color,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = isolate(title),
                // Balanced breaks keep a trailing number from sitting alone on the second line.
                style = MaterialTheme.typography.bodyMedium.copy(lineBreak = LineBreak.Heading),
                fontWeight = FontWeight.SemiBold,
                color = f.colors.textPrimary.color,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            MemberBadges(member)
            if (trailingNote != null) {
                Text(
                    text = trailingNote,
                    style = MaterialTheme.typography.labelSmall,
                    color = f.colors.textMuted.color,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** Grey blocks in the shape of a suggestion card while the list loads. */
@Composable
fun SuggestionSkeleton(modifier: Modifier = Modifier) {
    val f = LocalFanous.current
    val block = f.colors.surfaceRaised.color
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(FanousTokens.Radius.lg))
            .background(f.colors.surface.color)
            .padding(FanousTokens.Spacing.lg)
            .testTag("suggest-skeleton"),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
            repeat(4) {
                Box(Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(FanousTokens.Radius.sm)).background(block))
            }
        }
        Box(Modifier.fillMaxWidth(0.35f).height(14.dp).clip(RoundedCornerShape(4.dp)).background(block))
        Box(Modifier.fillMaxWidth(0.7f).height(20.dp).clip(RoundedCornerShape(4.dp)).background(block))
        Box(Modifier.height(36.dp).width(96.dp).clip(RoundedCornerShape(18.dp)).background(block))
    }
}
