package net.alummahnow.viewer

import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.alummahnow.core.bridge.auth.AuthBridge
import net.alummahnow.core.bridge.auth.AuthState
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.player.offline.OfflineDownloadStore
import net.alummahnow.player.offline.PlaybackResumeStore
import org.json.JSONArray
import org.json.JSONObject

/**
 * Last-known `/api/me/features` answer per account (one file per account, named by a hash of its id).
 * Only a real answer is ever written; a failed request never overwrites it.
 */
class ViewerFeaturesCache(private val dir: File) {
    private fun fileFor(userId: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(userId.toByteArray())
        val hash = digest.joinToString("") { byte ->
            val v = byte.toInt()
            "${HEX_DIGITS[(v ushr NIBBLE_SHIFT) and NIBBLE_MASK]}${HEX_DIGITS[v and NIBBLE_MASK]}"
        }
        return File(dir, "${hash.take(HASH_CHARS)}.json")
    }

    @Synchronized
    fun load(userId: String): UserFeatures? {
        val file = fileFor(userId)
        if (!file.exists()) return null
        return runCatching {
            val arr = JSONObject(file.readText()).optJSONArray("enabled") ?: return@runCatching null
            UserFeatures((0 until arr.length()).mapNotNull { i -> arr.optString(i).takeIf { it.isNotEmpty() } }.toSet())
        }.getOrNull()
    }

    @Synchronized
    fun save(userId: String, features: UserFeatures) {
        dir.mkdirs()
        val file = fileFor(userId)
        val tmp = File(dir, "${file.name}.tmp")
        tmp.writeText(JSONObject().put("enabled", JSONArray(features.enabled.sorted())).toString())
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
    }

    @Synchronized
    fun clear(userId: String) {
        fileFor(userId).delete()
    }

    private companion object {
        const val HASH_CHARS = 40
        const val HEX_DIGITS = "0123456789abcdef"
        const val NIBBLE_SHIFT = 4
        const val NIBBLE_MASK = 0x0f
    }
}

/**
 * Follows sign-in for the personal Listen/Downloads/Android Auto surfaces (E14-D3: signed-in only).
 * - Signed in: last-known switches for that account right away (else everything off), then a refresh.
 *   A failed refresh (offline) keeps the last-known answer, so saved downloads stay playable offline.
 * - Signed out: everything off; that account's cached switches, downloads and resume point are removed.
 */
class ViewerAccountSession(
    private val auth: AuthBridge,
    private val catalog: CatalogRepository,
    private val featuresCache: ViewerFeaturesCache,
    private val downloads: () -> OfflineDownloadStore,
    private val resumeStore: () -> PlaybackResumeStore,
    private val scope: CoroutineScope,
    private val onSignedIn: () -> Unit = {},
    private val onSignedOut: () -> Unit = {}
) {
    private val mutex = Mutex()
    private val mutableFeatures = MutableStateFlow(UserFeatures.NONE)
    val features: StateFlow<UserFeatures> = mutableFeatures.asStateFlow()

    @Volatile
    var activeUserId: String? = null
        private set

    val listenModeEnabled: Boolean get() = activeUserId != null && mutableFeatures.value.listenMode

    fun start() {
        scope.launch { auth.state.collect { onAuthState(it) } }
    }

    suspend fun onAuthState(state: AuthState) {
        when (state) {
            is AuthState.SignedIn -> {
                mutex.withLock {
                    val previous = activeUserId
                    if (previous != null && previous != state.accountId) signOutLocked(previous)
                    activeUserId = state.accountId
                    apply(featuresCache.load(state.accountId) ?: UserFeatures.NONE)
                }
                refresh()
                if (activeUserId == state.accountId) onSignedIn()
            }

            AuthState.SignedOut -> {
                // Only a real sign-out (someone was signed in) cleans up; a guest start does nothing.
                val previous = mutex.withLock { activeUserId?.also { signOutLocked(it) } }
                if (previous != null) onSignedOut()
            }
        }
    }

    /** Re-reads the switches for the signed-in account. Failure keeps the last-known answer. */
    suspend fun refresh() {
        val userId = activeUserId ?: return
        val token = auth.accessToken() ?: return
        val latest = catalog.viewerFeatures(token) ?: return
        mutex.withLock {
            if (activeUserId != userId) return
            featuresCache.save(userId, latest)
            apply(latest)
        }
    }

    private fun signOutLocked(userId: String) {
        activeUserId = null
        apply(UserFeatures.NONE)
        featuresCache.clear(userId)
        downloads().clearForUser(userId)
        resumeStore().clear()
    }

    private fun apply(features: UserFeatures) {
        mutableFeatures.value = features
        downloads().offlineDownloadsEnabled = activeUserId != null && features.offlineDownloads
    }
}
