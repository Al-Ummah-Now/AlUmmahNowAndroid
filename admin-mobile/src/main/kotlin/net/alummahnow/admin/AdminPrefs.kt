package net.alummahnow.admin

import android.content.Context
import java.util.UUID
import net.alummahnow.design.language.AppLanguage

/**
 * Small per-device settings, each brand with its own: the explicit Light/Dark choice, the app language and the push
 * install id. No media, no URLs and no review content are ever written here (or anywhere else on disk).
 */
class AdminPrefs(context: Context, brand: AdminBrand? = null) {
    private val prefs = context.applicationContext.getSharedPreferences(brand?.storageName(NAME) ?: NAME, Context.MODE_PRIVATE)

    /** `true` dark, `false` light, `null` until the first explicit choice (then the device's setting applies). */
    var dark: Boolean?
        get() = if (prefs.contains(KEY_DARK)) prefs.getBoolean(KEY_DARK, true) else null
        set(value) {
            prefs.edit().apply { if (value == null) remove(KEY_DARK) else putBoolean(KEY_DARK, value) }.apply()
        }

    /** `en` or `ar` once picked; null (the default) matches the device ([AdminLocale]). */
    var language: String?
        get() = prefs.getString(KEY_LANGUAGE, null)?.takeIf { it in LANGUAGES }
        set(value) {
            prefs.edit().apply { if (value in LANGUAGES) putString(KEY_LANGUAGE, value) else remove(KEY_LANGUAGE) }.commit()
        }

    /** This install's id for the push registry (`PUT /api/v1/devices/:installId`). Random; not tied to the person. */
    val installId: String
        get() = prefs.getString(KEY_INSTALL, null) ?: UUID.randomUUID().toString().also { prefs.edit().putString(KEY_INSTALL, it).apply() }

    /** Review alerts were turned off on this device. */
    var alertsOff: Boolean
        get() = prefs.getBoolean(KEY_ALERTS_OFF, false)
        set(value) {
            prefs.edit().putBoolean(KEY_ALERTS_OFF, value).apply()
        }

    /** Opt-in diagnostics & crash reports. Always defaults to `false`. */
    var telemetryEnabled: Boolean
        get() = prefs.getBoolean(KEY_TELEMETRY, false)
        set(value) {
            prefs.edit().putBoolean(KEY_TELEMETRY, value).commit()
        }

    companion object {
        private const val NAME = "aun_admin_prefs"
        private const val KEY_DARK = "dark"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_INSTALL = "install_id"
        private const val KEY_ALERTS_OFF = "alerts_off"
        private const val KEY_TELEMETRY = "telemetry_enabled"
        val LANGUAGES = setOf(AppLanguage.ENGLISH, AppLanguage.ARABIC)
    }
}
