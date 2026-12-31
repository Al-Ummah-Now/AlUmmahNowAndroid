package net.alummahnow.player.ui

import android.content.ComponentName
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.player.AunPlaybackService

/**
 * Connects to [AunPlaybackService]; the value is null until connected and after disposal. An app keeps one connection for
 * all its pages: with one each, a page that closes takes the picture from the page that plays, because the service has one
 * place for it and cannot tell whose it was. A lost or refused connection is made again.
 */
@Composable
fun rememberMediaController(): State<MediaController?> {
    val context = LocalContext.current.applicationContext
    val state = remember { mutableStateOf<MediaController?>(null) }
    val scope = rememberCoroutineScope()
    var attempt by remember { mutableIntStateOf(0) }
    var failures by remember { mutableIntStateOf(0) }
    DisposableEffect(context, attempt) {
        var closed = false
        val listener = object : MediaController.Listener {
            override fun onDisconnected(controller: MediaController) {
                // Also called for our own release, and before the future fails when the service refuses.
                if (closed || state.value !== controller) return
                state.value = null
                attempt++
            }
        }
        val token = SessionToken(context, ComponentName(context, AunPlaybackService::class.java))
        val future = MediaController.Builder(context, token).setListener(listener).buildAsync()
        future.addListener(
            {
                if (!closed) {
                    runCatching { future.get() }
                        .onSuccess {
                            failures = 0
                            state.value = it
                        }
                        .onFailure {
                            AunLog.e("player", "controller connect failed", it)
                            scope.launch {
                                delay(RETRY_MS shl failures.coerceAtMost(MAX_DOUBLINGS))
                                failures++
                                attempt++
                            }
                        }
                }
            },
            ContextCompat.getMainExecutor(context)
        )
        onDispose {
            closed = true
            state.value = null
            MediaController.releaseFuture(future)
        }
    }
    return state
}

private const val RETRY_MS = 1_000L
private const val MAX_DOUBLINGS = 5
