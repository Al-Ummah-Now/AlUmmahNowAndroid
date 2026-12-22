package net.alummahnow.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import net.alummahnow.design.components.VideoPoster
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.numberLabel
import net.alummahnow.design.theme.siteLantern
import net.alummahnow.player.R

/**
 * The end screen over the last frame. With an up-next video: the card, a countdown on Play now that plays it at zero,
 * Watch again and Cancel. Any press on the screen stops the countdown. Once it stops (or Autoplay is off), "More videos"
 * offers two more. Without an up-next: Watch again and the suggestions.
 */
@Composable
internal fun EndScreen(model: EndScreenModel, modifier: Modifier = Modifier) {
    val upNext = model.upNext
    var stopped by remember(upNext?.id) { mutableStateOf(model.autoAdvanceSeconds <= 0) }
    var elapsed by remember(upNext?.id) { mutableFloatStateOf(0f) }
    val counting = upNext != null && !stopped
    LaunchedEffect(model.autoAdvanceSeconds) { if (model.autoAdvanceSeconds <= 0) stopped = true }
    LaunchedEffect(counting) {
        while (counting && elapsed < model.autoAdvanceSeconds) {
            delay(TICK_MS)
            elapsed += TICK_MS / 1000f
        }
        if (counting && upNext != null) {
            stopped = true
            upNext.play()
        }
    }
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.78f))
            .clickable(interactionSource = null, indication = null) { stopped = true }
            .padding(12.dp)
            .testTag("player-end-screen")
    ) {
        val compact = maxHeight < 200.dp
        Column(Modifier.align(Alignment.Center).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (upNext != null) {
                Text(
                    stringResource(R.string.aun_player_up_next),
                    color = Color.White.copy(alpha = 0.75f),
                    style = MaterialTheme.typography.labelMedium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                    if (!compact) {
                        VideoPoster(
                            upNext.thumbnailUrl,
                            Modifier.width(132.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).clickable { upNext.play() }
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            upNext.title,
                            color = Color.White,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        upNext.channel?.let {
                            Text(it, color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodySmall, maxLines = 1)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    EndButton(
                        label = stringResource(R.string.aun_player_play_now),
                        primary = true,
                        onClick = upNext.play,
                        tag = "player-play-next",
                        leading = {
                            if (counting) {
                                CountdownRing(elapsed / model.autoAdvanceSeconds, model.autoAdvanceSeconds - elapsed.toInt())
                            } else {
                                Icon(Icons.Filled.SkipNext, null, Modifier.size(18.dp))
                            }
                        }
                    )
                    EndButton(stringResource(R.string.aun_player_watch_again), Icons.Filled.Replay, "player-watch-again") {
                        stopped = true
                        model.onReplay()
                    }
                    if (counting) {
                        CancelNextButton { stopped = true }
                    }
                }
                if (counting) {
                    Text(
                        aunPlural(R.plurals.aun_player_auto_advance, model.autoAdvanceSeconds, model.autoAdvanceSeconds),
                        color = Color.Transparent,
                        modifier = Modifier.size(1.dp).semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
            } else {
                EndButton(
                    stringResource(R.string.aun_player_watch_again),
                    Icons.Filled.Replay,
                    "player-replay",
                    primary = true,
                    onClick = model.onReplay
                )
            }
            val more = model.suggestions.take(2)
            if (!counting && more.isNotEmpty() && !compact) MoreVideos(more)
        }
    }
}

@Composable
private fun MoreVideos(more: List<EndCard>) {
    Column(Modifier.testTag("player-end-suggestions"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(R.string.aun_player_more_videos),
            color = Color.White.copy(alpha = 0.75f),
            style = MaterialTheme.typography.labelMedium
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            more.forEach { card ->
                val label = aunString(R.string.aun_player_play_title, card.title)
                Row(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClickLabel = label, role = Role.Button) { card.play() }
                        .testTag("player-end-suggestion"),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    VideoPoster(card.thumbnailUrl, Modifier.width(64.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(4.dp)))
                    Text(
                        card.title,
                        color = Color.White,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun CountdownRing(progress: Float, remaining: Int) {
    Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            modifier = Modifier.size(20.dp).testTag("player-next-ring"),
            color = Color.Black,
            trackColor = Color.Black.copy(alpha = 0.25f),
            strokeWidth = 2.dp
        )
        Text(numberLabel(remaining.coerceAtLeast(0).toLong()), color = Color.Black, style = MaterialTheme.typography.labelSmall)
    }
}

/** The web's round icon-only cancel: the label is read out but not shown. */
@Composable
private fun CancelNextButton(onClick: () -> Unit) {
    Box(
        Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.16f))
            .clickable(role = Role.Button, onClick = onClick)
            .testTag("player-cancel-next"),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Filled.Close, stringResource(R.string.aun_player_cancel), Modifier.size(18.dp), tint = Color.White)
    }
}

@Composable
private fun EndButton(
    label: String,
    icon: ImageVector? = null,
    tag: String,
    primary: Boolean = false,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    val fg = if (primary) Color.Black else Color.White
    Row(
        modifier
            .clip(CircleShape)
            .background(if (primary) siteLantern else Color.White.copy(alpha = 0.16f))
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 36.dp)
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .testTag(tag),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        when {
            leading != null -> leading()
            icon != null -> Icon(icon, null, Modifier.size(18.dp), tint = fg)
        }
        Text(label, color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

/** The error screen: the message, Try again and, where offered, "Report a problem"; the message alone without [showActions]. */
@Composable
internal fun PlayerErrorScreen(
    onRetry: () -> Unit,
    onReport: (() -> Unit)?,
    modifier: Modifier = Modifier,
    showActions: Boolean = true
) {
    Box(modifier.fillMaxSize().background(Color.Black).padding(16.dp).testTag("player-error"), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Filled.ErrorOutline, null, Modifier.size(32.dp), tint = Color.White.copy(alpha = 0.8f))
            Text(
                stringResource(R.string.aun_player_error),
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center
            )
            if (!showActions) return@Column
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EndButton(
                    stringResource(R.string.aun_player_retry),
                    Icons.Filled.Refresh,
                    "player-retry",
                    primary = true,
                    onClick = onRetry
                )
                if (onReport != null) {
                    EndButton(
                        stringResource(R.string.aun_player_report_problem),
                        Icons.Filled.Flag,
                        "player-report-problem",
                        onClick = onReport
                    )
                }
            }
        }
    }
}

/** A short-lived bubble for a gesture's result (the speed, the volume, ±10 s). */
@Composable
internal fun GestureFeedback(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        color = Color.White,
        style = MaterialTheme.typography.titleSmall,
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.6f), CircleShape)
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .testTag("player-gesture-feedback")
    )
}

/** "Start from beginning", while the viewer is still near where playback resumed. */
@Composable
internal fun StartOverPill(onClick: () -> Unit, modifier: Modifier = Modifier) {
    EndButton(
        stringResource(R.string.aun_player_start_over),
        Icons.Filled.Replay,
        "player-start-over",
        modifier = modifier,
        onClick = onClick
    )
}

private const val TICK_MS = 100L
