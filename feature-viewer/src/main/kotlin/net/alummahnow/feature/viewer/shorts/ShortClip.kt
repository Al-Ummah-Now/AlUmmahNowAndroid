package net.alummahnow.feature.viewer.shorts

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.model.VideoDetail

/**
 * The Short [id] for its player, null while it is read; another [attempt] asks again. One that is still being processed is
 * read again until it is ready.
 */
@Composable
fun rememberShortClip(queue: ShortsQueue, id: String?, attempt: Int): Result<VideoDetail>? {
    var clip by remember(queue, id, attempt) { mutableStateOf(id?.let(queue::known)?.let { Result.success(it) }) }
    LaunchedEffect(queue, id, attempt) {
        if (id == null || clip != null) return@LaunchedEffect
        clip = try {
            Result.success(queue.read(id))
        } catch (error: CoreError) {
            Result.failure(error)
        }
    }
    val isProcessing = clip?.getOrNull()?.isProcessing == true
    LaunchedEffect(queue, id, isProcessing) {
        while (isProcessing && id != null) {
            delay(PROCESSING_POLL_MS)
            queue.forget(id)
            try {
                clip = Result.success(queue.read(id))
            } catch (_: CoreError) {
                // Asked again after the next wait
            }
        }
    }
    return clip
}

/** Reads the Short [id] while the one before it plays, so it starts at once. */
@Composable
fun ReadShortAhead(queue: ShortsQueue, id: String?, isOn: Boolean) {
    LaunchedEffect(queue, id, isOn) {
        if (id != null && isOn) {
            try {
                queue.read(id)
            } catch (_: CoreError) {
                // It is read again, with a Try again, when it is on screen
            }
        }
    }
}

/**
 * The Short's address stopped working, as it does after some hours: the first time [hasError] is true a new one is asked
 * for by itself, and [onAgain] reads it. The next time the viewer is told.
 */
@Composable
fun RenewShortOnce(queue: ShortsQueue, id: String?, hasError: Boolean, onAgain: () -> Unit) {
    LaunchedEffect(queue, id, hasError) { if (id != null && hasError && queue.renew(id)) onAgain() }
}

private const val PROCESSING_POLL_MS = 15_000L
