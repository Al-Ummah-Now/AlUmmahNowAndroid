package net.alummahnow.feature.studio.content

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.FailureRetry
import net.alummahnow.core.bridge.studio.ReprocessOutcome
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.isolate
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.feature.studio.R

/**
 * Why a video failed, in the web's words; null for one that did not, or when the server gave no reason. A reason this app
 * doesn't know is said as the general one.
 */
@StringRes
internal fun failureText(v: StudioVideo): Int? = when {
    v.status != ContentStatus.FAILED -> null
    // The server keeps no reason for a scheduled publish that failed, only that it did.
    v.failureKind == "publish" -> R.string.studio_failure_publish
    else -> v.failureReason?.let { FAILURES[it] ?: R.string.studio_failure_unknown }
}

internal val FAILURES = mapOf(
    "audio_only" to R.string.studio_failure_audio_only,
    "half_written" to R.string.studio_failure_half_written,
    "unreadable" to R.string.studio_failure_unreadable,
    "colour_unsupported" to R.string.studio_failure_colour_unsupported,
    "too_long" to R.string.studio_failure_too_long,
    "source_changed" to R.string.studio_failure_source_changed,
    "source_missing" to R.string.studio_failure_source_missing,
    "upload_missing" to R.string.studio_failure_upload_missing,
    "container_start_failed" to R.string.studio_failure_container_start_failed,
    "capacity_full" to R.string.studio_failure_capacity_full,
    "container_refused" to R.string.studio_failure_container_refused,
    "source_not_ready" to R.string.studio_failure_source_not_ready,
    "launch_lost" to R.string.studio_failure_launch_lost,
    "container_stopped" to R.string.studio_failure_container_stopped,
    "container_restarted" to R.string.studio_failure_container_restarted,
    "attempt_timeout" to R.string.studio_failure_attempt_timeout,
    "container_silent" to R.string.studio_failure_container_silent,
    "upload_failed" to R.string.studio_failure_upload_failed,
    "start_failed" to R.string.studio_failure_start_failed,
    "stalled" to R.string.studio_failure_stalled,
    "no_video_stream" to R.string.studio_failure_no_video_stream,
    "encode_failed" to R.string.studio_failure_encode_failed,
    "bunny_failed" to R.string.studio_failure_bunny_failed,
    "unknown" to R.string.studio_failure_unknown
)

@StringRes
internal fun outcomeText(outcome: ReprocessOutcome): Int = when (outcome) {
    ReprocessOutcome.QUEUED -> R.string.studio_failure_queued
    ReprocessOutcome.COOLDOWN -> R.string.studio_failure_cooldown
    ReprocessOutcome.TEAM_REVIEW -> R.string.studio_failure_team_review
    ReprocessOutcome.UPLOAD_AGAIN, ReprocessOutcome.SKIPPED -> R.string.studio_failure_not_eligible
    ReprocessOutcome.UNAVAILABLE -> R.string.studio_failure_unavailable
}

/** Why a video failed, and Process again or Try publishing again where that fixes it. Nothing for other videos. */
@Composable
internal fun FailureNotice(v: StudioVideo, retry: FailureRetry?, enabled: Boolean, modifier: Modifier = Modifier, onRetry: () -> Unit) {
    val reason = failureText(v)
    if (reason == null && retry == null) return
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
        reason?.let {
            Text(
                stringResource(it),
                style = MaterialTheme.typography.bodySmall,
                color = LocalFanous.current.colors.textPrimary.color,
                modifier = Modifier.testTag("failure-${v.id}")
            )
        }
        retry?.let {
            val text = stringResource(
                if (it == FailureRetry.PROCESS_AGAIN) R.string.studio_failure_process_again else R.string.studio_failure_publish_again
            )
            val title = v.titleLocalized[currentLocale().language]?.takeIf(String::isNotBlank) ?: v.title
            val label = aunString(R.string.studio_failure_action_cd, text, isolate(title))
            FanousButton(
                text,
                onRetry,
                kind = FanousButtonKind.Primary,
                icon = Icons.Filled.Refresh,
                enabled = enabled,
                wrap = true,
                modifier = Modifier.align(Alignment.End).testTag("retry-${v.id}").semantics { contentDescription = label }
            )
        }
    }
}

/** The notice under a row, inside its card. */
internal val FailureRowPadding = Modifier.padding(
    start = FanousTokens.Spacing.md,
    end = FanousTokens.Spacing.md,
    bottom = FanousTokens.Spacing.md
)
