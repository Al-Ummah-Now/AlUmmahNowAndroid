package net.alummahnow.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Device sign-in on TV: the QR code, the link and the code to enter on a phone, in the TV app's frame. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class TvDeviceSignInFramesTest {
    @get:Rule val compose = createComposeRule()

    @Test fun englishLight() = capture(StoreLocale.EN, ThemeMode.LIGHT)

    @Test fun englishDark() = capture(StoreLocale.EN, ThemeMode.DARK)

    @Test fun arabicLight() = capture(StoreLocale.AR, ThemeMode.LIGHT)

    @Test fun arabicDark() = capture(StoreLocale.AR, ThemeMode.DARK)

    private fun capture(locale: StoreLocale, mode: ThemeMode) {
        RuntimeEnvironment.setQualifiers("${locale.qualifier}-${StoreDevice.TV.qualifiers}")
        val code = TvDeviceCode("KQTW-MRZD", ACTIVATE, "$ACTIVATE?user_code=KQTW-MRZD")
        compose.setContent {
            AunTheme(mode = mode) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.padding(horizontal = 48.dp, vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                        TvDeviceSignInContent(code, failed = false, onRetry = {}, onBack = {})
                    }
                }
            }
        }
        compose.onNodeWithText(code.code).assertExists()
        compose.onRoot().captureRoboImage(
            "src/test/screenshots/tv_device_sign_in_${locale.name.lowercase()}_${mode.name.lowercase()}.png"
        )
    }
}

private const val ACTIVATE = "https://auth.alummahnow.net/activate"
