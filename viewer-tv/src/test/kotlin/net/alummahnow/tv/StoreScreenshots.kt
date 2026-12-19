package net.alummahnow.tv

import android.provider.Settings
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.design.theme.ThemeMode
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * TV store screenshots (1920×1080, en + ar) of every screen the TV app has today: its home screen, Settings (with
 * the Diagnostics & crash reports switch) and the support links with their QR code. Reached as a person does, with
 * the remote's select key on the focused action.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class StoreScreenshots {
    @get:Rule val compose = createComposeRule()

    @Before fun enabled() = StoreShots.assumeEnabled()

    @Test fun homeEn() = shoot("01-home-dark", StoreLocale.EN, Screen.Home)

    @Test fun homeAr() = shoot("01-home-dark", StoreLocale.AR, Screen.Home)

    @Test fun settingsEn() = shoot("02-settings-dark", StoreLocale.EN, Screen.Settings)

    @Test fun settingsAr() = shoot("02-settings-dark", StoreLocale.AR, Screen.Settings)

    @Test fun supportEn() = shoot("03-support-dark", StoreLocale.EN, Screen.Support)

    @Test fun supportAr() = shoot("03-support-dark", StoreLocale.AR, Screen.Support)

    private enum class Screen { Home, Settings, Support }

    private fun shoot(name: String, locale: StoreLocale, screen: Screen) {
        RuntimeEnvironment.setQualifiers("${locale.qualifier}-${StoreDevice.TV.qualifiers}")
        val app = RuntimeEnvironment.getApplication()
        Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        compose.setContent { TvApp(mode = ThemeMode.DARK, telemetryEnabled = false, onToggleTelemetry = {}) }
        if (screen != Screen.Home) {
            compose.onNodeWithText(app.getString(R.string.settings)).assertIsFocused().performClick()
        }
        if (screen == Screen.Support) {
            compose.onNodeWithText(app.getString(R.string.support_links)).assertIsFocused().performClick()
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(
            StoreShots.file(name, locale, StoreDevice.TV),
            roborazziOptions = RoborazziOptions(taskType = RoborazziTaskType.Record)
        )
    }
}
