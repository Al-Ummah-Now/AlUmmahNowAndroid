package net.alummahnow.feature.viewer.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.delay
import net.alummahnow.core.bridge.viewer.ChatPermissions
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.numberLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.feature.viewer.R

/**
 * The composer under a live chat: what the website shows a viewer. A guest gets "Sign in to chat"; a signed-in viewer
 * who cannot post is told why (subscribers only, chat off); slow mode is named, and after a message the send button
 * counts down the wait.
 */
@Composable
fun ChatComposer(state: ChatState, now: () -> Long, onSend: (String) -> Boolean, onSignIn: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(FanousTokens.Spacing.sm).testTag("chat-composer"),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)
    ) {
        val p = state.permissions
        when {
            !state.signedIn -> FanousButton(
                stringResource(R.string.viewer_chat_sign_in),
                onClick = onSignIn,
                modifier = Modifier.fillMaxWidth().testTag("chat-sign-in")
            )
            p == null -> Unit
            !p.enabled -> Note(stringResource(R.string.viewer_chat_off))
            !p.canPost && p.subscribersOnly -> Note(stringResource(R.string.viewer_chat_subscribers_only))
            !p.canPost -> Note(stringResource(R.string.viewer_chat_cannot_post))
            else -> Field(state, p, now, onSend)
        }
    }
}

@Composable
private fun Field(state: ChatState, p: ChatPermissions, now: () -> Long, onSend: (String) -> Boolean) {
    var text by rememberSaveable { mutableStateOf("") }
    var left by remember { mutableLongStateOf(0L) }
    val focus = LocalFocusManager.current
    LaunchedEffect(state.waitUntilMs) {
        while (true) {
            left = (state.waitUntilMs - now()).coerceAtLeast(0)
            if (left == 0L) break
            delay(TICK_MS)
        }
    }
    if (p.slowModeSeconds > 0 && !p.canModerate) {
        Note(aunPlural(R.plurals.viewer_chat_slow_mode, p.slowModeSeconds, p.slowModeSeconds))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.take(ChatPermissions.MAX_LENGTH) },
            placeholder = { Text(stringResource(R.string.viewer_chat_hint)) },
            supportingText = if (text.length > ChatPermissions.MAX_LENGTH - COUNTER_FROM) {
                {
                    Text(
                        aunString(
                            R.string.viewer_chat_count,
                            numberLabel(text.length.toLong()),
                            numberLabel(ChatPermissions.MAX_LENGTH.toLong())
                        )
                    )
                }
            } else {
                null
            },
            maxLines = LINES,
            modifier = Modifier.weight(1f).testTag("chat-field")
        )
        if (left > 0) {
            val seconds = ((left + MS - 1) / MS).toInt()
            Text(
                numberLabel(seconds.toLong()),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = FanousTokens.Spacing.md).testTag("chat-wait")
            )
        } else {
            IconButton(
                onClick = {
                    if (onSend(text)) {
                        text = ""
                        focus.clearFocus()
                    }
                },
                enabled = text.isNotBlank() && !state.sending,
                modifier = Modifier.testTag("chat-send")
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.viewer_send))
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = FanousTokens.Spacing.sm).testTag("chat-note")
    )
}

private const val TICK_MS = 250L
private const val MS = 1_000L
private const val LINES = 3
private const val COUNTER_FROM = 100
