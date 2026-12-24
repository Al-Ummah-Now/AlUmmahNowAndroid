package net.alummahnow.design.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember

/**
 * The theme of a whole window: the person's Light or Dark from its first frame, the site theme, and system bars to match.
 * The first start stores the device's mode; from then on the device's own setting changes nothing here.
 */
@Composable
fun AppTheme(prefs: DisplayPrefsStore, siteTheme: SiteThemeStore?, content: @Composable () -> Unit) {
    val first = remember(prefs) { prefs.themeNow() }
    val mode by prefs.theme.collectAsState(initial = first)
    val deviceDark = isSystemInDarkTheme()
    LaunchedEffect(prefs) { prefs.adoptDeviceMode(deviceDark) }
    AunTheme(mode = mode, site = rememberSiteTheme(siteTheme)) {
        SystemBarsFollowTheme()
        content()
    }
}
