package net.alummahnow.feature.studio.analytics

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

/**
 * What a chart of Studio stands in: the [readout] of the chosen point above, the value axis with [ticks] (lowest first)
 * at the start edge, and [labels] of the first, middle and last point below.
 */
@Composable
internal fun ChartFrame(
    readout: String,
    ticks: List<String>,
    labels: List<String>,
    modifier: Modifier = Modifier,
    tag: String = "chart",
    plot: @Composable BoxScope.() -> Unit
) {
    val colors = LocalFanous.current.colors
    val axisText = colors.textSecondary.color
    Column(modifier) {
        Text(
            readout,
            style = MaterialTheme.typography.labelLarge,
            color = colors.textPrimary.color,
            modifier = Modifier.fillMaxWidth().height(24.dp).semantics { liveRegion = LiveRegionMode.Polite }.testTag("$tag-readout")
        )
        Row(verticalAlignment = Alignment.Top) {
            // The value axis on the start side; labels are centred on the gridlines (the plot is inset by half a label).
            Column(
                Modifier.height(CHART_HEIGHT).padding(end = FanousTokens.Spacing.sm).testTag("$tag-y-axis"),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End
            ) {
                ticks.asReversed().forEach { label ->
                    Box(Modifier.height(TICK_LABEL_HEIGHT), contentAlignment = Alignment.Center) {
                        Text(label, style = MaterialTheme.typography.labelSmall, color = axisText)
                    }
                }
            }
            Column(Modifier.weight(1f)) {
                Box(Modifier.fillMaxWidth().height(CHART_HEIGHT), content = plot)
                Row(Modifier.fillMaxWidth().testTag("$tag-x-axis"), horizontalArrangement = Arrangement.SpaceBetween) {
                    labels.forEach { Text(it, style = MaterialTheme.typography.labelSmall, color = axisText) }
                }
            }
        }
    }
}

/** Calls [onPick] with the place (0 to 1 from the start edge) a finger taps or drags to. */
internal fun Modifier.picksPoint(key: Any, rtl: Boolean, onPick: (Float) -> Unit): Modifier {
    val pick: (Float, Int) -> Unit = { x, width ->
        val place = (x / width).coerceIn(0f, PICK_MAX)
        onPick(if (rtl) PICK_MAX - place else place)
    }
    return pointerInput(key, rtl) { detectTapGestures { pick(it.x, size.width) } }
        .pointerInput(key, rtl) { detectHorizontalDragGestures { change, _ -> pick(change.position.x, size.width) } }
}

/** A line at each of [heights] (0 to 1): the lowest is the axis, the others are dashed. */
internal fun DrawScope.gridLines(heights: List<Float>, grid: Color, baseline: Color) = heights.forEach { height ->
    val y = size.height * (1f - height)
    drawLine(
        if (height == 0f) baseline else grid,
        Offset(0f, y),
        Offset(size.width, y),
        strokeWidth = 1.dp.toPx(),
        pathEffect = if (height == 0f) null else PathEffect.dashPathEffect(floatArrayOf(DASH, DASH))
    )
}

private val CHART_HEIGHT = 180.dp
private val TICK_LABEL_HEIGHT = 16.dp

/** The plot's own inset inside [ChartFrame]. */
internal val PLOT_PADDING = TICK_LABEL_HEIGHT / 2
private const val DASH = 6f
private const val PICK_MAX = 0.999f
