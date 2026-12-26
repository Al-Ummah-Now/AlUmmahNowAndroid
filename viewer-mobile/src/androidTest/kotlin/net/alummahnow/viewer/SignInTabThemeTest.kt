package net.alummahnow.viewer

import android.app.Activity
import android.app.Instrumentation.ActivityMonitor
import android.app.Instrumentation.ActivityResult
import android.content.Intent
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import net.alummahnow.design.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The sign-in page follows the browser tab's light or dark mode, so the tab is asked for in the app's own. */
@RunWith(AndroidJUnit4::class)
class SignInTabThemeTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    /** Takes what is sent to the browser: no browser opens. */
    private class Browser : ActivityMonitor() {
        val asked = mutableListOf<Intent>()

        override fun onStartActivity(intent: Intent): ActivityResult? {
            if (intent.action != Intent.ACTION_VIEW) return null
            asked += intent
            return ActivityResult(Activity.RESULT_CANCELED, null)
        }
    }

    @Test
    fun theTabIsLightOrDarkAsTheAppIs() {
        val activity = compose.activity
        val prefs = (activity.application as AunViewerApp).container.displayPrefs
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val browser = Browser()
        instrumentation.addMonitor(browser)
        try {
            for (mode in listOf(ThemeMode.DARK, ThemeMode.LIGHT)) {
                runBlocking { prefs.setTheme(mode) }
                compose.runOnUiThread { assertTrue(activity.openInCustomTab("${BuildConfig.WEB_BASE_URL}/en")) }
            }
        } finally {
            instrumentation.removeMonitor(browser)
        }
        assertEquals(
            listOf(CustomTabsIntent.COLOR_SCHEME_DARK, CustomTabsIntent.COLOR_SCHEME_LIGHT),
            browser.asked.map { it.getIntExtra(CustomTabsIntent.EXTRA_COLOR_SCHEME, -1) }
        )
    }
}
