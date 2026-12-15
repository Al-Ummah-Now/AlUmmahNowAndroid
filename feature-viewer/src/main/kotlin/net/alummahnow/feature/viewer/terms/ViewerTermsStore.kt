package net.alummahnow.feature.viewer.terms

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The Terms of Service and Community Guidelines, accepted once per account before the first comment, chat message or
 * post (Play's user-generated content policy; `store/play/content-rating.md`). The videos API has no viewer terms
 * step (only creators accept terms, `/api/me/creator/terms`), so the acceptance is kept on the device, per account
 * and per [VERSION]: raising [VERSION] asks everyone again. When the API gains a viewer step this class is the one
 * place to call it.
 */
class ViewerTermsStore(private val prefs: SharedPreferences? = null) {
    private val memory = MutableStateFlow(load())

    /** Account ids that accepted the current [VERSION]. */
    val acceptedBy: StateFlow<Set<String>> = memory.asStateFlow()

    fun isAccepted(userId: String): Boolean = userId in memory.value

    fun accept(userId: String) {
        memory.value = memory.value + userId
        prefs?.edit()?.putInt(key(userId), VERSION)?.apply()
    }

    /** Forgets an account (signed out of this device or deleted). */
    fun forget(userId: String) {
        memory.value = memory.value - userId
        prefs?.edit()?.remove(key(userId))?.apply()
    }

    private fun load(): Set<String> = prefs?.all.orEmpty()
        .filter { (k, v) -> k.startsWith(PREFIX) && v == VERSION }
        .keys.map { it.removePrefix(PREFIX) }.toSet()

    private fun key(userId: String) = PREFIX + userId

    companion object {
        /** The version of the Terms and Guidelines the dialog presents. */
        const val VERSION = 1
        private const val PREFIX = "accepted:"
    }
}
