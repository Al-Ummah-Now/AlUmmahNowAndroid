package net.alummahnow.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isUnspecified
import androidx.compose.ui.unit.sp
import net.alummahnow.design.format.creditText
import net.alummahnow.design.format.videoCardMeta
import net.alummahnow.design.theme.FanousTokens

/**
 * A Short where Shorts stand together: a tall 9:16 picture, the title (up to two lines), then the views, when there are
 * any, and the date. It has no "Shorts" label and does not name the channel, which the page around it already says; a
 * Short of several channels names them. Where Shorts of many channels stand, [saysChannel] tells a screen reader whose it
 * is, and nothing is written. With [titleSize] the title has that size and the line under it is two smaller.
 */
@Composable
fun ShortCard(
    data: VideoCardData,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = null,
    saysChannel: Boolean = false,
    titleSize: TextUnit = TextUnit.Unspecified
) {
    Column(
        modifier = modifier
            .then(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth())
            .focusRing(MaterialTheme.shapes.medium)
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .testTag(VIDEO_CARD_TAG)
            .padding(bottom = FanousTokens.Spacing.sm)
    ) {
        Thumbnail(data.thumbnailUrl, durationSeconds = null, ratio = SHORT_RATIO)
        Column(Modifier.padding(top = FanousTokens.Spacing.sm, start = FanousTokens.Spacing.xs, end = FanousTokens.Spacing.xs)) {
            CardTitle(data.title, titleSize)
            if (data.credit.size > 1 && !saysChannel) {
                CardCredit(data.credit, MaterialTheme.typography.bodySmall, MaterialTheme.colorScheme.onSurfaceVariant)
            }
            CardLine(videoCardMeta(data.views, data.publishedAt), maxLines = 2, size = lineSize(titleSize))
            val channel = data.credit.map { it.name }.ifEmpty { listOfNotNull(data.channelName) }.takeIf { saysChannel }
            if (!channel.isNullOrEmpty()) {
                val said = creditText(channel)
                Spacer(Modifier.size(1.dp).semantics { contentDescription = said })
            }
        }
    }
}

/** A [ShortCard] that is not read yet, of the same size, so nothing moves when it comes. */
@Composable
fun ShortCardPlaceholder(width: Dp, titleSize: TextUnit = TextUnit.Unspecified) {
    Column(Modifier.width(width).padding(bottom = FanousTokens.Spacing.sm).clearAndSetSemantics {}) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(SHORT_RATIO)
                .background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.medium)
        )
        Column(Modifier.padding(top = FanousTokens.Spacing.sm)) {
            CardTitle("", titleSize)
            CardLine("", size = lineSize(titleSize))
            Spacer(Modifier.size(1.dp))
        }
    }
}

private fun lineSize(title: TextUnit) = if (title.isUnspecified) title else (title.value - 2).sp

/** The columns of a grid of [ShortCard]s: two on a phone, then as many as fit at about the website's width, up to five. */
object ShortsColumns : GridCells {
    override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> {
        val count = ((availableSize + spacing) / (SHORT_MIN_WIDTH.roundToPx() + spacing)).coerceIn(2, SHORTS_MOST_COLUMNS)
        val room = availableSize - spacing * (count - 1)
        return List(count) { room / count + if (it < room % count) 1 else 0 }
    }
}

/** A Short's width in a row that scrolls sideways, as on the website. */
val SHORT_RAIL_WIDTH = 178.dp

private const val SHORTS_MOST_COLUMNS = 5
private const val SHORT_RATIO = 9f / 16f
private val SHORT_MIN_WIDTH = 170.dp
