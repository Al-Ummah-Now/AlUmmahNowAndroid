package net.alummahnow.core.bridge.ads

import android.content.SharedPreferences

/** "Hide this ad": the ids hidden on this device, newest first. Never sent anywhere. */
class HiddenAds(private val prefs: SharedPreferences? = null) {
    @Volatile
    private var newestFirst: List<String> = (prefs?.all?.get(KEY) as? String).orEmpty().split(SEPARATOR).filter { it.isNotEmpty() }

    val ids: Set<String> get() = newestFirst.toSet()

    @Synchronized
    fun hide(id: String) {
        newestFirst = (listOf(id) + (newestFirst - id)).take(MOST)
        prefs?.edit()?.putString(KEY, newestFirst.joinToString(SEPARATOR))?.apply()
    }

    companion object {
        const val MOST = 200
        private const val KEY = "hidden"
        private const val SEPARATOR = "\n"
    }
}
