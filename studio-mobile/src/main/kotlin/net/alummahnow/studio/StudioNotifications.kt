package net.alummahnow.studio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.notifications.NotificationsRepository
import net.alummahnow.core.bridge.studio.StudioError
import net.alummahnow.core.bridge.studio.StudioRepository
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.components.FanousHeaderButton
import net.alummahnow.design.components.NotificationCountBadge
import net.alummahnow.design.format.badgeCap9Label

internal class StudioInboxState {
    var badgeCount by mutableStateOf<Int?>(null)
    var open by mutableStateOf(false)
    var quietHoursEnabled by mutableStateOf(false)

    fun hide() {
        badgeCount = null
        open = false
    }
}

@Composable
internal fun rememberStudioInbox(notifications: NotificationsRepository?, repository: StudioRepository): StudioInboxState {
    val inbox = remember(notifications, repository) { StudioInboxState() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(notifications, repository, lifecycle, inbox.open) {
        if (notifications == null || inbox.open) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                inbox.refreshBadge(notifications)
                try {
                    inbox.quietHoursEnabled = repository.features(null).quietHours
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    // Keep the last successful feature response.
                }
                delay(BADGE_REFRESH_MS)
            }
        }
    }
    return inbox
}

internal suspend fun StudioInboxState.refreshBadge(notifications: NotificationsRepository) {
    try {
        badgeCount = notifications.badge().visibleCount
    } catch (_: StudioError.FeatureOff) {
        hide()
    } catch (error: CoreError) {
        when (error) {
            is CoreError.NotFound, is CoreError.NotSignedIn -> hide()
            is CoreError.Http -> if (error.code == HTTP_SERVICE_UNAVAILABLE) hide()
            else -> Unit
        }
    }
}

@Composable
internal fun StudioNotificationBell(count: Int, onClick: () -> Unit) {
    val badge = badgeCap9Label(count)
    Box {
        FanousHeaderButton(
            onClick = onClick,
            contentDescription = stringResource(DesignR.string.aun_notifications),
            modifier = Modifier.testTag("studio-notifications").semantics {
                if (badge != null) stateDescription = badge
            },
            icon = Icons.Filled.Notifications,
            outlined = false
        )
        if (badge != null) {
            NotificationCountBadge(
                label = badge,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 7.dp, end = 5.dp)
                    .semantics { hideFromAccessibility() },
                textModifier = Modifier.testTag("studio-notifications-badge")
            )
        }
    }
}

internal fun isStudioWebTarget(url: String): Boolean {
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    return uri.scheme.equals("https", ignoreCase = true) &&
        uri.host.equals(BuildConfig.WEB_HOST, ignoreCase = true) &&
        uri.rawUserInfo == null
}

/** Mirrors the Studio destinations available in the Android shell. */
internal fun hasNativeStudioDestination(path: String): Boolean {
    val segments = path.split('/').filter { it.isNotEmpty() }.drop(2)
    val first = segments.firstOrNull() ?: return true
    val rest = segments.drop(1)
    return when (first) {
        "go" -> rest in STUDIO_WEB_SECTIONS
        "video" -> rest.size == 2 && rest.last() == "edit"
        "collaborations" -> rest.size <= 1
        else -> rest.isEmpty() ||
            rest in CHANNEL_SETTINGS ||
            rest in STUDIO_WEB_SECTIONS ||
            (rest.size == 3 && rest.take(2) == listOf("content", "live")) ||
            (rest.size == 4 && rest.take(2) == listOf("content", "videos") && rest.last() == "edit")
    }
}

private val STUDIO_WEB_SECTIONS = setOf(
    listOf("dashboard"),
    listOf("analytics"),
    listOf("content"),
    listOf("content", "videos"),
    listOf("content", "collaborations")
)

private val CHANNEL_SETTINGS = setOf(listOf("settings", "permissions"), listOf("settings", "collaborations"))

/**
 * The notifications of an upload point at the watch page and at the site's editor; here they open the video's own editor.
 * Those of a waiting comment point at the site's comments page; here waiting comments are on the Dashboard.
 */
internal fun studioNotificationTarget(target: String, key: String?): String = when (key) {
    "uploadReady", "uploadFailed" -> target.replace(UPLOADED_VIDEO, "$1/studio/video/$2/edit")
    "postCommentHeld", "videoCommentHeld", "commentEditHeld" -> target.replace(WAITING_COMMENTS, "$1/dashboard")
    else -> target
}

private val WAITING_COMMENTS = Regex("^((?:https://[^/]+)?(?:/(?:en|ar))?/studio/[^/?#]+)/comments(?:[?#].*)?$")

private val UPLOADED_VIDEO = Regex("^((?:https://[^/]+)?(?:/(?:en|ar))?)/video/([A-Za-z0-9_-]{1,128})(?:/edit)?$")

internal fun localizeStudioNotificationPath(path: String, language: String): String {
    if (!path.startsWith("/") || path.startsWith("//") || path.startsWith("/app/")) return path
    val first = path.substringAfter('/').substringBefore('/').substringBefore('?').substringBefore('#')
    return if (first in setOf("en", "ar")) path else "/${if (language == "ar") "ar" else "en"}$path"
}

private const val HTTP_SERVICE_UNAVAILABLE = 503
private const val BADGE_REFRESH_MS = 60_000L
