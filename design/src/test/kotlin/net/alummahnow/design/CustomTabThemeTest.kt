package net.alummahnow.design

import androidx.browser.customtabs.CustomTabsIntent
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.design.theme.customTab
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class CustomTabThemeTest {
    private fun scheme(mode: ThemeMode?) = customTab(mode).intent.getIntExtra(CustomTabsIntent.EXTRA_COLOR_SCHEME, -1)

    @Test fun `the browser tab is light or dark as the app is`() {
        assertEquals(CustomTabsIntent.COLOR_SCHEME_DARK, scheme(ThemeMode.DARK))
        assertEquals(CustomTabsIntent.COLOR_SCHEME_LIGHT, scheme(ThemeMode.LIGHT))
        assertEquals(CustomTabsIntent.COLOR_SCHEME_SYSTEM, scheme(null))
    }
}
