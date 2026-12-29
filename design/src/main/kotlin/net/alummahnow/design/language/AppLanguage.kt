package net.alummahnow.design.language

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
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

    /** Android 13+ keeps a language per app and is the one source: the app's page in its settings writes the same one. */
    private val systemKeepsIt: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    /** The one rule: the device's main language decides. Arabic (any region) is Arabic, anything else is English. */
    fun resolve(deviceLocales: List<Locale>): String = if (deviceLocales.firstOrNull()?.language == ARABIC) ARABIC else ENGLISH

    /** What "Match device" means on this device now, whatever language is picked for the app. */
    fun device(context: Context): String = resolve(deviceLocales(context))

    /** The language picked for this app, in the app or in Android's settings; null while it matches the device. */
    fun current(context: Context): String? = perAppLocale(context)?.let { resolve(listOf(it)) }

    /** Picks a language for this app; null goes back to matching the device. The open screen changes at once. */
    fun set(context: Context, languageTag: String?) {
        if (systemKeepsIt) {
            context.getSystemService(LocaleManager::class.java).applicationLocales =
                if (languageTag == null) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(languageTag)
            return
        }
        // Written before the screen is built again, and kept if the app is closed right after.
        keep(context, languageTag)
        context.activity()?.recreate()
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
        val kept = store(context).all[KEY] as? String
        if (!systemKeepsIt) return kept?.let(Locale::forLanguageTag)
        if (kept != null) {
            // Picked before the device was updated to Android 13: from now on Android keeps it.
            keep(context, null)
            set(context, kept)
            return Locale.forLanguageTag(kept)
        }
        return context.getSystemService(LocaleManager::class.java)?.applicationLocales?.takeUnless { it.isEmpty }?.get(0)
    }

    private fun store(context: Context) = context.getSharedPreferences("aun_language", Context.MODE_PRIVATE)

    private fun keep(context: Context, languageTag: String?) {
        store(context).edit().apply { if (languageTag == null) remove(KEY) else putString(KEY, languageTag) }.commit()
    }

    private tailrec fun Context.activity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.activity()
        else -> null
    }

    private const val KEY = "language"

    /** The device's own list. An app's resources and `Locale.getDefault()` hold it already matched to the app's languages. */
    private fun deviceLocales(context: Context): List<Locale> {
        val list = if (systemKeepsIt) context.getSystemService(LocaleManager::class.java)?.systemLocales else null
        val locales = list?.takeUnless { it.isEmpty } ?: Resources.getSystem().configuration.locales
        return List(locales.size()) { locales[it] }
    }
}

/** The other language of the app's two, for a switch between them. */
fun otherLanguage(shown: Locale): String = if (shown.language == AppLanguage.ARABIC) AppLanguage.ENGLISH else AppLanguage.ARABIC

/** A language in its own script, so that either speaker can find theirs. */
fun ownName(language: String): String = if (language == AppLanguage.ARABIC) "العربية" else "English"

/** What is chosen now, as the choices say it: "Match device (English)", "English" or "العربية". */
@Composable
fun languageChoiceLabel(
    choice: String? = AppLanguage.current(LocalContext.current),
    deviceLanguage: String = AppLanguage.device(LocalContext.current)
): String = choice?.let(::ownName) ?: matchDeviceLabel(deviceLanguage)

/** "Match device (English)" / «مطابقة الجهاز (الإنجليزية)»: the choice, with the language it means now. */
@Composable
fun matchDeviceLabel(deviceLanguage: String): String = aunString(
    R.string.aun_language_match_device,
    stringResource(if (deviceLanguage == AppLanguage.ARABIC) R.string.aun_language_arabic else R.string.aun_language_english)
)
