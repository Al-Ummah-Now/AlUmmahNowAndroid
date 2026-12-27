package net.alummahnow.tv

import android.content.Context
import kotlinx.coroutines.flow.StateFlow
import net.alummahnow.core.ApiClientConfig
import net.alummahnow.core.Tenant
import net.alummahnow.core.bridge.AunClient
import net.alummahnow.core.bridge.BuildBrand
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.coreTenant
import net.alummahnow.core.bridge.duplicates.CoreDuplicatesRepository
import net.alummahnow.core.bridge.duplicates.DuplicatesRepository
import net.alummahnow.core.bridge.studio.StudioAccount
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.core.bridge.studio.core.CoreAccountSession
import net.alummahnow.core.bridge.studio.core.CoreStudioRepository
import net.alummahnow.core.bridge.studio.core.DeviceSignInPrompt
import net.alummahnow.core.bridge.studio.core.KeystoreSecureStorage
import net.alummahnow.core.bridge.studio.core.OAuthClientSettings
import net.alummahnow.core.bridge.viewer.CoreViewerRepository
import net.alummahnow.core.bridge.viewer.ProfileSetup
import net.alummahnow.core.bridge.viewer.ViewerRepository

internal interface TvViewerAccount {
    val active: StateFlow<StudioAccount?>
    suspend fun begin(): DeviceSignInPrompt
    suspend fun complete(prompt: DeviceSignInPrompt)
    suspend fun signOut(userId: String)
    fun open(userId: String): TvAccountContent
}

internal class TvAccountContent(
    val viewer: ViewerRepository,
    val duplicates: DuplicatesRepository,
    val features: suspend () -> UserFeatures,
    val profileSetup: ProfileSetup? = null,
    /** The channels the account owns or has a role on, without the suspended ones. */
    val channels: suspend () -> List<StudioChannel> = { emptyList() },
    val close: () -> Unit = {}
)

internal class CoreTvViewerAccount(context: Context, private val catalog: CatalogRepository) : TvViewerAccount {
    private val session = CoreAccountSession(
        buildTenant(),
        OAuthClientSettings(
            issuer = BuildConfig.AUTH_ISSUER,
            clientId = BuildConfig.AUTH_CLIENT_ID,
            redirectUri = "",
            deviceAuthorizationEndpoint = "${BuildConfig.AUTH_ISSUER}/device_authorization"
        ),
        KeystoreSecureStorage(context, "aun_tv_secure")
    )

    override val active = session.active

    /** Null for a guest. */
    suspend fun accessToken(): String? = session.accessToken()

    override suspend fun begin() = session.beginDeviceSignIn()

    override suspend fun complete(prompt: DeviceSignInPrompt) {
        session.completeDeviceSignIn(prompt)
    }

    override suspend fun signOut(userId: String) {
        session.signOut(userId)
    }

    override fun open(userId: String): TvAccountContent {
        val config = ApiClientConfig(
            baseUrl = BuildConfig.API_BASE_URL,
            userAgent = "${BuildBrand.userAgent}-TV-Android/${BuildConfig.VERSION_NAME}",
            locale = null,
            timeoutMs = null,
            maxAttempts = null,
            client = AunClient.value("tv", BuildConfig.VERSION_NAME)
        )
        val client = session.manager.apiClient(config, userId)
        val viewer = CoreViewerRepository(client = { client })
        return TvAccountContent(
            viewer = viewer,
            profileSetup = viewer,
            duplicates = CoreDuplicatesRepository { client },
            channels = { CoreStudioRepository({ client }).channels().filterNot { it.isSuspended } },
            features = {
                val token = session.accessToken()
                if (token == null || session.active.value?.userId != userId) {
                    UserFeatures.NONE
                } else {
                    catalog.viewerFeatures(token) ?: UserFeatures.NONE
                }
            },
            close = client::close
        )
    }
}

/** The build's brand, for the Core. */
internal fun buildTenant(): Tenant = coreTenant(
    id = BuildConfig.BRAND_ID,
    auth = BuildConfig.AUTH_ISSUER,
    api = BuildConfig.API_BASE_URL,
    adminApi = BuildConfig.ADMIN_API_BASE_URL,
    web = BuildConfig.WEB_BASE_URL,
    shortLinks = BuildConfig.SHORT_LINK_HOST
)
