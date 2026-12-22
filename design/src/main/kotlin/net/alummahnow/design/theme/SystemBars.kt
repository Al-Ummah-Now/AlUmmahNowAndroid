package net.alummahnow.design.theme

import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

// The scrims `enableEdgeToEdge` itself puts behind three-button navigation.
private val LightScrim = Color(red = 0xFF, green = 0xFF, blue = 0xFF, alpha = 0xE6).toArgb()
private val DarkScrim = Color(red = 0x1B, green = 0x1B, blue = 0x1B, alpha = 0x80).toArgb()
private val Clear = Color.Transparent.toArgb()

/**
 * Draws the phone's status and navigation bars for the theme on screen: light icons on Night, dark ones on Parchment.
 * `enableEdgeToEdge()` alone goes by the device's own dark setting, so a theme picked in the app left black icons on
 * the dark header. Call it once, inside the activity's `AunTheme`.
 */
@Composable
fun SystemBarsFollowTheme() {
    val activity = LocalActivity.current as? ComponentActivity ?: return
    val dark = LocalFanous.current.dark
    LaunchedEffect(activity, dark) {
        activity.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Clear, Clear) { dark },
            navigationBarStyle = SystemBarStyle.auto(LightScrim, DarkScrim) { dark }
        )
    }
}
