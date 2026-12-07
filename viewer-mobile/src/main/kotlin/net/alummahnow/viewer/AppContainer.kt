package net.alummahnow.viewer

import android.content.Context
import java.io.File
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.alummahnow.core.bridge.AunClient
import net.alummahnow.core.bridge.auth.AuthBridge
import net.alummahnow.core.bridge.auth.AuthState
import net.alummahnow.core.bridge.auth.GuestOnlyAuthBridge
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.live.HttpLiveRepository
import net.alummahnow.core.bridge.live.LiveRepository
import net.alummahnow.core.bridge.notifications.EventsRepository
import net.alummahnow.core.bridge.notifications.HttpAppPushRegistrar
import net.alummahnow.core.bridge.notifications.HttpEventsRepository
import net.alummahnow.core.bridge.notifications.HttpNotificationsRepository
import net.alummahnow.core.bridge.notifications.NotificationsRepository
import net.alummahnow.core.bridge.notifications.PushRegistration
import net.alummahnow.core.bridge.notifications.SharedPrefsInstallIdStore
import net.alummahnow.core.bridge.safety.ViewerBlockStore
import net.alummahnow.core.bridge.telemetry.CoreTelemetryService
import net.alummahnow.core.bridge.telemetry.NullTelemetryService
import net.alummahnow.core.bridge.telemetry.TelemetryService
import net.alummahnow.push.FirebasePushTokens

/** What the app's screens need. [AppContainer] is the real one; tests hand in fakes. */
interface ViewerContainer {
    val catalog: CatalogRepository
    val live: LiveRepository
    val displayPrefs: DisplayPrefsStore
    val blockStore: ViewerBlockStore
    val telemetry: TelemetryService get() = NullTelemetryService

    /** Signed-in only (`E22`): the bell, inbox and quiet hours. Null in tests and builds without them. */
    val notifications: NotificationsRepository? get() = null

    /** The public events calendar (`E22` §7). */
    val events: EventsRepository? get() = null

    /** The account state; the bell, inbox and push registration exist only while signed in. */
    val authState: StateFlow<AuthState> get() = GuestState

    /** FCM registration. Null without Firebase config, and in tests. */
    val pushRegistration: PushRegistration? get() = null

    fun pushLocale(): String = Locale.getDefault().toLanguageTag()
}

private val GuestState: StateFlow<AuthState> = MutableStateFlow<AuthState>(AuthState.SignedOut).asStateFlow()

/**
 * Manual DI for the viewer. When the aun-core UniFFI AAR is published, swap the `Temporary*` /
 * `GuestOnly*` bindings here for the core-backed implementations; nothing else changes.
 */
class AppContainer(context: Context) : ViewerContainer {
    override val catalog: CatalogRepository = TemporaryCatalogRepository(BuildConfig.API_BASE_URL)
    override val live: LiveRepository = HttpLiveRepository(BuildConfig.API_BASE_URL)
    val auth: AuthBridge = GuestOnlyAuthBridge()
    override val notifications: NotificationsRepository =
        HttpNotificationsRepository(BuildConfig.API_BASE_URL, accessToken = auth::accessToken)
    override val events: EventsRepository = HttpEventsRepository(BuildConfig.API_BASE_URL, accessToken = auth::accessToken)

    /** FCM registration (`app: "viewer"`). Null when the build has no Firebase config. */
    private val pushTokens = FirebasePushTokens(context, BuildConfig.FIREBASE_CONFIGURED)
    override val pushRegistration: PushRegistration? = PushRegistration(
        app = "viewer",
        registrar = HttpAppPushRegistrar(BuildConfig.API_BASE_URL, accessToken = auth::accessToken),
        tokens = pushTokens,
        installIds = SharedPrefsInstallIdStore(context, "viewer_push"),
        appVersion = BuildConfig.VERSION_NAME,
        available = pushTokens::available
    ).takeIf { BuildConfig.FIREBASE_CONFIGURED }
    override val displayPrefs = DisplayPrefsStore(context.applicationContext)
    override val blockStore = ViewerBlockStore(
        context.applicationContext.getSharedPreferences("aun_viewer_blocks", Context.MODE_PRIVATE)
    )
    override val telemetry: TelemetryService = CoreTelemetryService.createOrNull(
        appVersion = BuildConfig.VERSION_NAME,
        deviceClass = if (context.resources.configuration.smallestScreenWidthDp >= 600) "tablet" else "phone",
        videosApiBaseUrl = BuildConfig.API_BASE_URL,
        userAgent = "AlUmmahNow-Viewer-Android/${BuildConfig.VERSION_NAME}",
        clientHeader = AunClient.value("viewer", BuildConfig.VERSION_NAME),
        bufferPath = File(context.applicationContext.noBackupFilesDir, "viewer-telemetry-buffer.json").absolutePath,
        initialEnabled = false
    )

    override val authState: StateFlow<AuthState> get() = auth.state

    /**
     * Sign-out for when the viewer gets accounts (Epic 9.1; today it is guest-only, so nothing calls this yet).
     * Push is removed while the account's token still works, then the session ends.
     */
    suspend fun signOut() {
        pushRegistration?.unregisterBeforeSignOut()
        auth.signOut()
    }
}
