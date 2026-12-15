package net.alummahnow.core.bridge.auth

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.AccountSession
import net.alummahnow.core.bridge.studio.SignInMode
import net.alummahnow.core.bridge.studio.StudioAccount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionAuthBridgeTest {
    private class FakeSession : AccountSession {
        override val accounts = MutableStateFlow<List<StudioAccount>>(emptyList())
        override val active = MutableStateFlow<StudioAccount?>(null)
        val signedOut = mutableListOf<String>()
        val removed = mutableListOf<String>()
        var modes = mutableListOf<SignInMode>()

        fun sign(account: StudioAccount) {
            accounts.value = accounts.value + account
            active.value = account
        }

        override fun beginSignIn(mode: SignInMode): String {
            modes += mode
            return "https://auth.example/authorize?state=s1"
        }
        override suspend fun completeSignIn(redirectUrl: String): StudioAccount = error("unused")
        override fun switchTo(userId: String) = Unit
        override fun setActiveChannel(channelId: String?) = Unit
        override suspend fun signOut(userId: String): String {
            signedOut += userId
            accounts.value = accounts.value.filter { it.userId != userId }
            if (active.value?.userId == userId) active.value = accounts.value.firstOrNull()
            return "https://auth.example/logout"
        }
        override suspend fun removeLocally(userId: String) {
            removed += userId
            accounts.value = accounts.value.filter { it.userId != userId }
            if (active.value?.userId == userId) active.value = null
        }
        override suspend fun accessToken(): String? = active.value?.let { "token-${it.userId}" }
    }

    private val salma = StudioAccount("u1", "Salma", "salma@example.com", "https://cdn.example/a.png", null, needsReauth = false)

    @Test
    fun followsTheActiveAccount() = runBlocking {
        val session = FakeSession()
        val bridge = SessionAuthBridge(session, CoroutineScope(Dispatchers.Unconfined))
        assertEquals(AuthState.SignedOut, bridge.state.value)
        assertTrue(bridge.isSignInAvailable)
        assertEquals(null, bridge.accessToken())

        session.sign(salma)
        assertEquals(AuthState.SignedIn("u1", "Salma", "salma@example.com", "https://cdn.example/a.png"), bridge.state.value)
        assertEquals("token-u1", bridge.accessToken())

        session.active.value = salma.copy(needsReauth = true)
        assertTrue((bridge.state.value as AuthState.SignedIn).needsReauth)
    }

    @Test
    fun nameFallsBackToEmail() {
        val state = with(SessionAuthBridge) { salma.copy(displayName = " ").toAuthState() } as AuthState.SignedIn
        assertEquals("salma@example.com", state.displayName)
    }

    @Test
    fun signInIsTheDefaultBrowserFlow() = runBlocking {
        val session = FakeSession()
        val bridge = SessionAuthBridge(session, CoroutineScope(Dispatchers.Unconfined))
        assertEquals("https://auth.example/authorize?state=s1", bridge.beginPkceSignIn())
        assertEquals(listOf(SignInMode.DEFAULT), session.modes)
    }

    @Test
    fun signOutRevokesTheActiveAccountAndLeavesNoOtherBehind() = runBlocking {
        val session = FakeSession()
        val bridge = SessionAuthBridge(session, CoroutineScope(Dispatchers.Unconfined))
        session.sign(salma.copy(userId = "old"))
        session.sign(salma)
        bridge.signOut()
        assertEquals(listOf("u1"), session.signedOut)
        assertEquals(listOf("old"), session.removed)
        assertEquals(AuthState.SignedOut, bridge.state.value)
    }

    @Test(expected = CoreError.Unavailable::class)
    fun deviceFlowIsForTv() {
        runBlocking { SessionAuthBridge(FakeSession(), CoroutineScope(Dispatchers.Unconfined)).beginDeviceSignIn() }
    }
}
