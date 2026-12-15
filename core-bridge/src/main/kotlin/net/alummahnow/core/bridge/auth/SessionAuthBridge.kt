package net.alummahnow.core.bridge.auth

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.AccountSession
import net.alummahnow.core.bridge.studio.SignInMode
import net.alummahnow.core.bridge.studio.StudioAccount

/**
 * [AuthBridge] over the same [AccountSession] Studio and Admin use (aun-auth `AuthManager`: PKCE S256 in a Custom Tab,
 * tokens in the Android Keystore). The viewer keeps one account: signing in as someone else replaces it.
 */
class SessionAuthBridge(private val session: AccountSession, scope: CoroutineScope) : AuthBridge {
    override val state: StateFlow<AuthState> = session.active
        .map { it.toAuthState() }
        .stateIn(scope, SharingStarted.Eagerly, session.active.value.toAuthState())

    override val isSignInAvailable: Boolean = true

    override suspend fun beginPkceSignIn(): String = session.beginSignIn(SignInMode.DEFAULT)

    override suspend fun beginDeviceSignIn(): DeviceCode = throw CoreError.Unavailable("device flow is for TV apps")

    override suspend fun accessToken(): String? = session.accessToken()

    /** Signs the active account out here and revokes it at the issuer. Other accounts left on the device go too. */
    override suspend fun signOut() {
        session.active.value?.let { session.signOut(it.userId) }
        session.accounts.value.forEach { session.removeLocally(it.userId) }
    }

    companion object {
        fun StudioAccount?.toAuthState(): AuthState = if (this == null) {
            AuthState.SignedOut
        } else {
            AuthState.SignedIn(
                accountId = userId,
                displayName = label,
                email = email,
                avatarUrl = avatarUrl,
                needsReauth = needsReauth
            )
        }
    }
}
