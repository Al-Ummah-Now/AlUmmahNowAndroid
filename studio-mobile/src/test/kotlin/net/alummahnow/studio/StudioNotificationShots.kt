package net.alummahnow.studio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class StudioNotificationShots {
    private val identity = StudioChannel("c1", "Al Ummah Now", mapOf("ar" to "الأمة الآن"), isMain = true)

    private fun frames(locale: StoreLocale, mode: ThemeMode) {
        val devices = mapOf(
            "phone" to StoreDevice.PHONE.qualifiers,
            "foldable" to "w720dp-h800dp-port-xhdpi",
            "tablet" to StoreDevice.TABLET_10.qualifiers
        )
        devices.forEach { (device, qualifiers) ->
            RuntimeEnvironment.setQualifiers("${locale.qualifier}-$qualifiers")
            val name = "notifications_${device}_${locale.name.lowercase()}_${mode.name.lowercase()}"
            captureRoboImage("src/test/screenshots/$name.png") {
                AunTheme(mode = mode) {
                    val wide = LocalConfiguration.current.screenWidthDp.dp >= RAIL_BREAKPOINT
                    Scaffold(topBar = {
                        StudioTopBar(
                            title = stringResource(StudioTab.CONTENT.label),
                            identity = identity.takeUnless { wide },
                            railAligned = wide,
                            onAccount = {},
                            notificationBadgeCount = 7
                        )
                    }) { padding ->
                        StudioHome(
                            listOf(StudioTab.DASHBOARD, StudioTab.CONTENT, StudioTab.ANALYTICS),
                            StudioTab.CONTENT,
                            onSelect = {},
                            modifier = Modifier.padding(padding),
                            railHeader = { IdentityButton(identity, onClick = {}) }
                        ) { Box(Modifier.fillMaxSize()) }
                    }
                }
            }
        }
    }

    @Test fun englishLight() = frames(StoreLocale.EN, ThemeMode.LIGHT)

    @Test fun englishDark() = frames(StoreLocale.EN, ThemeMode.DARK)

    @Test fun arabicLight() = frames(StoreLocale.AR, ThemeMode.LIGHT)

    @Test fun arabicDark() = frames(StoreLocale.AR, ThemeMode.DARK)
}
