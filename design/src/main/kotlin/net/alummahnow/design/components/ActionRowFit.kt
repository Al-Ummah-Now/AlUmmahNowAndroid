package net.alummahnow.design.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

/**
 * How much room a one-line action row has (the website's `useActionRowFit`, widest first): every label, then
 * [ICONS] (the pills that name an action drop the word and keep the icon), then [TIGHT] (smaller gaps, no comment
 * count, a narrower Like).
 */
enum class ActionRowFit { FULL, ICONS, TIGHT }

/** The layout the enclosing [FittingActionRow] chose; [ActionRowFit.FULL] outside one. */
val LocalActionRowFit = staticCompositionLocalOf { ActionRowFit.FULL }

/**
 * The watch page's action row as the website keeps it: always one line, never scrolled. It tries [ActionRowFit.FULL]
 * first and steps down the ladder while the content is wider than the row, as `useActionRowFit` does. A new width or
 * new [keys] (another video, another viewer) starts again from [ActionRowFit.FULL].
 */
@Composable
fun FittingActionRow(vararg keys: Any?, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    var fit by remember(*keys) { mutableStateOf(ActionRowFit.FULL) }
    var measuredFor by remember(*keys) { mutableIntStateOf(-1) }
    // The layout the content below was composed with: a measure before the next recomposition still sees it, and
    // must not step down again for content that is already being replaced.
    val composed = fit
    CompositionLocalProvider(LocalActionRowFit provides composed) {
        Row(
            modifier
                .clipToBounds()
                .layout { measurable, constraints ->
                    if (constraints.hasBoundedWidth && constraints.maxWidth != measuredFor) {
                        measuredFor = constraints.maxWidth
                        fit = ActionRowFit.FULL
                    }
                    val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity))
                    val tooWide = constraints.hasBoundedWidth && placeable.width > constraints.maxWidth
                    if (tooWide && fit == composed && fit != ActionRowFit.TIGHT) {
                        // Too wide: the next, narrower layout (drawn on the next frame, as the website's ladder).
                        fit = ActionRowFit.entries[fit.ordinal + 1]
                    }
                    val width = if (constraints.hasBoundedWidth) constraints.maxWidth else placeable.width
                    layout(width, placeable.height) { placeable.placeRelative(0, 0) }
                },
            horizontalArrangement = Arrangement.spacedBy(if (composed == ActionRowFit.TIGHT) TIGHT_GAP else GAP),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}

private val GAP = 8.dp
private val TIGHT_GAP = 6.dp
