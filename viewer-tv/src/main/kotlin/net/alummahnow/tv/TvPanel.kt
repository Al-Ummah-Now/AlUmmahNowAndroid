package net.alummahnow.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

/**
 * What a button of a player opens, at the end of the screen. The remote stays in it until Back. Its first button takes the
 * focus; without any ([hasButtons]) the panel itself does.
 */
@Composable
internal fun TvPanel(
    title: String,
    modifier: Modifier = Modifier,
    hasButtons: Boolean = true,
    spacing: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = LocalFanous.current.colors
    val self = remember { FocusRequester() }
    LaunchedEffect(hasButtons) { if (!hasButtons) self.requestFocus() }
    Column(
        modifier
            .fillMaxHeight()
            .fillMaxWidth(PANEL_SHARE)
            .background(colors.surface.color)
            .focusProperties { onExit = { cancelFocusChange() } }
            .focusGroup()
            .then(if (hasButtons) Modifier else Modifier.focusRequester(self).focusable())
            .padding(horizontal = 24.dp, vertical = 28.dp)
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            color = colors.textPrimary.color,
            modifier = Modifier.padding(bottom = FanousTokens.Spacing.md).semantics { heading() }
        )
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(spacing), content = content)
        Text(
            stringResource(R.string.tv_press_back),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary.color,
            modifier = Modifier.padding(top = FanousTokens.Spacing.md)
        )
    }
}

/** The ring of what the remote is on, with a gap, so it shows around a gold button too. The room is kept without it. */
internal fun Modifier.ring(focused: Boolean, color: Color, shape: Shape = CircleShape): Modifier =
    border(RING, if (focused) color else Color.Transparent, shape).padding(RING_ROOM)

private val RING = 2.dp
internal val RING_ROOM = 4.dp
private const val PANEL_SHARE = 0.42f

/** Over the player, under a panel. */
internal const val SCRIM = 0.55f
