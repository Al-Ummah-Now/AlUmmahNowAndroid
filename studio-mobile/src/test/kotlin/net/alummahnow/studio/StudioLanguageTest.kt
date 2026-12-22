package net.alummahnow.studio

import android.app.Application
import android.app.LocaleManager
import android.app.NotificationManager
import android.os.LocaleList
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.Locale
import net.alummahnow.feature.upload.UploadNotifications
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** Studio has no language setting: the device's main language decides, although Android would pick Arabic from its list. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "ar", application = Application::class, shadows = [FrenchThenArabic::class])
class StudioLanguageTest {
    private val startLocale = Locale.getDefault()

    @After fun reset() = Locale.setDefault(startLocale)

    @Test fun `a phone set to French then Arabic opens Studio in English`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).get()
        assertEquals("en", activity.resources.configuration.locales[0].language)
    }

    @Test fun `its upload notifications are in English too`() {
        val context = RuntimeEnvironment.getApplication()
        UploadNotifications.ensureChannel(context)
        val channel = context.getSystemService(NotificationManager::class.java).notificationChannels.single()
        assertEquals("Uploads", channel.name.toString())
    }
}

@Implements(LocaleManager::class)
class FrenchThenArabic {
    @Implementation fun getSystemLocales(): LocaleList = LocaleList.forLanguageTags("fr,ar")

    @Implementation fun getApplicationLocales(): LocaleList = LocaleList.getEmptyLocaleList()
}
