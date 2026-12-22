package net.alummahnow.feature.viewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.viewer.ViewerCreatorNavigation
import net.alummahnow.core.bridge.viewer.ViewerOwnership
import net.alummahnow.core.bridge.viewer.ViewerRejected
import net.alummahnow.core.bridge.viewer.ViewerRepository

/** A null access list is still loading. Only a channel profile supplies an owner ID, never a video. */
fun hideChannelSubscription(userId: String?, channels: Set<String>?, channelId: String?, ownerId: String? = null): Boolean =
    userId != null && (channels == null || ViewerOwnership(userId, channels).wrote(ownerId, channelId))

/** Null during the first account access read. Keep known channels during menu refreshes. */
@Composable
fun rememberCreatorNavigation(viewer: ViewerRepository?, userId: String?, menuOpen: Boolean = false): ViewerCreatorNavigation? {
    var access by remember(userId) { mutableStateOf<ViewerCreatorNavigation?>(null) }
    LaunchedEffect(viewer, userId, menuOpen) {
        if (viewer != null && userId != null) {
            access = try {
                viewer.creatorNavigation()
            } catch (_: CoreError) {
                ViewerCreatorNavigation()
            } catch (_: ViewerRejected) {
                ViewerCreatorNavigation()
            }
        }
    }
    return access
}
