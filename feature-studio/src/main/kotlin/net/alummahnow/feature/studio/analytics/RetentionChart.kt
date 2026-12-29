package net.alummahnow.feature.studio.analytics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import net.alummahnow.core.bridge.studio.RetentionPoint
import net.alummahnow.design.format.durationLabel
import net.alummahnow.design.format.joinMeta
import net.alummahnow.design.format.percentLabel
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.feature.studio.R

/** How many still watch at each part of the video, as a line from the start edge; a tap reads one point. */
@Composable
internal fun RetentionChart(points: List<RetentionPoint>, durationSeconds: Double?, modifier: Modifier = Modifier) {
    val colors = LocalFanous.current.colors
    val line = colors.primary.color
    val grid = colors.divider.color
    val baseline = colors.outline.color
    val chosenColor = colors.primaryHover.color
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var chosen by remember(points) { mutableStateOf<Int?>(null) }
    val position: @Composable (RetentionPoint) -> String = { point ->
        if (durationSeconds == null) percentLabel(point.position) else durationLabel((point.position * durationSeconds).roundToLong())
    }
    val said = dateLabelIndices(points.size).map { joinMeta(position(points[it]), percentLabel(points[it].share)) }
    val description = listOf(stringResource(R.string.studio_retention_series)).plus(said).joinToString(". ")
    ChartFrame(
        readout = chosen?.let { joinMeta(position(points[it]), percentLabel(points[it].share)) }.orEmpty(),
        ticks = LEVELS.map { percentLabel(it.toDouble()) },
        labels = dateLabelIndices(points.size).map { position(points[it]) },
        modifier = modifier,
        tag = "retention"
    ) {
        Canvas(
            Modifier.fillMaxSize().padding(vertical = PLOT_PADDING).semantics { contentDescription = description }
                .testTag("retention-chart")
                .picksPoint(points, rtl) { chosen = (it * (points.size - 1)).roundToInt() }
        ) {
            gridLines(LEVELS, grid, baseline)
            val last = (points.size - 1).coerceAtLeast(1)
            val places = points.mapIndexed { i, point ->
                val x = size.width * i / last
                Offset(if (rtl) size.width - x else x, size.height * (1f - point.share.toFloat().coerceIn(0f, 1f)))
            }
            val curve = Path().apply {
                places.forEachIndexed { i, at -> if (i == 0) moveTo(at.x, at.y) else lineTo(at.x, at.y) }
            }
            val area = Path().apply {
                addPath(curve)
                lineTo(places.last().x, size.height)
                lineTo(places.first().x, size.height)
                close()
            }
            drawPath(area, line.copy(alpha = AREA))
            drawPath(curve, line, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            chosen?.let { drawCircle(chosenColor, 5.dp.toPx(), places[it]) }
        }
    }
}

private val LEVELS = listOf(0f, 0.25f, 0.5f, 0.75f, 1f)
private const val AREA = 0.18f
