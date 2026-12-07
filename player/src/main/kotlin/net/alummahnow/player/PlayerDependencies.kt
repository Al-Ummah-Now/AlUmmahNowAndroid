package net.alummahnow.player

import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.player.offline.DownloadSyncExecutor
import net.alummahnow.player.offline.OfflineDownloadStore
import net.alummahnow.player.offline.PlaybackResumeStore

/**
 * Implemented by each app's Application so [AunPlaybackService] (started by the system, e.g. from
 * Android Auto or a media button) can reach the catalogue without a DI framework.
 */
interface PlayerDependencies {
    val catalog: CatalogRepository

    /** Activity to open when the user taps the media notification. */
    val sessionActivityClass: Class<*>

    /** Phones cast to Chromecast; TV apps are cast targets themselves and Fire TV has no Play services. */
    val castEnabled: Boolean get() = true

    /**
     * `listenMode` for the signed-in account from `/api/me/features` (last known answer, else off).
     * Off, or signed out, hides every Android Auto surface.
     */
    val listenModeEnabled: Boolean get() = false

    /** The signed-in account, or null when signed out (no personal surfaces at all). */
    val activeUserId: String? get() = null

    /** Bearer token for the signed-in account; null when signed out. */
    suspend fun accessToken(): String? = null

    val downloadStore: OfflineDownloadStore? get() = null
    val resumeStore: PlaybackResumeStore? get() = null
    val downloadSyncExecutor: DownloadSyncExecutor? get() = null
}
