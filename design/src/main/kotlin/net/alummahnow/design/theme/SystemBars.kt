package net.alummahnow.design.theme

import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

// The scrims `enableEdgeToEdge` itself puts behind three-button navigation.
private val LightScrim = Color(red = 0xFF, green = 0xFF, blue = 0xFF, alpha = 0xE6).toArgb()
private val DarkScrim = Color(red = 0x1B, green = 0x1B, blue = 0x1B, alpha = 0x80).toArgb()
private val Clear = Color.Transparent.toArgb()

/** How many always-dark headers stand behind the status bar now. */
private val LocalDarkHeaders = staticCompositionLocalOf<MutableIntState?> { null }

/**
 * Draws the phone's status and navigation bars for the theme on screen: light icons on Night, dark ones on Parchment.
 * `enableEdgeToEdge()` alone goes by the device's own dark setting, so a theme picked in the app left black icons on
 * the dark header. Behind a header that is dark in both modes ([DarkHeaderBehindStatusBar]) the status bar's icons stay
 * light. Call it once, around the window's content, inside the activity's `AunTheme`.
 */
@Composable
fun SystemBarsFollowTheme(content: @Composable () -> Unit = {}) {
    val headers = remember { mutableIntStateOf(0) }
    val activity = LocalActivity.current as? ComponentActivity
    val dark = LocalFanous.current.dark
    val darkTop = dark || headers.intValue > 0
    if (activity != null) {
        LaunchedEffect(activity, dark, darkTop) {
            activity.enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.auto(Clear, Clear) { darkTop },
                navigationBarStyle = SystemBarStyle.auto(LightScrim, DarkScrim) { dark }
            )
        }
    }
    CompositionLocalProvider(LocalDarkHeaders provides headers, content = content)
}

/** Says that a header that is dark in both modes stands behind the status bar, for as long as it is on screen. */
@Composable
internal fun DarkHeaderBehindStatusBar() {
    val headers = LocalDarkHeaders.current ?: return
    DisposableEffect(headers) {
        headers.intValue++
        onDispose { headers.intValue-- }
    }
}
