package net.alummahnow.viewer

import android.content.Context
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.alummahnow.core.ApiClient
import net.alummahnow.core.ApiClientConfig
import net.alummahnow.core.Tenant
import net.alummahnow.core.bridge.AunClient
import net.alummahnow.core.bridge.BuildBrand
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.ads.HiddenAds
import net.alummahnow.core.bridge.ads.HttpAdsApi
import net.alummahnow.core.bridge.ads.OwnAds
import net.alummahnow.core.bridge.attestation.HttpAttestationApi
import net.alummahnow.core.bridge.attestation.PlayIntegrityProofProvider
import net.alummahnow.core.bridge.auth.AuthBridge
import net.alummahnow.core.bridge.auth.AuthState
import net.alummahnow.core.bridge.auth.SessionAuthBridge
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.coreTenant
import net.alummahnow.core.bridge.downloads.HttpDownloadsApi
import net.alummahnow.core.bridge.duplicates.CoreDuplicatesRepository
import net.alummahnow.core.bridge.duplicates.DuplicatesRepository
import net.alummahnow.core.bridge.links.SiteAppCertificates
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
import net.alummahnow.core.bridge.studio.AccountSession
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.core.CoreAccountSession
import net.alummahnow.core.bridge.studio.core.CoreStudioRepository
import net.alummahnow.core.bridge.studio.core.KeystoreSecureStorage
import net.alummahnow.core.bridge.studio.core.OAuthClientSettings
import net.alummahnow.core.bridge.studio.deletion.AccountDeletion
import net.alummahnow.core.bridge.studio.deletion.DeletionDevice
import net.alummahnow.core.bridge.studio.deletion.DeletionRecords
import net.alummahnow.core.bridge.studio.deletion.HttpDeletionApi
import net.alummahnow.core.bridge.studio.deletion.SecureDeletionRecords
import net.alummahnow.core.bridge.telemetry.CoreTelemetryService
import net.alummahnow.core.bridge.telemetry.NullTelemetryService
import net.alummahnow.core.bridge.telemetry.TelemetryService
import net.alummahnow.core.bridge.theme.HttpSiteThemeService
import net.alummahnow.core.bridge.viewer.CommentReviewWatching
import net.alummahnow.core.bridge.viewer.CoreViewerRepository
import net.alummahnow.core.bridge.viewer.GuestTokens
import net.alummahnow.core.bridge.viewer.HttpAvatarUploader
import net.alummahnow.core.bridge.viewer.RealtimeCommentReviews
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.design.language.AppLanguage
import net.alummahnow.design.theme.DisplayPrefsStore
import net.alummahnow.design.theme.PrefsSiteThemeCache
import net.alummahnow.design.theme.SiteThemeStore
import net.alummahnow.fanous.FanousThemeId
import net.alummahnow.feature.viewer.terms.ViewerTermsStore
import net.alummahnow.integrity.PlayIntegrityTokenSource
import net.alummahnow.player.offline.DownloadAvailabilitySyncWorker
import net.alummahnow.player.offline.DownloadSyncRunner
import net.alummahnow.player.offline.OfflineDownloadStore
import net.alummahnow.player.offline.PlaybackResumeStore
import net.alummahnow.push.FirebasePushTokens
import net.alummahnow.viewer.ads.ViewerAdsHost
import net.alummahnow.viewer.ads.adClock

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

    /** Signed-in viewer library duplicate cleanup (`AUN-DUPLICATES`). */
    val duplicates: DuplicatesRepository? get() = null

    /** What a signed-in viewer does on the site: like, subscribe, save, history, comments, chat, posts, profile. */
    val viewer: ViewerRepository? get() = null
    fun viewerFor(userId: String?, channelId: String?): ViewerRepository? = viewer

    /** The channel's decisions on the viewer's own waiting comments, as they are made. Null for a guest and in tests. */
    val commentReviews: CommentReviewWatching? get() = null

    /** Terms accepted before the first comment, chat message or post, per account. Null in builds without [viewer]. */
    val viewerTerms: ViewerTermsStore? get() = null

    /** Work that outlives a screen (the last watch-progress record as the page closes). */
    val appScope: CoroutineScope? get() = null

    /** A guest's watch positions, kept on the device. Null in tests: nothing is resumed or kept. */
    val watchProgress: DeviceWatchProgress? get() = null

    /** The Autoplay next switch. Null in tests: Autoplay is on and has no switch. */
    val autoplay: AutoplayPreference? get() = null

    /** The account state; the bell, inbox and push registration exist only while signed in. */
    val authState: StateFlow<AuthState> get() = GuestState

    /** FCM registration. Null without Firebase config, and in tests. */
    val pushRegistration: PushRegistration? get() = null

    /** Browser sign-in (PKCE in a Custom Tab, the session Studio uses). Null keeps the app guest-only (tests). */
    suspend fun accessibleChannels(): List<StudioChannel> = emptyList()

    val session: AccountSession? get() = null

    /** Our own ads on Home and the video page. Null in tests: there are none. */
    val ads: OwnAds? get() = null

    /** Studio on this device. Null in tests: the website's Studio opens. */
    val studioApp: StudioApp? get() = null

    /** Account deletion, the same flow Studio runs. Null with [session]. */
    val deletion: AccountDeletion? get() = null
    val deletionRecords: DeletionRecords? get() = null

    /** Signs the account out: push goes while its token still works, then the session ends here and at the issuer. */
    suspend fun signOut() = Unit

    /** Drops per-account clients of [userId] (signed out or deleted). */
    fun forget(userId: String) = Unit

    fun pushLocale(): String = Locale.getDefault().toLanguageTag()
}

private val GuestState: StateFlow<AuthState> = MutableStateFlow<AuthState>(AuthState.SignedOut).asStateFlow()

/**
 * Manual DI for the viewer. Accounts go through aun-core's `AuthManager` ([CoreAccountSession], shared with Studio);
 * the catalog still uses the `Temporary*` HTTP bindings until aun-core serves them.
 */
class AppContainer(context: Context) : ViewerContainer {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    override val appScope: CoroutineScope get() = scope
    override val watchProgress: DeviceWatchProgress by lazy { DeviceWatchProgress(appContext) }
    override val autoplay: AutoplayPreference by lazy { AutoplayPreference(appContext, scope) }

    /** The language the app shows, not the process default, which Android sets from the whole device list. */
    override fun pushLocale(): String = AppLanguage.locale(appContext).toLanguageTag()

    override val catalog: CatalogRepository = TemporaryCatalogRepository(BuildConfig.API_BASE_URL, accessToken = { auth.accessToken() })
    override val live: LiveRepository = HttpLiveRepository(BuildConfig.API_BASE_URL, accessToken = { auth.accessToken() })
    private val tenant = buildTenant()
    private val coreSession = CoreAccountSession(
        tenant,
        OAuthClientSettings(issuer = BuildConfig.AUTH_ISSUER, clientId = BuildConfig.AUTH_CLIENT_ID, redirectUri = REDIRECT_URI),
        KeystoreSecureStorage(context)
    )
    override val session: AccountSession = coreSession
    override val studioApp: StudioApp = InstalledStudioApp(
        appContext,
        BuildConfig.STUDIO_APP_ID,
        SiteAppCertificates(BuildConfig.WEB_BASE_URL),
        appContext.getSharedPreferences("aun_app_certificates", Context.MODE_PRIVATE),
        BuildConfig.STUDIO_PUBLISHED
    )
    val auth: AuthBridge = SessionAuthBridge(coreSession, scope)
    override val ads by lazy {
        OwnAds(
            HttpAdsApi(BuildConfig.API_BASE_URL),
            ViewerAdsHost(
                appContext,
                catalog,
                active = coreSession.active::value,
                accounts = coreSession.accounts::value,
                isReadable = coreSession::isReadable,
                token = auth::accessToken
            ),
            HiddenAds(appContext.getSharedPreferences("aun_viewer_ads", Context.MODE_PRIVATE)),
            clock = ::adClock
        )
    }
    override val notifications: NotificationsRepository =
        HttpNotificationsRepository(BuildConfig.API_BASE_URL, accessToken = auth::accessToken)
    override val events: EventsRepository = HttpEventsRepository(BuildConfig.API_BASE_URL, accessToken = auth::accessToken)
    private val clients = mutableMapOf<String, ApiClient>()

    /** One API client per account: it keeps acting as that account and refreshes its token on 401. */
    fun clientFor(userId: String): ApiClient = synchronized(clients) {
        clients.getOrPut(userId) {
            coreSession.manager.apiClient(apiConfig(), userId)
        }
    }

    private fun apiConfig() = ApiClientConfig(
        baseUrl = BuildConfig.API_BASE_URL,
        userAgent = USER_AGENT,
        locale = null,
        timeoutMs = null,
        maxAttempts = null,
        client = AunClient.value("viewer", BuildConfig.VERSION_NAME)
    )

    override fun forget(userId: String) {
        synchronized(clients) { clients.remove(userId) }?.close()
        viewerTerms.forget(userId)
    }

    /** The signed-in account's client. Throws [CoreError.NotSignedIn] for a guest. */
    fun activeClient(): ApiClient = clientFor(coreSession.active.value?.userId ?: throw CoreError.NotSignedIn())

    override val duplicates: DuplicatesRepository = CoreDuplicatesRepository(::activeClient)

    /** A visitor's client: public reads (comments, posts, live chat state) without a token, as on the website. */
    private val guestClient: ApiClient by lazy { ApiClient.forTenant(tenant, apiConfig(), GuestTokens) }

    /** Play Integrity proofs for videos API writes; off until the videos admin turns Android attestation on. */
    private val proofs = PlayIntegrityProofProvider(
        HttpAttestationApi(BuildConfig.API_BASE_URL, USER_AGENT),
        PlayIntegrityTokenSource(context),
        context.packageName
    )

    private val studio = CoreStudioRepository(::activeClient)
    override suspend fun accessibleChannels() = studio.channels().filterNot { it.isSuspended }

    fun profileSetupFor(userId: String) = CoreViewerRepository({ clientFor(userId) }, proofs)

    override fun viewerFor(userId: String?, channelId: String?): ViewerRepository = CoreViewerRepository(
        client = { userId?.let(::clientFor) ?: guestClient },
        actingChannelId = channelId,
        signedIn = { userId != null },
        proofs = proofs,
        upload = HttpAvatarUploader(
            apiBaseUrl = BuildConfig.API_BASE_URL,
            userAgent = USER_AGENT,
            clientHeader = AunClient.value("viewer", BuildConfig.VERSION_NAME),
            accessToken = { coreSession.accessToken() },
            proofs = proofs
        )
    )

    override val commentReviews: CommentReviewWatching =
        RealtimeCommentReviews("wss://${BuildConfig.REALTIME_HOST}/ws", accessToken = auth::accessToken)

    override val deletionRecords: DeletionRecords =
        SecureDeletionRecords(KeystoreSecureStorage(context, "aun_deletion", discardUnreadableValues = false))

    /** The viewer has no uploads: holding and purging them is a no-op; the rest is Studio's deletion flow. */
    override val deletion = AccountDeletion(
        deletionRecords,
        HttpDeletionApi(
            apiBaseUrl = BuildConfig.API_BASE_URL,
            issuer = BuildConfig.AUTH_ISSUER,
            userAgent = USER_AGENT,
            clientHeader = AunClient.value("viewer", BuildConfig.VERSION_NAME),
            proofs = proofs
        ),
        object : DeletionDevice {
            override suspend fun token(userId: String): String? =
                if (coreSession.active.value?.userId == userId) coreSession.accessToken() else null
            override suspend fun holdUploads(userId: String) = Unit
            override suspend fun releaseUploads(userId: String) = Unit
            override suspend fun purgeUploads(userId: String) = Unit
            override suspend fun endSession(userId: String) = coreSession.removeLocally(userId)
        }
    )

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
    override val displayPrefs = DisplayPrefsStore(appContext)

    /** The site theme an admin picks, the one the websites show (admin-api `GET /public/site-theme`). */
    val siteTheme = SiteThemeStore(
        HttpSiteThemeService(BuildConfig.ADMIN_API_BASE_URL)::siteTheme,
        PrefsSiteThemeCache(appContext),
        brandTheme = FanousThemeId.fromSite(BuildBrand.siteTheme)
    )
    override val viewerTerms = ViewerTermsStore(appContext.getSharedPreferences("aun_viewer_terms", Context.MODE_PRIVATE))
    override val blockStore = ViewerBlockStore(
        appContext.getSharedPreferences("aun_viewer_blocks", Context.MODE_PRIVATE)
    )
    override val telemetry: TelemetryService = CoreTelemetryService.createOrNull(
        tenant = { tenant },
        appVersion = BuildConfig.VERSION_NAME,
        deviceClass = if (context.resources.configuration.smallestScreenWidthDp >= 600) "tablet" else "phone",
        videosApiBaseUrl = BuildConfig.API_BASE_URL,
        userAgent = USER_AGENT,
        clientHeader = AunClient.value("viewer", BuildConfig.VERSION_NAME),
        bufferPath = File(appContext.noBackupFilesDir, "viewer-telemetry-buffer.json").absolutePath,
        initialEnabled = false
    )

    override val authState: StateFlow<AuthState> get() = auth.state

    /** Push is removed while the account's token still works, then the session ends here and at the issuer. */
    override suspend fun signOut() {
        val userId = coreSession.active.value?.userId
        pushRegistration?.unregisterBeforeSignOut()
        auth.signOut()
        userId?.let(::forget)
    }

    val downloads: OfflineDownloadStore by lazy { OfflineDownloadStore.createDefault(appContext) }
    val resumeStore: PlaybackResumeStore by lazy {
        PlaybackResumeStore(File(appContext.noBackupFilesDir, "aun_playback_resume.json"))
    }

    /** Signed-in state for Listen, downloads and Android Auto (each also needs its switch on for the account). */
    val account = ViewerAccountSession(
        auth = auth,
        catalog = catalog,
        featuresCache = ViewerFeaturesCache(File(appContext.noBackupFilesDir, "aun_viewer_features")),
        downloads = { downloads },
        resumeStore = { resumeStore },
        scope = scope,
        onSignedIn = { DownloadAvailabilitySyncWorker.schedule(appContext) },
        onSignedOut = { DownloadAvailabilitySyncWorker.cancel(appContext) }
    )

    val downloadSync by lazy {
        DownloadSyncRunner(
            store = downloads,
            api = HttpDownloadsApi(BuildConfig.API_BASE_URL, clientHeader = AunClient.value("viewer", BuildConfig.VERSION_NAME)),
            accessToken = { auth.accessToken() },
            activeUserId = { account.activeUserId }
        )
    }

    companion object {
        /** Registered for "Viewer (iOS / Android)" in both environments; PKCE and `state` are checked by aun-auth. */
        const val REDIRECT_URI = "${BuildConfig.URL_SCHEME}://auth/callback"
        private val USER_AGENT = "${BuildBrand.userAgent}-Viewer-Android/${BuildConfig.VERSION_NAME}"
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
