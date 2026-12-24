package net.alummahnow.admin.board

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.QueryStats
import androidx.compose.material.icons.outlined.SyncProblem
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.unit.dp
import net.alummahnow.admin.R
import net.alummahnow.core.bridge.admin.AdminPart
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.format.aunString
import net.alummahnow.design.theme.FanousTokens

/** The title and message of a failure, with its icon and tag. */
private class FailureWords(val tag: String, val title: Int, val message: Int, val icon: ImageVector)

private val AdminFailure.words: FailureWords
    get() = when (this) {
        AdminFailure.OFFLINE ->
            FailureWords("offline", R.string.board_state_offline, R.string.board_state_offline_message, Icons.Outlined.WifiOff)
        AdminFailure.FORBIDDEN ->
            FailureWords("forbidden", R.string.board_state_forbidden, R.string.board_state_forbidden_message, Icons.Outlined.Lock)
        AdminFailure.OFF ->
            FailureWords("off", R.string.board_state_off, R.string.board_state_off_message, Icons.Outlined.PowerSettingsNew)
        // The session closes the app on its own; until it has, the page says that loading failed.
        AdminFailure.SIGNED_OUT, AdminFailure.PASSKEY, AdminFailure.MISSING, AdminFailure.SERVER ->
            FailureWords("failed", R.string.board_state_failed, R.string.board_state_failed_message, Icons.Outlined.SyncProblem)
    }

/** The content once it is there; before that a wait or the reason there is none, and over old content a line saying so. */
internal fun <T : Any> LazyStaggeredGridScope.fetched(
    source: Fetched<T>,
    onRetry: () -> Unit,
    content: LazyStaggeredGridScope.(T) -> Unit
) {
    val value = source.value
    val failure = source.failure
    when {
        value != null -> {
            if (failure != null) item(span = StaggeredGridItemSpan.FullLine) { StaleLine(source, failure, onRetry) }
            content(value)
        }
        failure != null -> item { FailureCard(failure, onRetry) }
        else -> item(span = StaggeredGridItemSpan.FullLine) { LoadingCard() }
    }
}

/** A part of the figures: its cards, or why this account or this moment has none. */
internal fun <T> LazyStaggeredGridScope.part(part: AdminPart<T>, content: LazyStaggeredGridScope.(T) -> Unit) {
    when (part) {
        is AdminPart.Ok -> content(part.it)
        AdminPart.Forbidden -> item {
            NothingCard(
                Icons.Outlined.Lock,
                stringResource(R.string.board_state_forbidden),
                stringResource(R.string.board_state_forbidden_message),
                Modifier.testTag("state-forbidden")
            )
        }
        AdminPart.Unavailable -> item { UnavailableCard() }
    }
}

/** The server could not read these figures: that is not "nothing". */
@Composable
internal fun UnavailableCard() {
    NothingCard(
        Icons.Outlined.QueryStats,
        stringResource(R.string.board_state_unavailable),
        stringResource(R.string.board_state_unavailable_message),
        Modifier.testTag("state-unavailable")
    )
}

@Composable
internal fun LoadingCard() {
    Box(Modifier.fillMaxWidth().heightIn(min = 220.dp).testTag("state-loading"), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
internal fun FailureCard(failure: AdminFailure, onRetry: () -> Unit) {
    val words = failure.words
    NothingCard(words.icon, stringResource(words.title), stringResource(words.message), Modifier.testTag("state-${words.tag}")) {
        FanousButton(stringResource(R.string.retry), onRetry, Modifier.testTag("state-retry"), kind = FanousButtonKind.Primary)
    }
}

/** Above figures that could not be brought up to date. */
@Composable
private fun StaleLine(source: Fetched<*>, failure: AdminFailure, onRetry: () -> Unit) {
    val readAt = source.readAt?.let { clock(it) }.orEmpty()
    NoteLine(failure.words.icon, aunString(R.string.board_state_old, readAt), "state-old", onRetry)
}

/** Something that could not be read, on one line, with Retry. */
@Composable
internal fun NoteLine(icon: ImageVector, text: String, tag: String, onRetry: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        Icon(icon, contentDescription = null, tint = muted, modifier = Modifier.size(20.dp))
        Text(text, Modifier.weight(1f), color = muted, style = MaterialTheme.typography.bodyMedium)
        FanousButton(stringResource(R.string.retry), onRetry, small = true)
    }
}

internal val AdminFailure.icon: ImageVector get() = words.icon

/** Why the server did not take what was asked about [id]. */
@Composable
internal fun RefusalLine(id: String, action: ServerAction, modifier: Modifier = Modifier) {
    val refusal = action.refusal?.takeIf { it.id == id } ?: return
    IconLine(
        Icons.Outlined.ErrorOutline,
        stringResource(BoardCodes.REFUSED.name(refusal.name) ?: R.string.board_refused_failed),
        modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("refused"),
        alert = true
    )
}

@Composable
internal fun IconLine(icon: ImageVector, text: String, modifier: Modifier = Modifier, alert: Boolean = false) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
        Icon(icon, contentDescription = null, tint = if (alert) bad else muted, modifier = Modifier.size(20.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = if (alert) bad else muted)
    }
}
