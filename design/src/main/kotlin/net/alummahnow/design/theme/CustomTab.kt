package net.alummahnow.design.theme

import androidx.browser.customtabs.CustomTabsIntent

/**
 * A browser tab that is light or dark as the app is, whatever the phone's setting: its bar, and a page that follows the
 * browser (the sign-in page). A null [mode] matches the device.
 */
fun customTab(mode: ThemeMode?): CustomTabsIntent = CustomTabsIntent.Builder().setShowTitle(true).setColorScheme(
    when (mode) {
        ThemeMode.DARK -> CustomTabsIntent.COLOR_SCHEME_DARK
        ThemeMode.LIGHT -> CustomTabsIntent.COLOR_SCHEME_LIGHT
        null -> CustomTabsIntent.COLOR_SCHEME_SYSTEM
    }
).build()
