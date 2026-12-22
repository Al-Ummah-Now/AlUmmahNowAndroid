package net.alummahnow.design.language

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import java.util.Locale
import net.alummahnow.design.R
import net.alummahnow.design.format.aunString

/**
 * The app language of every app: what "Match device" means, and Android's own per-app language.
 *
 * Left alone, Android matches an app's languages against the whole device list, so a phone set to French then Arabic
 * opened in Arabic, and a French phone showed English words with French dates. Here only the device's main language
 * counts ([resolve]), and [wrap] gives a screen its texts, direction, digits and dates in that one language. Nothing is
 * written to Android's per-app setting for "Match device": it stays empty, so the app keeps following the device.
 */
object AppLanguage {
    const val ENGLISH = "en"
    const val ARABIC = "ar"

    /** Android 13+ keeps a language per app: the in-app switch of the viewer, and the app's page in Android's settings. */
    val isSupported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    /** The one rule: the device's main language decides. Arabic (any region) is Arabic, anything else is English. */
    fun resolve(deviceLocales: List<Locale>): String = if (deviceLocales.firstOrNull()?.language == ARABIC) ARABIC else ENGLISH

    /** What "Match device" means on this device now, whatever language is picked for the app. */
    fun device(context: Context): String = resolve(deviceLocales(context))

    /** The language picked for this app, in the app or in Android's settings; null while it matches the device. */
    fun current(context: Context): String? = perAppLocale(context)?.let { resolve(listOf(it)) }

    /** Picks a language for this app; null goes back to matching the device. */
    fun set(context: Context, languageTag: String?) {
        if (!isSupported) return
        context.getSystemService(LocaleManager::class.java).applicationLocales =
            if (languageTag == null) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(languageTag)
    }

    /** The locale the app shows: the picked language, else the device's by [resolve]. A region (en-GB, ar-EG) is kept. */
    fun locale(context: Context): Locale {
        val locales = perAppLocale(context)?.let(::listOf) ?: deviceLocales(context)
        val language = resolve(locales)
        return locales.firstOrNull()?.takeIf { it.language == language } ?: Locale.forLanguageTag(language)
    }

    /**
     * [base] in [locale], for `attachBaseContext` and for text shown outside a screen. Only the locale and its direction
     * are overridden, so size, orientation and dark mode still follow the device while the screen is open.
     */
    fun wrap(base: Context, locale: Locale = locale(base)): Context {
        if (Locale.getDefault() != locale) Locale.setDefault(locale)
        if (base.resources.configuration.locales[0] == locale) return base
        return base.createConfigurationContext(Configuration().apply { setLocale(locale) })
    }

    private fun perAppLocale(context: Context): Locale? {
        if (!isSupported) return null
        return context.getSystemService(LocaleManager::class.java)?.applicationLocales?.takeUnless { it.isEmpty }?.get(0)
    }

    /** The device's own list. An app's resources and `Locale.getDefault()` hold it already matched to the app's languages. */
    private fun deviceLocales(context: Context): List<Locale> {
        val list = if (isSupported) context.getSystemService(LocaleManager::class.java)?.systemLocales else null
        val locales = list?.takeUnless { it.isEmpty } ?: Resources.getSystem().configuration.locales
        return List(locales.size()) { locales[it] }
    }
}

/** "Match device (English)" / «مطابقة الجهاز (الإنجليزية)»: the choice, with the language it means now. */
@Composable
fun matchDeviceLabel(deviceLanguage: String): String = aunString(
    R.string.aun_language_match_device,
    stringResource(if (deviceLanguage == AppLanguage.ARABIC) R.string.aun_language_arabic else R.string.aun_language_english)
)
