package net.alummahnow.design

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import android.view.View
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.Locale
import net.alummahnow.design.language.AppLanguage
import net.alummahnow.design.language.matchDeviceLabel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** "Match device": the device's main language decides, whatever else is in its list. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS", shadows = [FakeLocaleManager::class])
class AppLanguageTest {
    @get:Rule val compose = createComposeRule()

    private val context get() = RuntimeEnvironment.getApplication()
    private val startLocale = Locale.getDefault()

    @After fun reset() {
        FakeLocaleManager.system = LocaleList.getEmptyLocaleList()
        FakeLocaleManager.app = LocaleList.getEmptyLocaleList()
        Locale.setDefault(startLocale)
    }

    private fun device(tags: String) {
        FakeLocaleManager.system = LocaleList.forLanguageTags(tags)
    }

    @Test fun `the rule`() {
        val table = listOf(
            "en" to "en",
            "en-GB" to "en",
            "ar" to "ar",
            "ar-EG" to "ar",
            "fr" to "en",
            "fr,ar" to "en",
            "ar,fr" to "ar",
            "en-US,ar" to "en",
            "ur" to "en",
            "fa" to "en",
            "" to "en"
        )
        table.forEach { (device, want) ->
            val locales = device.split(',').filter { it.isNotEmpty() }.map(Locale::forLanguageTag)
            assertEquals("device: '$device'", want, AppLanguage.resolve(locales))
        }
    }

    @Test fun `French then Arabic shows English, left to right, with English dates`() {
        device("fr-FR,ar-EG")
        // What Android hands the app: Arabic, the first language in the list that the app has.
        val matched = context.createConfigurationContext(Configuration().apply { setLocale(Locale.forLanguageTag("ar-EG")) })
        assertEquals("لا توجد مشاهدات", matched.getString(R.string.aun_views_none))

        val shown = AppLanguage.wrap(matched)
        assertEquals("No views", shown.getString(R.string.aun_views_none))
        assertEquals(Locale.ENGLISH, shown.resources.configuration.locales[0])
        assertEquals(View.LAYOUT_DIRECTION_LTR, shown.resources.configuration.layoutDirection)
        assertEquals("the language told to the server", Locale.ENGLISH, Locale.getDefault())
        assertNull("still matches the device", AppLanguage.current(shown))
        assertTrue("nothing is written to Android's setting", FakeLocaleManager.app.isEmpty)
    }

    @Test fun `the device's region is kept`() {
        device("ar-EG,en-GB")
        val shown = AppLanguage.wrap(context)
        assertEquals(Locale.forLanguageTag("ar-EG"), shown.resources.configuration.locales[0])
        assertEquals(View.LAYOUT_DIRECTION_RTL, shown.resources.configuration.layoutDirection)
        device("en-GB,ar")
        assertEquals(Locale.forLanguageTag("en-GB"), AppLanguage.locale(context))
    }

    @Test fun `only the locale is overridden, so the size and dark mode still follow the device`() {
        device("ar")
        RuntimeEnvironment.setQualifiers("+w411dp-h891dp-port-notnight")
        val shown = AppLanguage.wrap(context)
        val config = shown.resources.configuration
        assertEquals(context.resources.configuration.screenWidthDp, config.screenWidthDp)
        assertEquals(context.resources.configuration.fontScale, config.fontScale)
        assertEquals(context.resources.configuration.uiMode, config.uiMode)
        assertEquals(context.resources.configuration.densityDpi, config.densityDpi)
    }

    @Test fun `a picked language wins, in the app or in Android's settings, and Match device forgets it`() {
        device("en-US")
        AppLanguage.set(context, "ar")
        assertEquals("ar", AppLanguage.current(context))
        assertEquals("ar", AppLanguage.wrap(context).resources.configuration.locales[0].language)
        assertEquals("the label still tells the device's language", "en", AppLanguage.device(context))

        // Android's own per-app page writes the same list.
        FakeLocaleManager.app = LocaleList.forLanguageTags("en")
        assertEquals("en", AppLanguage.current(context))

        AppLanguage.set(context, null)
        assertNull(AppLanguage.current(context))
        device("ar-SA")
        assertEquals("it follows a change of the device's language", "ar", AppLanguage.locale(context).language)
    }

    /** Before Android 13 there is no per-app language: the device's list comes from the system's resources. */
    @Test
    @Config(sdk = [30])
    fun `the rule holds on older Android`() {
        RuntimeEnvironment.setQualifiers("fr-rFR")
        assertNull(AppLanguage.current(context))
        assertEquals("en", AppLanguage.device(context))
        assertEquals(Locale.ENGLISH, AppLanguage.wrap(context).resources.configuration.locales[0])
        RuntimeEnvironment.setQualifiers("ar-rEG")
        assertEquals("ar", AppLanguage.device(context))
    }

    /** Below Android 13 the app keeps the pick itself: an activity started later, or after a restart, reads the same file. */
    @Test
    @Config(sdk = [26, 30, 32])
    fun `a pick is kept on Android 8 to 12, and Match device forgets it`() {
        RuntimeEnvironment.setQualifiers("en-rUS")
        AppLanguage.set(context, "ar")
        assertEquals("ar", AppLanguage.current(context))
        assertEquals("the label still tells the device's language", "en", AppLanguage.device(context))
        val shown = AppLanguage.wrap(context).resources.configuration
        assertEquals("ar", shown.locales[0].language)
        assertEquals(View.LAYOUT_DIRECTION_RTL, shown.layoutDirection)
        assertEquals("ar", Locale.getDefault().language)

        AppLanguage.set(context, null)
        assertNull(AppLanguage.current(context))
        assertEquals("en", AppLanguage.wrap(context).resources.configuration.locales[0].language)
    }

    @Test fun `a pick from before an update to Android 13 moves to Android's own setting, once`() {
        device("en-US")
        context.getSharedPreferences("aun_language", Context.MODE_PRIVATE).edit().putString("language", "ar").commit()
        assertEquals("ar", AppLanguage.locale(context).language)
        assertEquals("ar", FakeLocaleManager.app.toLanguageTags())
        // Cleared later on the app's page in Android's settings: the old pick does not come back.
        FakeLocaleManager.app = LocaleList.getEmptyLocaleList()
        assertNull(AppLanguage.current(context))
    }

    @Test fun `the choice names the language it means now`() {
        assertEquals(listOf("Match device (English)", "Match device (Arabic)"), labels("en-ldltr"))
    }

    @Test fun `the choice names the language in Arabic`() {
        assertEquals(listOf("مطابقة الجهاز (الإنجليزية)", "مطابقة الجهاز (العربية)"), labels("ar-ldrtl"))
    }

    private fun labels(qualifiers: String): List<String> {
        RuntimeEnvironment.setQualifiers(qualifiers)
        val out = mutableListOf<String>()
        compose.setContent { listOf("en", "ar").forEach { out += matchDeviceLabel(it) } }
        compose.waitForIdle()
        return out
    }
}

/** Android's per-app language service, which Robolectric does not have. */
@Implements(LocaleManager::class, minSdk = 33)
class FakeLocaleManager {
    @Implementation fun getApplicationLocales(): LocaleList = app

    @Implementation fun setApplicationLocales(locales: LocaleList) {
        app = locales
    }

    @Implementation fun getSystemLocales(): LocaleList = system

    companion object {
        var app: LocaleList = LocaleList.getEmptyLocaleList()
        var system: LocaleList = LocaleList.getEmptyLocaleList()
    }
}
