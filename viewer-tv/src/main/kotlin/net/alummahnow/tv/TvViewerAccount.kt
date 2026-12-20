package net.alummahnow.tv

import android.content.Context
import kotlinx.coroutines.flow.StateFlow
import net.alummahnow.core.ApiClientConfig
import net.alummahnow.core.bridge.AunClient
import net.alummahnow.core.bridge.BuildBrand
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.duplicates.CoreDuplicatesRepository
import net.alummahnow.core.bridge.duplicates.DuplicatesRepository
import net.alummahnow.core.bridge.studio.StudioAccount
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.core.bridge.studio.core.CoreAccountSession
import net.alummahnow.core.bridge.studio.core.DeviceSignInPrompt
import net.alummahnow.core.bridge.studio.core.KeystoreSecureStorage
import net.alummahnow.core.bridge.studio.core.OAuthClientSettings
import net.alummahnow.core.bridge.viewer.CoreViewerRepository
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
    val close: () -> Unit = {}
)

internal class CoreTvViewerAccount(context: Context, private val catalog: CatalogRepository) : TvViewerAccount {
    private val session = CoreAccountSession(
        OAuthClientSettings(
            issuer = BuildConfig.AUTH_ISSUER,
            clientId = BuildConfig.AUTH_CLIENT_ID,
            redirectUri = "",
            deviceAuthorizationEndpoint = "${BuildConfig.AUTH_ISSUER}/device_authorization"
        ),
        KeystoreSecureStorage(context, "aun_tv_secure")
    )

    override val active = session.active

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
        return TvAccountContent(
            viewer = CoreViewerRepository(client = { client }),
            duplicates = CoreDuplicatesRepository { client },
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
