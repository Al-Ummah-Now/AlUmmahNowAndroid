package net.alummahnow.player.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.numberLabel
import net.alummahnow.player.SeekGestures

/**
 * The skip-back / skip-forward glyph: a plain circular arrow with the number of seconds drawn over it through the
 * app's formatter, so Arabic reads «١٠» and English "10". Material's Replay10 / Forward10 bake a Latin "10" into the
 * path, which no locale can change. The forward arrow is the back arrow mirrored; the number is never mirrored.
 */
@Composable
fun SkipIcon(
    forward: Boolean,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    tint: Color = LocalContentColor.current,
    seconds: Long = SeekGestures.SKIP_MS / 1000
) {
    // The number keeps the icon's proportions whatever the font scale: it is part of the glyph, not body text.
    // Eastern Arabic digits are drawn smaller than Latin ones at the same size, so «١٠» gets a larger size to match "10".
    val scale = if (currentLocale().language == "ar") NUMBER_SCALE_ARABIC else NUMBER_SCALE
    val fontSize = with(LocalDensity.current) { (size * scale).toSp() }
    Box(
        modifier
            .size(size)
            .clearAndSetSemantics { if (contentDescription != null) this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            Icons.Filled.Replay,
            contentDescription = null,
            tint = tint,
            modifier = Modifier
                .size(size)
                .graphicsLayer { if (forward) scaleX = -1f }
        )
        Text(
            numberLabel(seconds),
            color = tint,
            textAlign = TextAlign.Center,
            style = TextStyle(fontSize = fontSize, lineHeight = fontSize, fontWeight = FontWeight.Bold),
            maxLines = 1,
            modifier = Modifier.offset(y = size * NUMBER_DROP)
        )
    }
}

// Material's Replay circle is centred at y = 13 of 24, a little below the icon's middle; the number sits in it.
private const val NUMBER_SCALE = 0.27f
private const val NUMBER_SCALE_ARABIC = 0.36f
private const val NUMBER_DROP = 0.07f
