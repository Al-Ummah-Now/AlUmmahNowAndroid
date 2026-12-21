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
import net.alummahnow.core.bridge.viewer.ViewerRejected
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.feature.viewer.R
import net.alummahnow.feature.viewer.ViewerNotice
import net.alummahnow.feature.viewer.noticeFor

@Composable
internal fun ChannelSubscribeButton(channelId: String, viewer: ViewerRepository?, onSignIn: (() -> Unit)?) {
    if ((viewer == null && onSignIn == null) || viewer?.actingChannelId == channelId) return
    val scope = rememberCoroutineScope()
    var subscription by remember(channelId, viewer) { mutableStateOf<SubscriptionState?>(null) }
    var saving by remember(channelId, viewer) { mutableStateOf(false) }
    var errorText by remember(channelId, viewer) { mutableStateOf<Int?>(null) }
    LaunchedEffect(channelId, viewer) {
        if (viewer != null) {
            subscription = try {
                viewer.subscription(channelId)
            } catch (_: CoreError) {
                null
            } catch (_: ViewerRejected) {
                null
            }
        }
    }
    Column {
        Button(enabled = !saving, onClick = {
            if (viewer == null) {
                onSignIn?.invoke()
            } else {
                saving = true
                errorText = null
                scope.launch {
                    try {
                        val before = subscription ?: viewer.subscription(channelId)
                        subscription = viewer.setSubscribed(channelId, !before.subscribed)
                    } catch (e: CoreError) {
                        when (val notice = noticeFor(e, "subscribe")) {
                            ViewerNotice.SignInNeeded -> onSignIn?.invoke() ?: run { errorText = notice.text }
                            is ViewerNotice.Plain -> errorText = notice.text
                        }
                    } catch (e: ViewerRejected) {
                        errorText = noticeFor(e, "subscribe").text
                    } finally {
                        saving = false
                    }
                }
            }
        }) {
            val label = if (subscription?.subscribed == true) R.string.collection_subscribed else R.string.collection_subscribe
            Text(stringResource(label))
        }
        errorText?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
    }
}
