package net.alummahnow.feature.viewer.discovery

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.viewer.SubscriptionState
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.feature.viewer.R

@Composable
internal fun ChannelSubscribeButton(channelId: String, viewer: ViewerRepository?, onSignIn: (() -> Unit)?) {
    if (viewer == null && onSignIn == null) return
    val scope = rememberCoroutineScope()
    var subscription by remember(channelId, viewer) { mutableStateOf<SubscriptionState?>(null) }
    var saving by remember(channelId, viewer) { mutableStateOf(false) }
    var failed by remember(channelId, viewer) { mutableStateOf(false) }
    LaunchedEffect(channelId, viewer) {
        if (viewer != null) {
            try {
                subscription = viewer.subscription(channelId)
            } catch (_: CoreError) {
                subscription = null
            }
        }
    }
    Column {
        Button(enabled = !saving, onClick = {
            if (viewer == null) {
                onSignIn?.invoke()
            } else {
                saving = true
                failed = false
                scope.launch {
                    try {
                        val before = subscription ?: viewer.subscription(channelId)
                        subscription = viewer.setSubscribed(channelId, !before.subscribed)
                    } catch (_: CoreError) {
                        failed = true
                    } finally {
                        saving = false
                    }
                }
            }
        }) {
            val label = if (subscription?.subscribed == true) R.string.collection_subscribed else R.string.collection_subscribe
            Text(stringResource(label))
        }
        if (failed) Text(stringResource(R.string.discovery_retry), color = MaterialTheme.colorScheme.error)
    }
}
