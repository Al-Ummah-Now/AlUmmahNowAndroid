package net.alummahnow.design.theme

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking

private val Context.dataStore by preferencesDataStore(name = "display")

/**
 * The Light or Dark choice of the viewer and Studio, and the viewer's opt-in telemetry. It belongs to the device, not to
 * an account: signing out or switching keeps it. The language is [net.alummahnow.design.language.AppLanguage]'s.
 */
class DisplayPrefsStore(private val store: DataStore<Preferences>) {
    constructor(context: Context) : this(context.dataStore)

    private val themeKey = stringPreferencesKey("theme")
    private val telemetryKey = booleanPreferencesKey("telemetry_enabled")

    /** The stored mode, or null until one is stored (then the app follows the device). A stored "SYSTEM" is null. */
    val theme: Flow<ThemeMode?> = store.data.map { prefs ->
        prefs[themeKey]?.let { saved -> ThemeMode.entries.firstOrNull { it.name == saved } }
    }

    /** [theme] at once, for a window's first frame. It reads one small file the first time, and memory after that. */
    fun themeNow(): ThemeMode? = runBlocking { theme.first() }

    /** Opt-in diagnostics & crash reports. Always defaults to `false`. */
    val telemetryEnabled: Flow<Boolean> = store.data.map { prefs ->
        prefs[telemetryKey] ?: false
    }

    /** Stores the device's mode the first time the app starts (owner 2026-11-13: Light or Dark, no System). */
    suspend fun adoptDeviceMode(dark: Boolean) {
        store.edit { prefs ->
            val stored = prefs[themeKey]?.let { saved -> ThemeMode.entries.firstOrNull { it.name == saved } }
            if (stored == null) prefs[themeKey] = (if (dark) ThemeMode.DARK else ThemeMode.LIGHT).name
        }
    }

    suspend fun setTheme(mode: ThemeMode) {
        store.edit { it[themeKey] = mode.name }
    }

    suspend fun setTelemetryEnabled(enabled: Boolean) {
        store.edit { it[telemetryKey] = enabled }
    }
}
