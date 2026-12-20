package net.alummahnow.viewer

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.Player
import kotlinx.coroutines.flow.flowOf
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.notifications.NotificationBadge
import net.alummahnow.core.bridge.notifications.NotificationQuietHours
import net.alummahnow.core.bridge.notifications.NotificationsPage
import net.alummahnow.core.bridge.notifications.NotificationsRepository
import net.alummahnow.core.bridge.notifications.QuietHoursPatch
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.feature.viewer.islamic.IslamicExperience

@Composable
internal fun DiscoveryFrameShell(
    catalog: CatalogRepository,
    route: String,
    arabic: Boolean,
    viewer: ViewerRepository? = null,
    player: Player? = null,
    autoplay: AutoplayPreference? = null,
    islamic: IslamicExperience? = null
) {
    val context = LocalContext.current
    val container = remember(context, catalog, arabic, viewer, autoplay, islamic) {
        discoveryContainer(context, catalog, arabic, viewer, autoplay, islamic)
    }
    val links = remember(route) { flowOf(route) }
    WithFixtureImages {
        ViewerNavHost(container, false, links, {}, {}, { false }, rememberPlayer = { player })
    }
}

private fun discoveryContainer(
    context: Context,
    catalog: CatalogRepository,
    arabic: Boolean,
    viewer: ViewerRepository?,
    autoplay: AutoplayPreference?,
    islamic: IslamicExperience? = null
): ViewerContainer {
    val session = FakeAccountSession().apply {
        sign(FakeAccountSession.SALMA.let { if (arabic) it.copy(displayName = "سلمى حداد") else it })
    }
    val local = SignInContainer(context, session, arabic)
    return object : ViewerContainer by local {
        override val catalog = catalog
        override val viewer = viewer ?: local.viewer
        override val autoplay = autoplay
        override val islamic = islamic

        // The app asks for the repository of the identity it acts as: answer with this frame's viewer
        override fun viewerFor(userId: String?, channelId: String?) = this.viewer
        override val notifications = object : NotificationsRepository {
            override suspend fun badge() = NotificationBadge()
            override suspend fun list(limit: Int, cursor: String?) = NotificationsPage(emptyList(), NotificationBadge())
            override suspend fun markSeen(ids: List<String>) = NotificationBadge()
            override suspend fun markAllRead() = NotificationBadge()
            override suspend fun quietHours() = NotificationQuietHours()
            override suspend fun updateQuietHours(patch: QuietHoursPatch) = NotificationQuietHours()
        }
    }
}

enum class DiscoveryFrameDevice(val qualifiers: String) {
    PHONE("w360dp-h800dp-port-xhdpi"),
    FOLDABLE("w673dp-h841dp-port-xhdpi"),
    TABLET("w1024dp-h640dp-land-xhdpi")
}
