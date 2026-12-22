package net.alummahnow.admin

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.Locale
import net.alummahnow.admin.push.PushState
import net.alummahnow.admin.ui.SettingsContent
import net.alummahnow.design.theme.AunTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The Admin app matches the device until a language is picked, and a pick from before "Match device" stays. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class AdminLocaleTest {
    @get:Rule val compose = createComposeRule()

    private val context get() = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val startLocale = Locale.getDefault()

    @After fun reset() = Locale.setDefault(startLocale)

    private fun shown() = AdminLocale.wrap(context).resources.configuration.locales[0].language

    @Test fun `it matches the device until a language is picked`() {
        val prefs = AdminPrefs(context)
        assertNull(AdminLocale.choice(context, prefs))
        listOf("ar-rEG" to "ar", "fr-rFR" to "en", "en-rGB" to "en").forEach { (device, want) ->
            RuntimeEnvironment.setQualifiers(device)
            assertEquals(device, want, shown())
        }
    }

    @Test fun `a picked language stays, and Match device follows the device again`() {
        RuntimeEnvironment.setQualifiers("ar-rEG")
        val prefs = AdminPrefs(context)
        AdminLocale.choose(context, prefs, "en")
        assertEquals("en", AdminPrefs(context).language)
        assertEquals("en", shown())
        AdminLocale.choose(context, prefs, null)
        assertNull(AdminPrefs(context).language)
        assertEquals("ar", shown())
    }

    @Test fun `Settings offers the three choices`() {
        RuntimeEnvironment.setQualifiers("en-ldltr")
        var language by mutableStateOf<String?>(null)
        compose.setContent {
            AunTheme {
                SettingsContent(
                    name = null,
                    dark = true,
                    language = language,
                    deviceLanguage = "en",
                    push = PushState.ON,
                    onDark = {},
                    onLanguage = { language = it },
                    onSignOut = {}
                )
            }
        }
        compose.onNodeWithText("Match device (English)").assertExists()
        compose.onNodeWithTag("lang-device").assertIsSelected()
        listOf("lang-ar", "lang-en", "lang-device").forEach {
            compose.onNodeWithTag(it).performScrollTo().performClick().assertIsSelected()
        }
    }
}
