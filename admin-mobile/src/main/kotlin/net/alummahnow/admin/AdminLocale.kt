package net.alummahnow.admin

import android.content.Context
import java.util.Locale
import net.alummahnow.design.language.AppLanguage

/** The app language: the one picked in Settings, else the device's main language ("Match device", the default). */
object AdminLocale {
    /** The picked language: in the app, else for the app in Android's settings; null while it matches the device. */
    fun choice(context: Context, prefs: AdminPrefs): String? = prefs.language ?: AppLanguage.current(context)

    fun locale(context: Context, prefs: AdminPrefs): Locale = prefs.language?.let(Locale::forLanguageTag) ?: AppLanguage.locale(context)

    /** Keeps the pick; null matches the device again, which also clears a language picked in Android's settings. */
    fun choose(context: Context, prefs: AdminPrefs, language: String?) {
        prefs.language = language
        if (language == null && AppLanguage.current(context) != null) AppLanguage.set(context, null)
    }

    /** [base] in the open brand's language: for screens, and for alerts drawn while no screen is open. */
    fun wrap(base: Context): Context = AppLanguage.wrap(base, locale(base, AdminPrefs(base, AdminBrands(base).open)))
}
