package net.alummahnow.feature.collaborations

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

/** Runs [block]; a failure is logged by its kind only, and a cancelled call stays cancelled. */
internal suspend fun <T> attempt(what: String, block: suspend () -> T): Result<T> {
    val result = runCatching { block() }
    result.exceptionOrNull()?.let { e ->
        if (e is CancellationException) throw e
        AunLog.w("collaborations", "$what failed", "type" to e.javaClass.simpleName, "error" to e.message)
    }
    return result
}

@Composable
internal fun Help(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, color = LocalFanous.current.colors.textSecondary.color, style = MaterialTheme.typography.bodySmall)

/** What came of an action, read out by TalkBack. */
@Composable
internal fun Notice(text: String, isError: Boolean, modifier: Modifier = Modifier) {
    val colors = LocalFanous.current.colors
    Text(
        text,
        modifier.fillMaxWidth().testTag("collab-notice").semantics {
            liveRegion = if (isError) LiveRegionMode.Assertive else LiveRegionMode.Polite
        },
        color = (if (isError) colors.errorText else colors.successText).color,
        style = MaterialTheme.typography.bodyMedium
    )
}

/** A failed read, and Try again. */
@Composable
internal fun LoadFailure(onRetry: () -> Unit) {
    Column(Modifier.testTag("collab-load-error"), verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
        Notice(stringResource(R.string.collab_load_failed), isError = true)
        FanousButton(stringResource(DesignR.string.aun_retry), onRetry, Modifier.heightIn(min = 48.dp).testTag("collab-retry"))
    }
}

/** An invitation's state: its word with an icon, never a colour alone. */
@Composable
internal fun StateChip(state: RowState) {
    val colors = LocalFanous.current.colors
    val (icon, text) = stateLook(state)
    val fill = when (state) {
        RowState.WAITING -> colors.primary
        RowState.ACCEPTED -> colors.successText
        RowState.REFUSED -> colors.errorFill
        else -> null
    }
    val ink = when (state) {
        RowState.WAITING -> if (LocalFanous.current.dark) colors.primary else colors.link
        RowState.ACCEPTED -> colors.successText
        RowState.REFUSED -> colors.errorText
        RowState.NEW -> colors.textPrimary
        else -> colors.textSecondary
    }.color
    val surface = if (fill != null) {
        Modifier.background(fill.color.copy(alpha = CHIP_TINT), CircleShape)
    } else {
        Modifier.border(1.dp, colors.outline.color, CircleShape)
    }
    Row(
        surface.padding(horizontal = 10.dp, vertical = 4.dp).semantics(mergeDescendants = true) {}.testTag("collab-state-" + state.name),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(14.dp))
        Text(
            stringResource(text),
            color = ink,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
            maxLines = 1,
            softWrap = false
        )
    }
}

private fun stateLook(state: RowState): Pair<ImageVector, Int> = when (state) {
    RowState.NEW -> Icons.AutoMirrored.Outlined.Send to R.string.collab_state_new
    RowState.REFUSED -> Icons.Outlined.Close to R.string.collab_state_refused
    RowState.WAITING -> Icons.Outlined.Schedule to R.string.collab_state_waiting
    RowState.ACCEPTED -> Icons.Outlined.Check to R.string.collab_state_accepted
    RowState.DECLINED -> Icons.Outlined.Close to R.string.collab_state_declined
    RowState.EXPIRED -> Icons.Outlined.Schedule to R.string.collab_state_expired
    RowState.WITHDRAWN -> Icons.AutoMirrored.Outlined.Logout to R.string.collab_state_withdrawn
}

private const val CHIP_TINT = 0.18f
