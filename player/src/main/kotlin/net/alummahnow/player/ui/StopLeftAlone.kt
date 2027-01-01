package net.alummahnow.player.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.media3.common.Player
import kotlinx.coroutines.delay

/** A Short repeats for ever: with nobody there it stops after this long. */
const val LEFT_ALONE_MS = 60 * 60 * 1000L

/** Pauses [player] when it was left alone for [LEFT_ALONE_MS]. A new [sign] of the viewer starts the time again. */
@Composable
fun StopLeftAlone(player: Player, sign: Any?) {
    LaunchedEffect(player, sign) {
        delay(LEFT_ALONE_MS)
        player.pause()
    }
}
