package net.alummahnow.tv

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The TV player's stock Media3 controls at 5:00 of 45:10: the time text in the UI language's digits. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class TvPlayerFramesTest {
    @get:Rule val compose = createComposeRule()

    @Test fun englishLight() = shoot(StoreLocale.EN, ThemeMode.LIGHT)

    @Test fun englishDark() = shoot(StoreLocale.EN, ThemeMode.DARK)

    @Test fun arabicLight() = shoot(StoreLocale.AR, ThemeMode.LIGHT)

    @Test fun arabicDark() = shoot(StoreLocale.AR, ThemeMode.DARK)

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun shoot(locale: StoreLocale, mode: ThemeMode) {
        RuntimeEnvironment.setQualifiers("${locale.qualifier}-${StoreDevice.TV.qualifiers}")
        val player = FixedPlayer(positionMs = 300_000, durationMs = 2_710_000)
        compose.setContent {
            AunTheme(mode = mode) {
                val uiLocale = currentLocale()
                AndroidView(
                    factory = { context ->
                        tvPlayerView(context, player, uiLocale).apply {
                            controllerShowTimeoutMs = 0
                            showController()
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/tv_player_${locale.name.lowercase()}_${mode.name.lowercase()}.png")
    }
}
