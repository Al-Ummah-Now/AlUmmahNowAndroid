package net.alummahnow.design.components

import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import net.alummahnow.design.format.creditMore
import net.alummahnow.design.format.creditText

/** A channel of a video's credit, as a card or the watch page draws it. */
data class CreditChannel(val name: String, val avatarUrl: String? = null)

/** Test tag of a card's line that names two channels or more. */
const val CARD_CREDIT_TAG = "card-credit"

/**
 * The channels' pictures, the owner in front and each next one tucked behind it, at most [max]. What shows between two
 * circles is the surface below: the gap is cut out, never painted. A letter stands in the part that is not covered.
 */
@Composable
fun ChannelStack(channels: List<CreditChannel>, size: Dp, modifier: Modifier = Modifier, max: Int = STACK_MAX) {
    val shown = channels.take(max)
    val ring = if (size >= LARGE) RING_LARGE else RING
    val covered = size * OVERLAP
    val step = size - covered
    Layout(
        content = {
            shown.forEachIndexed { index, channel ->
                val cut = if (index == 0) Modifier else Modifier.cutByPrevious(size, step, ring)
                ChannelAvatar(channel.avatarUrl, channel.name, cut, size, covered = if (index == 0) 0.dp else covered)
            }
        },
        modifier = modifier.clearAndSetSemantics { testTag = "channel-stack" }
    ) { measurables, constraints ->
        val pictures = measurables.map { it.measure(Constraints()) }
        val side = size.roundToPx()
        val width = side + step.roundToPx() * (pictures.size - 1).coerceAtLeast(0)
        layout(constraints.constrainWidth(width), constraints.constrainHeight(side)) {
            pictures.forEachIndexed { index, picture -> picture.placeRelative(step.roundToPx() * index, 0) }
        }
    }
}

private fun Constraints.constrainWidth(width: Int) = width.coerceIn(minWidth, maxWidth)
private fun Constraints.constrainHeight(height: Int) = height.coerceIn(minHeight, maxHeight)

/** Takes the circle of the picture before this one, and a gap around it, out of this one. */
private fun Modifier.cutByPrevious(size: Dp, step: Dp, ring: Dp): Modifier =
    graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
        drawContent()
        val back = if (layoutDirection == LayoutDirection.Ltr) -step.toPx() else step.toPx()
        drawCircle(
            Color.Black,
            radius = size.toPx() / 2 + ring.toPx(),
            center = Offset(this.size.width / 2 + back, this.size.height / 2),
            blendMode = BlendMode.Clear
        )
    }

/**
 * A card's channel line for two channels or more: small pictures where the card has room, then "A and B" when both names
 * fit whole, else the owner's name and "and 1 more". Only the owner's name is ever cut. It is as high as a line of text,
 * so cards side by side stay level; a screen reader always gets the whole credit.
 */
@Composable
fun CardCredit(channels: List<CreditChannel>, style: TextStyle, color: Color, modifier: Modifier = Modifier, minHeight: Dp = 0.dp) {
    val names = channels.map { it.name }
    val full = creditText(names)
    Layout(
        content = {
            ChannelStack(channels, CARD_STACK)
            Text(full, style = style, color = color, maxLines = 1, softWrap = false)
            Text(names.first(), style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(creditMore(names.size - 1), style = style, color = color, maxLines = 1, softWrap = false)
        },
        modifier = modifier.heightIn(min = minHeight).testTag(CARD_CREDIT_TAG).clearAndSetSemantics {
            testTag = CARD_CREDIT_TAG
            text = AnnotatedString(full)
        }
    ) { measurables, constraints ->
        val stack = if (constraints.maxWidth >= STACK_FROM.roundToPx()) measurables[0].measure(Constraints()) else null
        val start = stack?.let { it.width + CARD_GAP.roundToPx() } ?: 0
        val texts = nameLine(measurables.drop(1), constraints.maxWidth, start, WORD_GAP.roundToPx(), canNameBoth = names.size == 2)
        val height = texts.maxOf { it.second.height }.coerceIn(constraints.minHeight, constraints.maxHeight)
        val end = texts.last().let { (x, text) -> x + text.width }
        layout(end.coerceIn(constraints.minWidth, constraints.maxWidth), height) {
            stack?.placeRelative(0, Alignment.CenterVertically.align(stack.height, height))
            texts.forEach { (x, text) -> text.placeRelative(x, Alignment.CenterVertically.align(text.height, height)) }
        }
    }
}

/** Both names whole, or the owner's name shortened before "and 1 more", each with where it starts. */
private fun nameLine(
    texts: List<Measurable>,
    maxWidth: Int,
    start: Int,
    wordGap: Int,
    canNameBoth: Boolean
): List<Pair<Int, Placeable>> {
    val (full, owner, more) = texts
    val room = if (maxWidth == Constraints.Infinity) Constraints.Infinity else (maxWidth - start).coerceAtLeast(0)
    if (canNameBoth && full.maxIntrinsicWidth(Constraints.Infinity) <= room) {
        return listOf(start to full.measure(Constraints(maxWidth = room)))
    }
    val rest = more.measure(Constraints(maxWidth = room))
    val left = if (room == Constraints.Infinity) room else (room - rest.width - wordGap).coerceAtLeast(0)
    val name = owner.measure(Constraints(maxWidth = left))
    return listOf(start to name, start + name.width + wordGap to rest)
}

private const val STACK_MAX = 3

/** Little enough to recognise the picture, or read the letter, behind. */
private const val OVERLAP = 0.3f
private val LARGE = 32.dp
private val RING = 1.5.dp
private val RING_LARGE = 2.dp
private val CARD_STACK = 20.dp
private val CARD_GAP = 6.dp
private val WORD_GAP = 4.dp

/** A narrower card has no room for the pictures. */
private val STACK_FROM = 220.dp
