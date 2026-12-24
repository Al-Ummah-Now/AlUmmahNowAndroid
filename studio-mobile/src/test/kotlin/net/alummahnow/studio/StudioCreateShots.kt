package net.alummahnow.studio

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.core.bridge.studio.LiveStreamStatus
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.StudioLiveStream
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.design.format.LocalNowMs
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.studio.create.CreateActions
import net.alummahnow.feature.studio.create.CreateScreen
import net.alummahnow.feature.studio.create.LiveStreamsState
import net.alummahnow.feature.studio.live.LiveSessionState
import net.alummahnow.feature.studio.live.LiveStep
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Studio › Create in Studio's own frame, and the banner of a stream that is on. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class StudioCreateShots {
    private val channel = StudioChannel("c1", "Noor Studio", mapOf("ar" to "استوديو نور"), handle = "noorstudio", isMain = true)
    private val zone = java.util.TimeZone.getDefault()

    @Before fun fixTime() = java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"))

    @After fun resetTime() = java.util.TimeZone.setDefault(zone)

    private fun streams(isArabic: Boolean) = listOf(
        StudioLiveStream(
            "s1",
            if (isArabic) "خطبة الجمعة" else "Friday khutbah",
            LiveStreamStatus.SCHEDULED,
            scheduledStartAt = "2026-12-25T13:00:00Z"
        ),
        StudioLiveStream(
            "s2",
            if (isArabic) "أذكار المساء" else "Evening adhkar",
            LiveStreamStatus.ENDED,
            endedAt = "2026-12-18T18:00:00Z",
            views = 1_240
        )
    )

    @Composable
    private fun Frame(state: LiveStreamsState, live: LiveSessionState?, tab: StudioTab) {
        val wide = LocalConfiguration.current.screenWidthDp.dp >= RAIL_BREAKPOINT
        Scaffold(topBar = { StudioTopBar(stringResource(tab.label), channel, railAligned = wide, onAccount = {}) }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                live?.let { StudioLiveBanner(it) {} }
                StudioHome(
                    studioTabs(UserFeatures(setOf(UserFeatures.UPLOAD, UserFeatures.LIVE)), analyticsVisible = true, canGoLive = true),
                    tab,
                    onSelect = {},
                    modifier = Modifier.weight(1f)
                ) { CreateScreen(state, CreateActions(onUpload = {})) }
            }
        }
    }

    private fun shoot(
        name: String,
        mode: ThemeMode = ThemeMode.DARK,
        live: LiveSessionState? = null,
        state: (isArabic: Boolean) -> LiveStreamsState = { LiveStreamsState.Content(streams(it)) }
    ) {
        for (lang in listOf(StoreLocale.EN, StoreLocale.AR)) {
            for (device in listOf(StoreDevice.PHONE, StoreDevice.TABLET_10)) {
                RuntimeEnvironment.setQualifiers("${lang.qualifier}-${device.qualifiers}")
                val size = if (device == StoreDevice.PHONE) "phone" else "tablet"
                val language = lang.name.lowercase()
                captureRoboImage("src/test/screenshots/live_${name}_${language}_${mode.name.lowercase()}_$size.png") {
                    AunTheme(mode = mode) {
                        CompositionLocalProvider(
                            LocalNowMs provides {
                                NOW
                            }
                        ) { Frame(state(lang == StoreLocale.AR), live, StudioTab.CREATE) }
                    }
                }
            }
        }
    }

    @Test fun create() = shoot("create")

    @Test fun createLight() = shoot("create", ThemeMode.LIGHT)

    @Test fun createEmpty() = shoot("create_empty") { LiveStreamsState.Content(emptyList()) }

    @Test fun createFailed() = shoot("create_failed") { LiveStreamsState.Failed }

    @Test fun banner() = shoot("banner", live = LiveSessionState(step = LiveStep.ON_AIR))

    @Test fun bannerNeedsCreator() = shoot("banner_attention", live = LiveSessionState(step = LiveStep.STOPPED))

    private companion object {
        const val NOW = 1_798_000_000_000L
    }
}
