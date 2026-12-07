package net.alummahnow.core.bridge.notifications

import android.content.Context
import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import net.alummahnow.core.bridge.AunLog

/** The device's push token (FCM in the apps, a fake in tests). Both calls are awaited. */
interface PushTokenSource {
    suspend fun token(): String?
    suspend fun deleteToken()
}

/** Where the install id lives. [rotate] gives the device a fresh id for the next account. */
interface InstallIdStore {
    fun current(): String?
    fun save(id: String)

    fun getOrCreate(): String = current() ?: newId().also(::save)

    fun rotate(): String = newId().also(::save)

    companion object {
        /** `inst_` + 32 hex: inside the server's `^[A-Za-z0-9_-]{8,64}$`. */
        fun newId(): String = "inst_" + UUID.randomUUID().toString().replace("-", "")
    }
}

/** The install id in app-private prefs (`<prefsName>`). Random; not tied to the person. */
class SharedPrefsInstallIdStore(context: Context, prefsName: String) : InstallIdStore {
    private val prefs = context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    override fun current(): String? = prefs.getString(KEY, null)
    override fun save(id: String) = prefs.edit().putString(KEY, id).apply()

    private companion object {
        const val KEY = "install_id"
    }
}

/**
 * One app's push registration (`PUT`/`DELETE /api/devices/:installId`).
 *
 * - Register and sign-out cleanup are serialized, so a new account never registers while the previous
 *   account's token is still being deleted.
 * - Sign-out awaits the server `DELETE` and the FCM token deletion, each bounded by [timeoutMs] so a slow
 *   network never stalls sign-out, and then always rotates the install id. If the `DELETE` failed (offline),
 *   the next account registers under a new id instead of hitting `409 install_owned_by_another_user`, and the
 *   old row dies with its deleted token.
 * - Switching accounts (Studio) is a new [register]: the server moves an install with the same token to the
 *   account that registers it, so pushes follow the active account.
 */
class PushRegistration(
    private val app: String,
    private val registrar: AppPushRegistrar,
    private val tokens: PushTokenSource,
    private val installIds: InstallIdStore,
    private val appVersion: String,
    private val available: () -> Boolean,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS
) {
    private val mutex = Mutex()

    /** Registers the signed-in account's device. Returns true when the server accepted it. */
    suspend fun register(locale: String): Boolean = mutex.withLock {
        if (!available()) return@withLock false
        val token = withTimeoutOrNull(timeoutMs) { runCatching { tokens.token() }.getOrNull() } ?: return@withLock false
        runCatching { registrar.register(app, installIds.getOrCreate(), token, locale, appVersion) }
            .onFailure { AunLog.w("push", "register failed", "app" to app, "type" to it.javaClass.simpleName) }
            .isSuccess
    }

    /** Call while the account is still signed in (the `DELETE` needs its token), before ending the session. */
    suspend fun unregisterBeforeSignOut() = mutex.withLock {
        if (!available()) return@withLock
        val current = installIds.current()
        if (current != null) {
            val deleted = withTimeoutOrNull(timeoutMs) { runCatching { registrar.unregister(current) }.isSuccess } == true
            if (!deleted) AunLog.w("push", "unregister failed; rotating install id", "app" to app)
        }
        val tokenGone = withTimeoutOrNull(timeoutMs) { runCatching { tokens.deleteToken() }.isSuccess } == true
        if (!tokenGone) AunLog.w("push", "token delete failed", "app" to app)
        installIds.rotate()
    }

    private companion object {
        const val DEFAULT_TIMEOUT_MS = 5_000L
    }
}
