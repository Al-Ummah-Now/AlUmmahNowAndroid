package net.alummahnow.player.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import net.alummahnow.design.theme.siteLantern

/**
 * The player timeline: one continuous track, played (lantern) then buffered (light grey) then remaining (grey), with
 * the thumb sitting on the played edge. Time runs left to right in every language (docs/PLAN.md, "a left-to-right
 * player timeline"), so the bar is laid out LTR even in Arabic. Material's default slider cuts the track on both sides
 * of the thumb and adds an end dot, which read as a broken bar; this track has no gap and no dot.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeekBar(
    positionMs: Long,
    bufferedMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    /** Where chapters start, as fractions of the video: the track has a gap at each. */
    markers: List<Float> = emptyList(),
    /** While seeking, the bubble over the thumb: the time, and the chapter there when there is one. */
    tooltip: ((Long) -> String)? = null
) {
    val played = fraction(positionMs, durationMs)
    val buffered = fraction(bufferedMs, durationMs).coerceAtLeast(played)
    val lantern = siteLantern
    val interaction = remember { MutableInteractionSource() }
    val dragged by interaction.collectIsDraggedAsState()
    val pressed by interaction.collectIsPressedAsState()
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(modifier.fillMaxWidth()) {
            val showTooltip = (dragged || pressed) && durationMs > 0
            if (tooltip != null && showTooltip) {
                val width = maxWidth - ThumbSize
                Text(
                    tooltip(positionMs),
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                ((ThumbSize / 2 + width * played).roundToPx() - TooltipHalfWidth.roundToPx()).coerceAtLeast(0),
                                -TooltipLift.roundToPx()
                            )
                        }
                        .widthIn(max = TooltipHalfWidth * 2)
                        .background(Color.Black.copy(alpha = 0.8f), MaterialTheme.shapes.small)
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                        .testTag("aun-seek-tooltip")
                )
            }
            Slider(
                value = played,
                onValueChange = { f -> if (durationMs > 0) onSeek((f * durationMs).toLong()) },
                interactionSource = interaction,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("aun-seek-bar")
                    .semantics { this.contentDescription = contentDescription },
                thumb = {
                    Box(Modifier.size(ThumbSize).background(lantern, CircleShape))
                },
                track = { state ->
                    // The slider places the track between the thumb's centre at 0 and at 1, so x = fraction × width.
                    val playedNow = state.coercedValueAsFraction
                    Canvas(Modifier.fillMaxWidth().height(TrackHeight)) {
                        val radius = CornerRadius(size.height / 2)
                        fun bar(to: Float, color: Color) =
                            drawRoundRect(color, Offset.Zero, Size(size.width * to, size.height), radius)
                        bar(1f, InactiveSeekTrack)
                        bar(buffered.coerceAtLeast(playedNow), BufferedSeekTrack)
                        bar(playedNow, lantern)
                        // A chapter starts at each gap.
                        markers.filter { it > 0f && it < 1f }.forEach { at ->
                            drawRect(MarkerGap, Offset(size.width * at - MarkerWidth.toPx() / 2, 0f), Size(MarkerWidth.toPx(), size.height))
                        }
                    }
                }
            )
        }
    }
}

private fun fraction(ms: Long, durationMs: Long): Float =
    if (durationMs > 0) (ms.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

private val ThumbSize = 16.dp
private val MarkerWidth = 2.dp
private val MarkerGap = Color.Black.copy(alpha = 0.7f)
private val TooltipHalfWidth = 90.dp
private val TooltipLift = 26.dp
private val TrackHeight = 4.dp
internal val BufferedSeekTrack = Color(0xFFC4C4C4)
