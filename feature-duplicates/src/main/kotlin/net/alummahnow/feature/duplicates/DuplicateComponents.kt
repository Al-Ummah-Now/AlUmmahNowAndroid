package net.alummahnow.feature.duplicates

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import net.alummahnow.core.bridge.duplicates.DuplicateConfidence
import net.alummahnow.core.bridge.duplicates.DuplicateJob
import net.alummahnow.core.bridge.duplicates.DuplicateJobKind
import net.alummahnow.core.bridge.duplicates.DuplicateJobStatus
import net.alummahnow.core.bridge.duplicates.DuplicateVideoPreview
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FanousCard
import net.alummahnow.design.components.FanousMaterialKind
import net.alummahnow.design.components.fanousMaterial
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.localizedDigits
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

/** Confidence chip with at least 4dp vertical clearance around Arabic diacritics and ascenders. */
@Composable
fun ConfidenceBadge(confidence: DuplicateConfidence, modifier: Modifier = Modifier) {
    val f = LocalFanous.current
    val (labelRes, borderColor, textColor) = when (confidence) {
        DuplicateConfidence.EXACT -> Triple(
            R.string.dup_confidence_exact,
            f.colors.successText.color,
            f.colors.successText.color
        )
        DuplicateConfidence.LIKELY -> Triple(
            R.string.dup_confidence_likely,
            f.colors.primary.color,
            if (f.dark) f.colors.primaryHover.color else f.colors.link.color
        )
        DuplicateConfidence.POSSIBLE -> Triple(
            R.string.dup_confidence_possible,
            f.colors.outline.color,
            f.colors.textSecondary.color
        )
    }
    Box(
        modifier
            .border(1.dp, borderColor, CircleShape)
            .padding(horizontal = 12.dp, vertical = 5.dp)
            .testTag("confidence-badge-${confidence.apiValue}")
    ) {
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Non-interactive status badge (subtle tinted fill, no button outline) for states such as "Kept". */
@Composable
fun StatusBadge(
    text: String,
    tintColor: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier
            .background(tintColor.copy(alpha = 0.14f), RoundedCornerShape(FanousTokens.Radius.sm))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = tintColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Small outlined status pill (e.g. Suggested keeper, Pinned keeper, Cross-channel). */
@Composable
fun StatusPill(
    text: String,
    borderColor: Color,
    textColor: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier
            .border(1.dp, borderColor, CircleShape)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Displays a video's primary title in the UI language, rendering any supplied non-Arabic title in its own
 * language-labeled isolated block (never mixed inline into an Arabic UI line).
 */
@Composable
fun BilingualTitleBlock(
    preview: DuplicateVideoPreview,
    showSecondary: Boolean = false,
    maxPrimaryLines: Int = 2,
    modifier: Modifier = Modifier
) {
    val uiLang = currentLocale().language
    val primary = preview.primaryTitle(uiLang)
    val primaryLang = preview.primaryTitleLanguage(uiLang)
    val primaryDir = if (primaryLang == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr
    val secondary = if (showSecondary) preview.secondaryTitle(uiLang) else null
    val secondaryLang = if (uiLang == "ar") "en" else "ar"
    val secondaryDir = if (secondaryLang == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr
    val f = LocalFanous.current

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (primaryLang != uiLang) {
            val primaryLangLabel = stringResource(if (primaryLang == "ar") R.string.dup_title_lang_ar else R.string.dup_title_lang_en)
            Text(
                text = primaryLangLabel,
                style = MaterialTheme.typography.labelSmall,
                color = f.colors.textMuted.color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        CompositionLocalProvider(LocalLayoutDirection provides primaryDir) {
            Text(
                text = primary,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = f.colors.textPrimary.color,
                maxLines = maxPrimaryLines,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp)
            )
        }
        if (secondary != null) {
            val langLabel = stringResource(if (secondaryLang == "ar") R.string.dup_title_lang_ar else R.string.dup_title_lang_en)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) { contentDescription = "$langLabel: $secondary" },
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = langLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = f.colors.textMuted.color,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                CompositionLocalProvider(LocalLayoutDirection provides secondaryDir) {
                    Text(
                        text = secondary,
                        style = MaterialTheme.typography.bodySmall,
                        color = f.colors.textSecondary.color,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                    )
                }
            }
        }
    }
}

/** Active background job banner with polite TalkBack live-region announcements. */
@Composable
fun ActiveJobBanner(job: DuplicateJob, modifier: Modifier = Modifier) {
    val f = LocalFanous.current
    val shape = RoundedCornerShape(FanousTokens.Radius.lg)
    val title = when {
        job.kind == DuplicateJobKind.SCAN -> stringResource(R.string.dup_scan_in_progress)
        job.status == DuplicateJobStatus.QUEUED -> stringResource(R.string.dup_job_queued)
        job.kind == DuplicateJobKind.REMOVE -> stringResource(R.string.dup_job_running_remove)
        job.kind == DuplicateJobKind.BULK_REMOVE -> stringResource(R.string.dup_job_running_bulk)
        job.kind == DuplicateJobKind.PLAYLIST_REMOVE -> stringResource(R.string.dup_job_running_playlist)
        job.kind == DuplicateJobKind.RESTORE -> stringResource(R.string.dup_job_running_restore)
        else -> stringResource(R.string.dup_scan_in_progress)
    }
    val progressLabel = job.total?.takeIf { it > 0 }?.let { total ->
        aunString(R.string.dup_job_progress, job.processed.coerceIn(0, total), total)
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .fanousMaterial(FanousMaterialKind.Raised, shape)
            .padding(FanousTokens.Spacing.md)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag("active-job-${job.kind.apiValue}"),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = f.colors.textPrimary.color,
                modifier = Modifier.weight(1f)
            )
            if (progressLabel != null) {
                Text(
                    text = progressLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = f.colors.textSecondary.color
                )
            }
        }
        val total = job.total
        if (total != null && total > 0 && job.status != DuplicateJobStatus.QUEUED) {
            LinearProgressIndicator(
                progress = { (job.processed.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                color = f.colors.primary.color
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = f.colors.primary.color
            )
        }
    }
}

/** Failed job card with friendly localized message and Retry button for the user's own job. */
@Composable
fun FailedJobBanner(
    failed: FailedDuplicateJob,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val f = LocalFanous.current
    FanousCard(
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Assertive }
            .testTag("failed-job-banner"),
        actions = {
            FanousButton(
                text = stringResource(R.string.dup_retry),
                onClick = onRetry,
                kind = FanousButtonKind.Primary,
                modifier = Modifier.testTag("failed-job-retry")
            )
        }
    ) {
        Text(
            text = stringResource(R.string.dup_job_failed),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = f.colors.errorText.color
        )
        Text(
            text = stringResource(failed.errorRes),
            style = MaterialTheme.typography.bodyMedium,
            color = f.colors.textSecondary.color,
            modifier = Modifier.padding(top = FanousTokens.Spacing.xs)
        )
    }
}

@Composable
fun DuplicateErrorCard(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val f = LocalFanous.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(FanousTokens.Spacing.lg),
        contentAlignment = Alignment.Center
    ) {
        FanousCard(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("duplicates-error"),
            actions = {
                FanousButton(
                    text = stringResource(R.string.dup_retry),
                    onClick = onRetry,
                    kind = FanousButtonKind.Primary,
                    modifier = Modifier.testTag("duplicates-retry")
                )
            }
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyLarge,
                color = f.colors.textPrimary.color
            )
        }
    }
}

@Composable
fun DuplicateEmptyState(
    message: String,
    modifier: Modifier = Modifier
) {
    val f = LocalFanous.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(FanousTokens.Spacing.xxl)
            .testTag("duplicates-empty"),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = f.colors.textSecondary.color
        )
    }
}

@Composable
internal fun formatDuplicateDate(iso: String): String {
    val locale = currentLocale()
    return runCatching { AunFormat.date(Instant.parse(iso).atZone(ZoneId.systemDefault()).toLocalDate(), locale) }
        .getOrDefault(localizedDigits(iso.take(ISO_DATE_PREFIX)))
}

@Composable
internal fun formatDuplicateDateTime(iso: String): String {
    val locale = currentLocale()
    return runCatching { AunFormat.dateTime(Instant.parse(iso).atZone(ZoneId.systemDefault()), locale) }
        .getOrDefault(localizedDigits(iso.take(ISO_DATE_PREFIX)))
}

private const val ISO_DATE_PREFIX = 10
internal const val COMPARE_WIDE_BREAKPOINT_DP = 600
