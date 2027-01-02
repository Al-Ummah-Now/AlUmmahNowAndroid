package net.alummahnow.core.bridge.studio.core

import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import net.alummahnow.core.AccountInfo
import net.alummahnow.core.AuthConfig
import net.alummahnow.core.AuthEvent
import net.alummahnow.core.AuthListener
import net.alummahnow.core.AuthManager
import net.alummahnow.core.DeviceLogin
import net.alummahnow.core.LoginPrompt
import net.alummahnow.core.SecureStorage
import net.alummahnow.core.Tenant
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.auth.passkey.PasskeyApi
import net.alummahnow.core.bridge.auth.passkey.PasskeyAuthenticator
import net.alummahnow.core.bridge.auth.passkey.PasskeyFlow
import net.alummahnow.core.bridge.auth.passkey.RegisteredPasskey
import net.alummahnow.core.bridge.studio.AccountSession
import net.alummahnow.core.bridge.studio.SignInMode
import net.alummahnow.core.bridge.studio.StudioAccount
import okhttp3.HttpUrl.Companion.toHttpUrl

/** Native OAuth client settings for one environment (Epic 9.1: one public PKCE client per app). */
data class OAuthClientSettings(
    val issuer: String,
    val clientId: String,
    val redirectUri: String,
    val scopes: List<String> = listOf("openid", "profile", "email", "offline_access"),
    val deviceAuthorizationEndpoint: String? = null
) {
    internal val logoutUrl: String
        get() = issuer.trimEnd('/').toHttpUrl().newBuilder()
            .addPathSegment("logout")
            .addQueryParameter("client_id", clientId)
            .addQueryParameter("post_logout_redirect_uri", URI(redirectUri).resolve("logout").toString())
            .build()
            .toString()
}

/** [AccountSession] over aun-auth's `AuthManager`, for one brand: the issuer must be its sign-in host. */
class CoreAccountSession(
    tenant: Tenant,
    private val settings: OAuthClientSettings,
    storage: SecureStorage
) : AccountSession {
    val manager: AuthManager = AuthManager.forTenant(
        tenant,
        AuthConfig(
            issuer = settings.issuer,
            clientId = settings.clientId,
            redirectUri = settings.redirectUri,
            scopes = settings.scopes,
            authorizationEndpoint = null,
            tokenEndpoint = null,
            deviceAuthorizationEndpoint = settings.deviceAuthorizationEndpoint
        ),
        storage
    )

    private val mutableAccounts = MutableStateFlow<List<StudioAccount>>(emptyList())
    private val mutableActive = MutableStateFlow<StudioAccount?>(null)
    override val accounts: StateFlow<List<StudioAccount>> = mutableAccounts.asStateFlow()
    override val active: StateFlow<StudioAccount?> = mutableActive.asStateFlow()

    /** The accounts on this device could be read. When not, "nobody is signed in" is not known, only not seen. */
    @Volatile
    var isReadable = false
        private set

    init {
        manager.addListener(
            object : AuthListener {
                override fun onEvent(event: AuthEvent) {
                    if (event is AuthEvent.ReauthRequired) AunLog.w("auth", "reauth required")
                    refresh()
                }
            }
        )
        refresh()
    }

    private fun refresh() {
        isReadable = runCatching {
            mutableAccounts.value = manager.accounts().map { it.toModel() }
            mutableActive.value = manager.activeAccount()?.toModel()
        }.onFailure { AunLog.e("auth", "account list unreadable", it) }.isSuccess
    }

    override fun beginSignIn(mode: SignInMode): String = coreCall {
        val prompt = when (mode) {
            SignInMode.DEFAULT -> LoginPrompt.Default
            SignInMode.ADD_ACCOUNT -> LoginPrompt.Login
            SignInMode.SILENT -> LoginPrompt.Silent
        }
        manager.beginLoginWithPrompt(prompt).url
    }

    override fun beginStepUp(maxAgeSeconds: Int): String = coreCall {
        val url = manager.beginLoginWithPrompt(LoginPrompt.Login).url.toHttpUrl()
        url.newBuilder().removeAllQueryParameters("max_age").addQueryParameter("max_age", maxAgeSeconds.toString()).build().toString()
    }

    override suspend fun completeSignIn(redirectUrl: String): StudioAccount = withContext(Dispatchers.IO) {
        val info = coreCall { manager.completeLogin(redirectUrl) }
        refresh()
        AunLog.i("auth", "signed in", "accounts" to mutableAccounts.value.size)
        info.toModel()
    }

    suspend fun beginDeviceSignIn(): DeviceSignInPrompt = withContext(Dispatchers.IO) {
        DeviceSignInPrompt(coreCall { manager.beginDeviceLogin() })
    }

    suspend fun completeDeviceSignIn(prompt: DeviceSignInPrompt): StudioAccount = withContext(Dispatchers.IO) {
        val info = coreCall { manager.completeDeviceLogin(prompt.login) }
        refresh()
        info.toModel()
    }

    override fun switchTo(userId: String) {
        coreCall { manager.switchAccount(userId) }
        refresh()
    }

    override fun setActiveChannel(channelId: String?) {
        coreCall { manager.setActiveChannel(channelId) }
        refresh()
    }

    override suspend fun signOut(userId: String): String = withContext(Dispatchers.IO) {
        coreCall { manager.signOutAndRevoke(userId) }
        refresh()
        AunLog.i("auth", "signed out", "remaining" to mutableAccounts.value.size)
        logoutUrl
    }

    override val logoutUrl: String get() = settings.logoutUrl

    override suspend fun removeLocally(userId: String) = withContext(Dispatchers.IO) {
        if (manager.accounts().any { it.userId == userId }) coreCall { manager.signOut(userId) }
        refresh()
    }

    override suspend fun accessToken(): String? = withContext(Dispatchers.IO) { coreCall { manager.accessToken() } }

    /** Native passkeys over the same PKCE attempt and token exchange as the browser sign-in. */
    private val passkeys = PasskeyFlow(
        api = PasskeyApi(settings.issuer),
        clientId = settings.clientId,
        redirectUri = settings.redirectUri,
        // `prompt` is irrelevant here: the URL is never opened, only its code_challenge and state are used.
        beginAuthorization = { coreCall { manager.beginLoginWithPrompt(LoginPrompt.Login).url } },
        completeRedirect = ::completeSignIn,
        accessToken = ::accessToken
    )

    override suspend fun signInWithPasskey(authenticator: PasskeyAuthenticator): StudioAccount = passkeys.signIn(authenticator)

    override suspend fun addPasskey(authenticator: PasskeyAuthenticator, name: String?): RegisteredPasskey =
        passkeys.register(authenticator, name).also { AunLog.i("auth", "passkey added") }
}

private fun AccountInfo.toModel() = StudioAccount(
    userId = userId,
    displayName = displayName,
    email = email,
    avatarUrl = avatarUrl,
    activeChannelId = activeChannelId,
    needsReauth = needsReauth
)

class DeviceSignInPrompt internal constructor(internal val login: DeviceLogin) {
    val code: String get() = login.userCode()
    val verificationUri: String get() = login.verificationUri()
    val qrUri: String get() = login.verificationUriComplete() ?: verificationUri

    fun cancel() = login.cancel()
}
