package net.alummahnow.studio

import android.content.Context
import android.os.Build
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.alummahnow.core.ApiClient
import net.alummahnow.core.ApiClientConfig
import net.alummahnow.core.Tenant
import net.alummahnow.core.bridge.AunClient
import net.alummahnow.core.bridge.BuildBrand
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.attestation.HttpAttestationApi
import net.alummahnow.core.bridge.attestation.PlayIntegrityProofProvider
import net.alummahnow.core.bridge.coreTenant
import net.alummahnow.core.bridge.duplicates.CoreDuplicatesRepository
import net.alummahnow.core.bridge.duplicates.DuplicatesRepository
import net.alummahnow.core.bridge.notifications.CoreNotificationsRepository
import net.alummahnow.core.bridge.notifications.PushRegistration
import net.alummahnow.core.bridge.notifications.SharedPrefsInstallIdStore
import net.alummahnow.core.bridge.playlistsuggest.CorePlaylistSuggestRepository
import net.alummahnow.core.bridge.playlistsuggest.PlaylistSuggestRepository
import net.alummahnow.core.bridge.studio.AccountSession
import net.alummahnow.core.bridge.studio.ChannelTeamRepository
import net.alummahnow.core.bridge.studio.CollaborationsRepository
import net.alummahnow.core.bridge.studio.StudioLiveRepository
import net.alummahnow.core.bridge.studio.StudioRepository
import net.alummahnow.core.bridge.studio.core.CoreAccountSession
import net.alummahnow.core.bridge.studio.core.CoreChannelTeamRepository
import net.alummahnow.core.bridge.studio.core.CoreCollaborationsRepository
import net.alummahnow.core.bridge.studio.core.CoreStudioRepository
import net.alummahnow.core.bridge.studio.core.CoreUploadQueue
import net.alummahnow.core.bridge.studio.core.CoreWidgetSource
import net.alummahnow.core.bridge.studio.core.KeystoreSecureStorage
import net.alummahnow.core.bridge.studio.core.OAuthClientSettings
import net.alummahnow.core.bridge.studio.deletion.AccountDeletion
import net.alummahnow.core.bridge.studio.deletion.DeletionDevice
import net.alummahnow.core.bridge.studio.deletion.DeletionRecords
import net.alummahnow.core.bridge.studio.deletion.HttpDeletionApi
import net.alummahnow.core.bridge.studio.deletion.SecureDeletionRecords
import net.alummahnow.core.bridge.telemetry.CoreTelemetryService
import net.alummahnow.core.bridge.telemetry.TelemetryConsent
import net.alummahnow.core.bridge.telemetry.TelemetryService
import net.alummahnow.core.bridge.theme.HttpSiteThemeService
import net.alummahnow.core.bridge.viewer.CoreViewerRepository
import net.alummahnow.design.language.AppLanguage
import net.alummahnow.design.theme.DisplayPrefsStore
import net.alummahnow.design.theme.PrefsSiteThemeCache
import net.alummahnow.design.theme.SiteThemeStore
import net.alummahnow.fanous.FanousThemeId
import net.alummahnow.feature.editor.editorExportDir
import net.alummahnow.feature.studio.live.LiveSession
import net.alummahnow.feature.studio.widgets.StudioWidgets
import net.alummahnow.feature.studio.widgets.StudioWidgetsApp
import net.alummahnow.feature.upload.UploadScheduler
import net.alummahnow.integrity.PlayIntegrityTokenSource
import net.alummahnow.push.FirebasePushTokens

/** Manual DI for Studio. Everything network- or token-related goes through aun-core. */
class AppContainer(context: Context) : StudioContainer {
    private val appContext = context.applicationContext
    private val tenant = buildTenant()
    private val coreSession = CoreAccountSession(
        tenant,
        OAuthClientSettings(issuer = BuildConfig.AUTH_ISSUER, clientId = BuildConfig.AUTH_CLIENT_ID, redirectUri = REDIRECT_URI),
        KeystoreSecureStorage(context)
    )
    override val session: AccountSession = coreSession

    private val clients = mutableMapOf<String, ApiClient>()

    /** One API client per account: it keeps acting as that account and refreshes its token on 401. */
    fun clientFor(userId: String): ApiClient = synchronized(clients) {
        clients.getOrPut(userId) {
            coreSession.manager.apiClient(
                ApiClientConfig(
                    baseUrl = BuildConfig.API_BASE_URL,
                    userAgent = USER_AGENT,
                    locale = null,
                    timeoutMs = null,
                    maxAttempts = null,
                    client = AunClient.value("studio", BuildConfig.VERSION_NAME)
                ),
                userId
            )
        }
    }

    override fun forget(userId: String) {
        synchronized(clients) { clients.remove(userId) }?.close()
        synchronized(duplicateRepos) { duplicateRepos.remove(userId) }
        synchronized(suggestRepos) { suggestRepos.remove(userId) }
    }

    private fun activeClient(): ApiClient = clientFor(session.active.value?.userId ?: throw CoreError.NotSignedIn())

    /** Play Integrity proofs for videos API writes; off until the videos admin turns Android attestation on. */
    private val proofs = PlayIntegrityProofProvider(
        HttpAttestationApi(BuildConfig.API_BASE_URL, USER_AGENT),
        PlayIntegrityTokenSource(context),
        context.packageName
    )

    override val repository: StudioRepository = CoreStudioRepository(::activeClient, proofs)

    fun profileSetupFor(userId: String) = CoreViewerRepository({ clientFor(userId) }, proofs)

    override fun repositoryFor(userId: String): StudioRepository = CoreStudioRepository({ clientFor(userId) }, proofs)

    override fun liveRepositoryFor(userId: String): StudioLiveRepository = CoreStudioRepository({ clientFor(userId) }, proofs)

    override fun teamRepositoryFor(userId: String): ChannelTeamRepository =
        CoreChannelTeamRepository(CoreStudioRepository({ clientFor(userId) }, proofs))

    override fun collaborationsFor(userId: String): CollaborationsRepository =
        CoreCollaborationsRepository(CoreStudioRepository({ clientFor(userId) }, proofs))

    override val live: LiveSession by lazy { LiveSession.create(context, appScope, ::liveRepositoryFor) }

    private val duplicateRepos = mutableMapOf<String, DuplicatesRepository>()

    override fun duplicatesFor(userId: String): DuplicatesRepository = synchronized(duplicateRepos) {
        duplicateRepos.getOrPut(userId) { CoreDuplicatesRepository { clientFor(userId) } }
    }

    private val suggestRepos = mutableMapOf<String, PlaylistSuggestRepository>()

    override fun playlistSuggestFor(userId: String): PlaylistSuggestRepository = synchronized(suggestRepos) {
        suggestRepos.getOrPut(userId) { CorePlaylistSuggestRepository { clientFor(userId) } }
    }

    override val displayPrefs = DisplayPrefsStore(context)

    /** The site theme an admin picks, the one the websites show (admin-api `GET /public/site-theme`). */
    val siteTheme = SiteThemeStore(
        HttpSiteThemeService(BuildConfig.ADMIN_API_BASE_URL)::siteTheme,
        PrefsSiteThemeCache(context),
        brandTheme = FanousThemeId.fromSite(BuildBrand.siteTheme)
    )

    /** The language the app shows, not the process default, which Android sets from the whole device list. */
    override fun pushLocale(): String = AppLanguage.locale(appContext).toLanguageTag()

    override fun notificationsFor(userId: String) = CoreNotificationsRepository { clientFor(userId) }

    override val exports = PendingExports(editorExportDir(context), File(context.filesDir, "pending-exports.json"))

    private val telemetryPrefs = context.applicationContext.getSharedPreferences("aun_studio_telemetry", Context.MODE_PRIVATE)

    override val telemetry: TelemetryService = CoreTelemetryService.createOrNull(
        tenant = { tenant },
        appVersion = BuildConfig.VERSION_NAME,
        deviceClass = if (context.resources.configuration.smallestScreenWidthDp >= 600) "tablet" else "phone",
        videosApiBaseUrl = BuildConfig.API_BASE_URL,
        userAgent = USER_AGENT,
        clientHeader = AunClient.value("studio", BuildConfig.VERSION_NAME),
        bufferPath = File(context.applicationContext.noBackupFilesDir, "studio-telemetry-buffer.json").absolutePath,
        initialEnabled = telemetryPrefs.getBoolean(KEY_TELEMETRY_ENABLED, false)
    )

    override fun isTelemetryEnabled(): Boolean = telemetryPrefs.getBoolean(KEY_TELEMETRY_ENABLED, false)

    override fun setTelemetryEnabled(enabled: Boolean): Boolean {
        if (enabled) {
            if (!telemetry.setConsent(TelemetryConsent.FULL)) {
                telemetry.setConsent(TelemetryConsent.OFF)
                telemetryPrefs.edit().putBoolean(KEY_TELEMETRY_ENABLED, false).commit()
                return false
            }
            if (!telemetryPrefs.edit().putBoolean(KEY_TELEMETRY_ENABLED, true).commit()) {
                telemetry.setConsent(TelemetryConsent.OFF)
                return false
            }
            return true
        }
        telemetry.setConsent(TelemetryConsent.OFF)
        return telemetryPrefs.edit().putBoolean(KEY_TELEMETRY_ENABLED, false).commit()
    }

    override val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        scope.launch { exports.follow(session.accounts) }
    }

    /** The home screen widgets: the active account's, read with its own client. */
    val widgets = StudioWidgets(
        context,
        StudioWidgetsApp(
            session = session.active,
            sourceFor = { userId -> CoreWidgetSource { call -> clientFor(userId).requestPath(call).body } },
            siteTheme = siteTheme,
            displayPrefs = displayPrefs,
            webHost = BuildConfig.WEB_HOST,
            version = BuildConfig.VERSION_NAME,
            activity = MainActivity::class.java
        ),
        scope
    )

    override val deletionRecords: DeletionRecords =
        SecureDeletionRecords(KeystoreSecureStorage(context, "aun_deletion", discardUnreadableValues = false))

    @Volatile
    var transferRunning = false

    override val uploads: CoreUploadQueue = CoreUploadQueue(
        context = context,
        tenant = tenant,
        activeUserId = { session.active.value?.userId },
        clientFor = ::clientFor,
        repositoryFor = ::repositoryFor,
        onWorkNeeded = { UploadScheduler.start(context) },
        onWorkLeft = { UploadScheduler.recover(context) },
        blocked = { deletionRecords.isUnsure(it) },
        transfersAllowed = { Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || transferRunning },
        collaborationsFor = ::collaborationsFor
    )

    override val deletion = AccountDeletion(
        deletionRecords,
        HttpDeletionApi(
            apiBaseUrl = BuildConfig.API_BASE_URL,
            issuer = BuildConfig.AUTH_ISSUER,
            userAgent = USER_AGENT,
            clientHeader = AunClient.value("studio", BuildConfig.VERSION_NAME),
            proofs = proofs
        ),
        object : DeletionDevice {
            override suspend fun token(userId: String): String? =
                if (session.active.value?.userId == userId) session.accessToken() else null
            override suspend fun holdUploads(userId: String) {
                withContext(Dispatchers.Main) { live.leave(userId) }
                uploads.holdUploads(userId)
            }
            override suspend fun releaseUploads(userId: String) = uploads.releaseUploads(userId)
            override suspend fun purgeUploads(userId: String) {
                uploads.purgeAccount(userId)
                withContext(Dispatchers.IO) { exports.remove(userId) }
            }
            override suspend fun endSession(userId: String) = session.removeLocally(userId)
        }
    )

    private val pushTokens = FirebasePushTokens(context, BuildConfig.FIREBASE_CONFIGURED)
    override val push: PushRegistration? = PushRegistration(
        app = "studio",
        registrar = CorePushRegistrar { call -> activeClient().requestPath(call) },
        tokens = pushTokens,
        installIds = SharedPrefsInstallIdStore(context, "studio_push"),
        appVersion = BuildConfig.VERSION_NAME,
        available = pushTokens::available
    ).takeIf { BuildConfig.FIREBASE_CONFIGURED }

    companion object {
        const val REDIRECT_URI = "${BuildConfig.URL_SCHEME}://auth/callback"
        private val USER_AGENT = "${BuildBrand.userAgent}-Studio-Android/${BuildConfig.VERSION_NAME}"
        private const val KEY_TELEMETRY_ENABLED = "telemetry_enabled"
    }
}

/** The build's brand, for the Core. */
private fun buildTenant(): Tenant = coreTenant(
    id = BuildConfig.BRAND_ID,
    auth = BuildConfig.AUTH_ISSUER,
    api = BuildConfig.API_BASE_URL,
    adminApi = BuildConfig.ADMIN_API_BASE_URL,
    web = BuildConfig.WEB_BASE_URL,
    shortLinks = BuildConfig.SHORT_LINK_HOST
)
