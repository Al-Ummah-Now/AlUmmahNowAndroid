package net.alummahnow.viewer

import android.app.Application
import androidx.annotation.OptIn
import androidx.media3.cast.Cast
import androidx.media3.common.util.UnstableApi
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.telemetry.CoreTelemetryService
import net.alummahnow.design.language.AppLanguage
import net.alummahnow.player.PlayerDependencies
import net.alummahnow.player.offline.DownloadSyncExecutor
import net.alummahnow.player.offline.OfflineDownloadStore
import net.alummahnow.player.offline.PlaybackResumeStore
import net.alummahnow.push.AppPushNotifications

class AunViewerApp : Application(), PlayerDependencies {
    lateinit var container: AppContainer
        private set

    override val catalog: CatalogRepository get() = container.catalog
    override val sessionActivityClass: Class<*> = MainActivity::class.java
    override val listenModeEnabled: Boolean get() = container.account.listenModeEnabled
    override val activeUserId: String? get() = container.account.activeUserId
    override val downloadStore: OfflineDownloadStore get() = container.downloads
    override val resumeStore: PlaybackResumeStore get() = container.resumeStore
    override val downloadSyncExecutor: DownloadSyncExecutor get() = container.downloadSync

    override suspend fun accessToken(): String? = container.auth.accessToken()

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        AppPushNotifications.ensureChannels(AppLanguage.wrap(this))
        AunLog.enabled = BuildConfig.DEBUG || BuildConfig.ENV_NAME == "qa"
        container = AppContainer(this)
        CoreTelemetryService.installUncaughtExceptionHandler(container.telemetry)
        container.account.start()
        // Chromecast is optional: devices without Google Play services simply don't show the cast button.
        runCatching { Cast.getSingletonInstance(this).initialize() }
            .onFailure { AunLog.w("app", "cast init failed", "error" to it.message) }
        AunLog.i("app", "started", "env" to BuildConfig.ENV_NAME)
    }
}
