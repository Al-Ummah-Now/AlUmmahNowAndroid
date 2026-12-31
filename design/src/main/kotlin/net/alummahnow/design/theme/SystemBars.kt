package net.alummahnow.design.theme

import android.content.res.Configuration
import android.content.res.Resources
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import net.alummahnow.design.R

// The scrims `enableEdgeToEdge` itself puts behind three-button navigation.
private val LightScrim = Color(red = 0xFF, green = 0xFF, blue = 0xFF, alpha = 0xE6).toArgb()
private val DarkScrim = Color(red = 0x1B, green = 0x1B, blue = 0x1B, alpha = 0x80).toArgb()
private val Clear = Color.Transparent.toArgb()

/** How many always-dark headers stand behind the status bar now. */
private val LocalDarkHeaders = staticCompositionLocalOf<MutableIntState?> { null }

/** What stands behind one window's bars: dark or light, or null (the device's own setting) until its theme is known. */
private class BarsBackground {
    var statusDark: Boolean? = null
    var navigationDark: Boolean? = null

    val statusStyle = SystemBarStyle.auto(Clear, Clear) { statusDark ?: it.isNight() }
    val navigationStyle = SystemBarStyle.auto(LightScrim, DarkScrim) { navigationDark ?: it.isNight() }

    private fun Resources.isNight() =
        configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
}

private val ComponentActivity.barsBackground: BarsBackground
    get() = with(window.decorView) {
        getTag(R.id.aun_bars_background) as? BarsBackground ?: BarsBackground().also { setTag(R.id.aun_bars_background, it) }
    }

/**
 * Draws the app behind the system bars, for `onCreate`. Use it instead of `enableEdgeToEdge()`: that one keeps the styles
 * of its first call and puts them back at every configuration change (turning, folding, coming back from
 * picture-in-picture), whatever later calls asked for. These styles read the theme on screen each time.
 */
fun ComponentActivity.enableThemedEdgeToEdge() = with(barsBackground) { enableEdgeToEdge(statusStyle, navigationStyle) }

/**
 * Draws the phone's status and navigation bars for the theme on screen: light icons on Night, dark ones on Parchment.
 * The device's own dark setting does not count, or a theme picked in the app would leave black icons on the dark header.
 * Behind a header that is dark in both modes ([DarkHeaderBehindStatusBar]) the status bar's icons stay light. Call it
 * once, around the window's content, inside the activity's `AunTheme`, after [enableThemedEdgeToEdge].
 */
@Composable
fun SystemBarsFollowTheme(content: @Composable () -> Unit = {}) {
    val headers = remember { mutableIntStateOf(0) }
    val activity = LocalActivity.current as? ComponentActivity
    val dark = LocalFanous.current.dark
    val darkTop = dark || headers.intValue > 0
    if (activity != null) {
        LaunchedEffect(activity, dark, darkTop) {
            activity.barsBackground.apply {
                statusDark = darkTop
                navigationDark = dark
            }
            activity.enableThemedEdgeToEdge()
        }
    }
    CompositionLocalProvider(LocalDarkHeaders provides headers, content = content)
}

/** Says that what stands behind the status bar is dark in both modes (a header, the Shorts player), while it is on screen. */
@Composable
fun DarkHeaderBehindStatusBar() {
    val headers = LocalDarkHeaders.current ?: return
    DisposableEffect(headers) {
        headers.intValue++
        onDispose { headers.intValue-- }
    }
}

/**
 * Call it in the content of a sheet that opens over a header dark in both modes. A sheet is a window of its own, and
 * its bar icons go by the sheet's colour: dark ones over the dark header behind it. They stay light here, until the
 * sheet itself is pulled up under the status bar. On a wide screen the header still shows on both sides of the sheet,
 * where the icons are, so they stay light there.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SheetStatusBarFollowsHeader(sheet: SheetState) {
    val view = LocalView.current
    val window = (view.parent as? DialogWindowProvider)?.window ?: return
    val headers = LocalDarkHeaders.current ?: return
    val dark = LocalFanous.current.dark
    val density = LocalDensity.current
    val statusBar = WindowInsets.statusBars.getTop(density)
    val fullWidth = LocalWindowInfo.current.containerSize.width <= with(density) { BottomSheetDefaults.SheetMaxWidth.toPx() }
    LaunchedEffect(window, headers, dark, statusBar, fullWidth) {
        val bars = WindowCompat.getInsetsController(window, view)
        snapshotFlow {
            // No offset before the first layout: the sheet is still below the screen.
            val top = runCatching { sheet.requireOffset() }.getOrDefault(Float.MAX_VALUE)
            !dark && (headers.intValue == 0 || fullWidth && sheetIsUnderStatusBar(top, statusBar))
        }.collect { bars.isAppearanceLightStatusBars = it }
    }
}

/** Whether a sheet whose top is at [sheetTop] stands behind most of a status bar [statusBar] pixels tall. */
internal fun sheetIsUnderStatusBar(sheetTop: Float, statusBar: Int): Boolean = sheetTop < statusBar / 2f
