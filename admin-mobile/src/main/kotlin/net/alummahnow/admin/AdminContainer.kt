package net.alummahnow.admin

import android.content.Context
import java.io.File
import net.alummahnow.admin.board.BoardServices
import net.alummahnow.admin.media.PrivateMedia
import net.alummahnow.admin.push.FirebaseDevice
import net.alummahnow.admin.push.PushDevice
import net.alummahnow.admin.security.AppLock
import net.alummahnow.admin.security.StepUp
import net.alummahnow.core.bridge.AunClient
import net.alummahnow.core.bridge.BuildBrand
import net.alummahnow.core.bridge.admin.AdminHttp
import net.alummahnow.core.bridge.admin.HttpAdminAlerts
import net.alummahnow.core.bridge.admin.HttpAdminChecks
import net.alummahnow.core.bridge.admin.HttpAdminDecisions
import net.alummahnow.core.bridge.admin.HttpAdminFigures
import net.alummahnow.core.bridge.admin.HttpAdminPeople
import net.alummahnow.core.bridge.admin.HttpAdminWork
import net.alummahnow.core.bridge.admin.HttpReviewService
import net.alummahnow.core.bridge.admin.PrivateHttp
import net.alummahnow.core.bridge.admin.PushRegistrar
import net.alummahnow.core.bridge.admin.ReviewService
import net.alummahnow.core.bridge.attestation.HttpAttestationApi
import net.alummahnow.core.bridge.attestation.PlayIntegrityProofProvider
import net.alummahnow.core.bridge.coreTenant
import net.alummahnow.core.bridge.studio.AccountSession
import net.alummahnow.core.bridge.studio.core.CoreAccountSession
import net.alummahnow.core.bridge.studio.core.KeystoreSecureStorage
import net.alummahnow.core.bridge.studio.core.OAuthClientSettings
import net.alummahnow.core.bridge.telemetry.CoreTelemetryService
import net.alummahnow.core.bridge.telemetry.NullTelemetryService
import net.alummahnow.core.bridge.telemetry.TelemetryService
import net.alummahnow.core.bridge.theme.HttpSiteThemeService
import net.alummahnow.design.format.BrandText
import net.alummahnow.design.theme.PrefsSiteThemeCache
import net.alummahnow.design.theme.SiteThemeStore
import net.alummahnow.fanous.FanousThemeId
import net.alummahnow.integrity.PlayIntegrityTokenSource

/** What the Admin UI needs. Tests pass fixtures (no network, no pushes, no AI). */
interface AdminServices {
    val session: AccountSession
    val review: ReviewService
    val push: PushRegistrar
    val pushDevice: PushDevice
    val prefs: AdminPrefs
    val lock: AppLock
    val stepUp: StepUp
    val telemetry: TelemetryService get() = NullTelemetryService

    /** Every page besides the review queue; null opens the queue alone. */
    val board: BoardServices? get() = null

    /** The tenant these services belong to. */
    val brandId: String get() = AdminBrand.DEFAULT_ID

    /** The brand's name in [language]; null is the build's own. */
    fun brandText(language: String): BrandText? = null

    /** Another brand still has someone signed in on this device. */
    fun othersSignedIn(): Boolean = false

    /** The site theme an admin picks, the one the websites show; none draws the site default. */
    val siteTheme: SiteThemeStore? get() = null
}

/**
 * Manual DI for one [brand]: its own sign-in, settings, cache and push registration. Sign-in and tokens go through
 * aun-core (the Studio sign-in); admin-api through the private client.
 */
class AdminContainer(context: Context, private val brand: AdminBrand, private val othersSignedIn: () -> Boolean) : AdminServices {
    override val brandId: String get() = brand.id

    override fun brandText(language: String) = brand.text(language)

    override fun othersSignedIn() = othersSignedIn.invoke()

    init {
        PrivateHttp.aunClient = AunClient.value("admin", BuildConfig.VERSION_NAME)
    }

    private val tenant = coreTenant(id = brand.id, auth = brand.authIssuer, api = brand.apiBaseUrl, adminApi = brand.adminApiBaseUrl)

    override val session: AccountSession = CoreAccountSession(
        tenant,
        OAuthClientSettings(issuer = brand.authIssuer, clientId = brand.authClientId, redirectUri = REDIRECT_URI),
        // Its own key store, separate from Studio's and from the other brands': signing out of one never touches another.
        KeystoreSecureStorage(context, name = brand.storageName("aun_admin_secure"))
    )
    private val http = HttpReviewService(
        adminApi = brand.adminApiBaseUrl,
        videosApi = brand.apiBaseUrl,
        accessToken = { session.accessToken() },
        proofs = PlayIntegrityProofProvider(
            HttpAttestationApi(brand.apiBaseUrl, USER_AGENT, PrivateHttp.client),
            PlayIntegrityTokenSource(context),
            context.packageName
        ),
        servesAllStaff = WHOLE,
        hosts = brand.hosts
    )
    override val review: ReviewService = http
    override val board: BoardServices? = if (WHOLE) board() else null
    override val push: PushRegistrar = http
    override val pushDevice: PushDevice = FirebaseDevice(context.applicationContext)
    override val prefs = AdminPrefs(context, brand)
    override val siteTheme = SiteThemeStore(
        HttpSiteThemeService(brand.adminApiBaseUrl, PrivateHttp.client)::siteTheme,
        PrefsSiteThemeCache(context, brand.storageName(PrefsSiteThemeCache.PREFS)),
        brandTheme = FanousThemeId.fromSite(brand.siteTheme)
    )
    override val lock = AppLock()
    override val stepUp = StepUp()
    override val telemetry: TelemetryService = CoreTelemetryService.createOrNull(
        tenant = { tenant },
        appVersion = BuildConfig.VERSION_NAME,
        deviceClass = if (context.resources.configuration.smallestScreenWidthDp >= 600) "tablet" else "phone",
        videosApiBaseUrl = brand.apiBaseUrl,
        userAgent = USER_AGENT,
        clientHeader = AunClient.value("admin", BuildConfig.VERSION_NAME),
        bufferPath = File(context.applicationContext.noBackupFilesDir, "admin-telemetry-buffer.json").absolutePath,
        initialEnabled = prefs.telemetryEnabled
    )

    private fun board(): BoardServices {
        val admin = AdminHttp(brand.adminApiBaseUrl, accessToken = { session.accessToken() })
        return BoardServices(
            figures = HttpAdminFigures(admin),
            decisions = HttpAdminDecisions(admin, http),
            checks = HttpAdminChecks(admin),
            work = HttpAdminWork(admin),
            people = HttpAdminPeople(admin),
            alerts = HttpAdminAlerts(admin),
            site = brand.site,
            picture = PrivateMedia::load
        )
    }

    companion object {
        /** Production keeps the review queue alone until the other pages have been checked against its server. */
        const val WHOLE = BuildConfig.ENV_NAME == "qa"
        const val SCHEME = BuildConfig.URL_SCHEME
        const val REDIRECT_URI = "$SCHEME://auth/callback"
        private val USER_AGENT = "${BuildBrand.userAgent}-Admin-Android/${BuildConfig.VERSION_NAME}"
    }
}
