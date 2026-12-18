package net.alummahnow.feature.watch

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import java.util.Locale
import kotlinx.coroutines.delay
import net.alummahnow.core.bridge.model.Chapter
import net.alummahnow.design.format.aunString
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.player.R as PlayerR

/**
 * The website's chapter bar under the player: Previous, the chapter playing now, Next. Previous and Next jump to the
 * neighbouring chapter's start; each is missing at the ends.
 */
@Composable
internal fun ChapterBar(chapters: List<Chapter>, player: Player?, locale: Locale, onChapter: (Chapter) -> Unit) {
    val positionMs by produceState(player?.currentPosition ?: 0L, player) {
        while (player != null) {
            value = player.currentPosition
            delay(POSITION_POLL_MS)
        }
    }
    val index = currentChapterIndex(chapters, positionMs)
    val current = index?.let { chapters[it] }
    Row(
        Modifier
            .padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.sm)
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = BORDER_ALPHA), RoundedCornerShape(FanousTokens.Radius.lg))
            .padding(horizontal = FanousTokens.Spacing.xs)
            .testTag("watch-chapter-bar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)
    ) {
        val previous = chapters.getOrNull((index ?: 0) - 1).takeIf { index != null }
        val next = chapters.getOrNull(if (index == null) 0 else index + 1)
        IconButton(onClick = {
            previous?.let(onChapter)
        }, enabled = previous != null, modifier = Modifier.testTag("watch-chapter-previous")) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(PlayerR.string.aun_player_chapter_previous))
        }
        val title = current?.title?.resolve(locale).orEmpty()
        val spoken = if (current != null) aunString(PlayerR.string.aun_player_chapter_current, title) else ""
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .semantics {
                    contentDescription = spoken
                    liveRegion = LiveRegionMode.Polite
                }
                .testTag("watch-chapter-current")
        )
        IconButton(onClick = { next?.let(onChapter) }, enabled = next != null, modifier = Modifier.testTag("watch-chapter-next")) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(PlayerR.string.aun_player_chapter_next))
        }
    }
}

/** The chapter playing at [positionMs], or null before the first one starts. */
internal fun currentChapterIndex(chapters: List<Chapter>, positionMs: Long): Int? =
    chapters.indexOfLast { it.startSeconds * MS_PER_SECOND <= positionMs }.takeIf { it >= 0 }

private const val MS_PER_SECOND = 1000.0
private const val POSITION_POLL_MS = 500L

/** The website's lantern-tinted outline around the chapter bar. */
private const val BORDER_ALPHA = 0.45f
