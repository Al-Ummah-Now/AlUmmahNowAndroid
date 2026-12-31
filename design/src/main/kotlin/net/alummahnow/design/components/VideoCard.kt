package net.alummahnow.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isUnspecified
import androidx.compose.ui.unit.sp
import net.alummahnow.design.R
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.durationLabel
import net.alummahnow.design.format.titleAtStart
import net.alummahnow.design.format.videoCardMeta
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

/** Display model for a video card. Features map core models into this so `:design` stays core-agnostic. */
data class VideoCardData(
    val id: String,
    val title: String,
    val thumbnailUrl: String?,
    val durationSeconds: Long?,
    val channelName: String?,
    /** Null when unknown; 0 and unknown show no count. */
    val views: Long?,
    /** When it was published (ISO 8601), shown as "3 days ago"; null when unknown. */
    val publishedAt: String?,
    /** The channels named on it, the owner first; empty for a video of one channel. */
    val credit: List<CreditChannel> = emptyList()
)

/** Test tag on every clickable video card (instrumented tests find cards without depending on locale). */
const val VIDEO_CARD_TAG = "aun-video-card"

@Composable
fun VideoCard(
    data: VideoCardData,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = 260.dp
) {
    Column(
        modifier = modifier
            .then(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth())
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .testTag(VIDEO_CARD_TAG)
            .padding(bottom = FanousTokens.Spacing.sm)
    ) {
        Thumbnail(data.thumbnailUrl, data.durationSeconds)
        VideoCardText(
            title = data.title,
            channel = data.channelName,
            meta = videoCardMeta(data.views, data.publishedAt),
            credit = data.credit,
            modifier = Modifier.padding(top = FanousTokens.Spacing.sm, start = FanousTokens.Spacing.xs, end = FanousTokens.Spacing.xs)
        )
    }
}

/**
 * The text of a video card: the title (up to two lines), the channel, then the views and the date. Every card keeps the
 * room of all four lines, as on the website, so cards side by side are the same height with the channel and the date on
 * the same lines, whatever the title's length or language. The room grows with the text size.
 *
 * The channel has its own line, so a long name never cuts the views and the date. A null [meta] keeps no line: for a row
 * whose videos never carry one.
 */
@Composable
fun VideoCardText(
    title: String,
    channel: String?,
    meta: String?,
    modifier: Modifier = Modifier,
    credit: List<CreditChannel> = emptyList()
) {
    Column(modifier) {
        CardTitle(title)
        if (credit.size > 1) {
            val line = MaterialTheme.typography.bodySmall
            CardCredit(credit, line, MaterialTheme.colorScheme.onSurfaceVariant, minHeight = roomFor(line, lines = 1))
        } else {
            CardLine(channel.orEmpty())
        }
        meta?.let { CardLine(it) }
    }
}

internal fun TextStyle.sized(size: TextUnit) = if (size.isUnspecified) this else copy(fontSize = size)

/** A card's title: up to two lines, with the room of both kept. */
@Composable
internal fun CardTitle(title: String, size: TextUnit = TextUnit.Unspecified) {
    val style = MaterialTheme.typography.titleSmall.titleAtStart().sized(size)
    Text(
        text = title,
        style = style,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = TITLE_LINES,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.heightIn(min = roomFor(style, TITLE_LINES))
    )
}

/** One line under the title. With nothing to say it keeps its room, and a screen reader does not stop on it. */
@Composable
internal fun CardLine(text: String, maxLines: Int = 1, size: TextUnit = TextUnit.Unspecified) {
    val style = MaterialTheme.typography.bodySmall.sized(size)
    Text(
        text = text,
        style = style,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .heightIn(min = roomFor(style, lines = 1))
            .then(if (text.isBlank()) Modifier.clearAndSetSemantics {} else Modifier)
    )
}

/**
 * The height of [lines] lines that hold both scripts. `minLines` measures Latin letters only, and the platform draws
 * Arabic from a taller font, so an Arabic title was still taller than the room kept for it.
 */
@Composable
private fun roomFor(style: TextStyle, lines: Int): Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(measurer, density, style, lines) {
        val sample = List(lines) { BOTH_SCRIPTS }.joinToString("\n")
        with(density) { measurer.measure(sample, style).size.height.toDp() }
    }
}

/**
 * A video's thumbnail with its duration. Until the image loads, or when the video has none (or it fails), a designed
 * placeholder shows: the theme's raised surface with a gold play glyph, never an empty gradient. A picture of another
 * shape than the box ([ratio], width to height), such as a tall video's in a wide card, is shown whole ([FitImage]).
 */
@Composable
fun Thumbnail(url: String?, durationSeconds: Long?, modifier: Modifier = Modifier, ratio: Float = WIDE_RATIO) {
    val f = LocalFanous.current
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(ratio)
            .clip(MaterialTheme.shapes.medium)
            .background(Brush.verticalGradient(listOf(f.colors.surfaceRaised.color, f.colors.surface.color)))
            // A warm lantern tint, so the placeholder reads as a designed panel in Light too (not a blank white box).
            .background(f.colors.primary.color.copy(alpha = PLACEHOLDER_TINT))
            .testTag("thumbnail")
    ) {
        // List-row thumbnails on narrow phones are small: a smaller duration badge keeps the picture readable.
        val small = maxWidth < SMALL_THUMB
        Box(
            Modifier
                .align(Alignment.Center)
                .size(PLAY_GLYPH)
                .clip(CircleShape)
                .background(f.colors.primary.color.copy(alpha = PLAY_ALPHA)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = f.colors.onPrimary.color)
        }
        if (url != null) {
            FitImage(url, Modifier.fillMaxSize())
        }
        if (durationSeconds != null) {
            val label = durationLabel(durationSeconds)
            val cd = aunString(R.string.aun_duration_cd, label)
            Text(
                text = label,
                style = if (small) MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp) else MaterialTheme.typography.labelSmall,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(if (small) FanousTokens.Spacing.xs else FanousTokens.Spacing.sm)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = if (small) 4.dp else 6.dp, vertical = if (small) 1.dp else 2.dp)
                    .semantics { contentDescription = cd }
            )
        }
    }
}

/**
 * A video's poster (its thumbnail), shown before the player has a frame. Nothing when there is none. In a player
 * [hasBackdrop] is off: a tall picture stands on the player's black, as the video does.
 */
@Composable
fun VideoPoster(url: String?, modifier: Modifier = Modifier, hasBackdrop: Boolean = true) {
    if (url != null) FitImage(url, modifier.testTag("video-poster"), hasBackdrop)
}

private const val WIDE_RATIO = 16f / 9f
private const val TITLE_LINES = 2
private const val BOTH_SCRIPTS = "Hع"
private val PLAY_GLYPH = 32.dp
private const val PLACEHOLDER_TINT = 0.16f
private val SMALL_THUMB = 100.dp
private const val PLAY_ALPHA = 0.92f
