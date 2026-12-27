package net.alummahnow.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.viewer.YourChannels
import net.alummahnow.feature.viewer.discovery.PublicChannelScreen
import net.alummahnow.viewer.ChannelLiveFixture
import net.alummahnow.viewer.ChannelLiveFixture.Scene
import net.alummahnow.viewer.WithFixtureImages
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class TvChannelLiveFramesTest {
    @get:Rule val compose = createComposeRule()

    @Test fun englishLight() = shoot(StoreLocale.EN, ThemeMode.LIGHT)

    @Test fun englishDark() = shoot(StoreLocale.EN, ThemeMode.DARK)

    @Test fun arabicLight() = shoot(StoreLocale.AR, ThemeMode.LIGHT)

    @Test fun arabicDark() = shoot(StoreLocale.AR, ThemeMode.DARK)

    private var fixture by mutableStateOf<ChannelLiveFixture?>(null)

    private fun shoot(locale: StoreLocale, mode: ThemeMode) {
        RuntimeEnvironment.setQualifiers("${locale.qualifier}-${StoreDevice.TV.qualifiers}")
        val arabic = locale == StoreLocale.AR
        compose.setContent {
            AunTheme(mode = mode) {
                WithFixtureImages {
                    val shown = fixture
                    if (shown == null) {
                        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                            YourChannels(ChannelLiveFixture.channels(arabic), onOpen = {})
                        }
                    } else {
                        key(shown) {
                            PublicChannelScreen(shown.catalog, "channel", byHandle = false, onOpen = { _, _ -> }, live = shown.live)
                        }
                    }
                }
            }
        }
        capture("your_channels", if (arabic) "نور للتلاوة" else "Noor Recitations", locale, mode)
        for (scene in Scene.entries) {
            fixture = ChannelLiveFixture(arabic, scene)
            val text = when (scene) {
                Scene.UPCOMING -> if (arabic) "خطبة الجمعة" else "Friday sermon"
                Scene.NO_LIVE -> if (arabic) "تلاوة سورة الكهف" else "Surat Al-Kahf recitation"
                else -> fixture!!.onAir.title
            }
            capture("channel_${scene.name.lowercase()}", text, locale, mode)
        }
    }

    private fun capture(name: String, text: String, locale: StoreLocale, mode: ThemeMode) {
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/tv_${name}_${locale.name.lowercase()}_${mode.name.lowercase()}.png")
    }
}
