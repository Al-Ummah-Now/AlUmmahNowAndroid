package net.alummahnow.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import net.alummahnow.design.R
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.durationLabel
import net.alummahnow.design.format.ownDirection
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
    val publishedAt: String?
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
        Text(
            text = data.title,
            style = MaterialTheme.typography.titleSmall.ownDirection(),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = FanousTokens.Spacing.sm, start = FanousTokens.Spacing.xs, end = FanousTokens.Spacing.xs)
        )
        // The channel has its own line, as on the website, so a long name never cuts the views and the date.
        data.channelName?.takeIf { it.isNotBlank() }?.let { CardLine(it) }
        videoCardMeta(data.views, data.publishedAt).takeIf { it.isNotEmpty() }?.let { CardLine(it) }
    }
}

@Composable
private fun CardLine(text: String) = Text(
    text = text,
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
    modifier = Modifier.padding(horizontal = FanousTokens.Spacing.xs)
)

/**
 * A video's thumbnail with its duration. Until the image loads, or when the video has none (or it fails), a designed
 * placeholder shows: the theme's raised surface with a gold play glyph, never an empty gradient.
 */
@Composable
fun Thumbnail(url: String?, durationSeconds: Long?, modifier: Modifier = Modifier) {
    val f = LocalFanous.current
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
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
            AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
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

/** A video's poster (its thumbnail, cropped to fill), shown before the player has a frame. Nothing when there is none. */
@Composable
fun VideoPoster(url: String?, modifier: Modifier = Modifier) {
    if (url != null) {
        AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier.testTag("video-poster"))
    }
}

private val PLAY_GLYPH = 32.dp
private const val PLACEHOLDER_TINT = 0.16f
private val SMALL_THUMB = 100.dp
private const val PLAY_ALPHA = 0.92f
