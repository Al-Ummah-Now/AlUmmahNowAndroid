package net.alummahnow.feature.studio.widgets

import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.core.bridge.studio.widgets.WidgetPeriod
import net.alummahnow.core.bridge.studio.widgets.WidgetSession
import net.alummahnow.core.bridge.studio.widgets.WidgetSnapshot
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.studio.Lang
import net.alummahnow.feature.studio.R
import net.alummahnow.widgets.R as WidgetR
import net.alummahnow.widgets.WidgetPace
import net.alummahnow.widgets.WidgetShots
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetPagesTest {
    @get:Rule val compose = createComposeRule()

    private val done = mutableListOf<Any>()
    private val config = WidgetConfigActions({ done += "back" }, { done += "updates" }, { done += "studio" }, { done += it })

    private fun text(id: Int) = ApplicationProvider.getApplicationContext<Context>().getString(id)

    @Composable
    private fun Page(onAdd: ((WidgetKind) -> Unit)? = { done += it }) {
        val context = LocalContext.current
        WidgetsScreen(
            pace = WidgetPace.HOUR,
            placed = mapOf(WidgetKind.CHANNEL to 2, WidgetKind.SUBSCRIBERS to 1),
            sample = { kind, size ->
                val face = WidgetFaces(context.resources, WidgetFixture.NOW, WidgetFixture.ZONE).face(
                    kind,
                    kind.sizeFor(size.width, size.height),
                    WidgetChoice(),
                    WidgetSample.snapshot(context.resources, WidgetFixture.NOW, WidgetFixture.ZONE)
                )
                WidgetShots.views(context, face, size.width, size.height)
            },
            actions = WidgetsPageActions({ done += "back" }, onAdd, { done += it }, { done += "refresh" })
        )
    }

    @Test
    fun `one choice sets how often every widget updates`() {
        compose.setContent { AunTheme { Page() } }
        compose.onNodeWithTag("pace-HOUR").assertIsSelected()
        compose.onNodeWithText(text(R.string.studio_widget_pace_live_note)).assertIsDisplayed()
        compose.onNodeWithTag("pace-LIVE").performClick()
        compose.onNodeWithTag("widgets-update-now").performScrollTo().performClick()
        assertEquals(listOf<Any>(WidgetPace.LIVE, "refresh"), done)
    }

    @Test
    fun `a launcher that takes no widgets from apps gets words instead of a button`() {
        compose.setContent { AunTheme { Page(onAdd = null) } }
        compose.onNodeWithText(text(WidgetR.string.widget_add_by_hand)).assertIsDisplayed()
        compose.onNodeWithTag("add-CHANNEL").assertDoesNotExist()
    }

    @Test
    fun `a widget gets its own channel and period`() {
        compose.setContent {
            AunTheme { WidgetConfigScreen(WidgetKind.VIEWS, WidgetChoice(), WidgetFixture.two(), config) }
        }
        compose.onNodeWithTag("channel-open").assertIsSelected()
        compose.onNodeWithTag("channel-${WidgetFixture.JOURNEYS}").performClick()
        compose.onNodeWithTag("period-7").performScrollTo().performClick()
        compose.onNodeWithTag("widget-updates").performScrollTo().performClick()
        compose.onNodeWithTag("widget-save").performScrollTo().performClick()
        assertEquals(listOf("updates", WidgetChoice(WidgetFixture.JOURNEYS, WidgetPeriod.DAYS_7)), done)
    }

    @Test
    fun `a person with one channel is not asked for it`() {
        compose.setContent { AunTheme { WidgetConfigScreen(WidgetKind.VIEWS, WidgetChoice(), WidgetFixture.one(), config) } }
        compose.onNodeWithTag("channel-open").assertDoesNotExist()
        compose.onNodeWithTag("period-28").assertIsSelected()
    }

    @Test
    fun `channels whose analytics the person may not see are not offered`() {
        val two = WidgetFixture.two()
        val snapshot = two.copy(
            channels = two.channels!!.map {
                if (it.id ==
                    WidgetFixture.JOURNEYS
                ) {
                    it.copy(seesAnalytics = false)
                } else {
                    it
                }
            }
        )
        compose.setContent { AunTheme { WidgetConfigScreen(WidgetKind.VIEWS, WidgetChoice(), snapshot, config) } }
        compose.onNodeWithTag("channel-${WidgetFixture.MADINAH}").assertExists()
        compose.onNodeWithTag("channel-${WidgetFixture.JOURNEYS}").assertDoesNotExist()
    }

    @Test
    fun `signed out there is only the way into Studio`() {
        val out = WidgetSnapshot(session = WidgetSession.SIGNED_OUT)
        compose.setContent { AunTheme { WidgetConfigScreen(WidgetKind.LIVE, WidgetChoice(), out, config) } }
        compose.onNodeWithText(text(R.string.studio_widget_open_studio)).performClick()
        compose.onNodeWithTag("period-28").assertDoesNotExist()
        assertEquals(listOf<Any>("studio"), done)
    }

    private fun shoot(name: String, lang: Lang, dark: Boolean, size: String, content: @Composable () -> Unit) {
        RuntimeEnvironment.setQualifiers("${lang.qualifier}-$size-${if (dark) "night" else "notnight"}-xhdpi")
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        captureRoboImage("src/test/screenshots/widgets/${name}_${lang.name.lowercase()}_${if (dark) "dark" else "light"}.png") {
            AunTheme(mode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT, content = content)
        }
    }

    private fun everywhere(test: (Lang, Boolean) -> Unit) = Lang.entries.forEach { lang -> listOf(true, false).forEach { test(lang, it) } }

    @Test fun pagePhone() = everywhere { lang, dark -> shoot("page_phone", lang, dark, "w411dp-h2900dp-port") { Page() } }

    @Test fun pageTablet() = everywhere { lang, dark -> shoot("page_tablet", lang, dark, "w1280dp-h1500dp-port") { Page() } }

    @Test fun configPhone() = everywhere { lang, dark ->
        shoot("config_phone", lang, dark, "w411dp-h891dp-port") {
            WidgetConfigScreen(WidgetKind.VIEWS, WidgetChoice(WidgetFixture.JOURNEYS), WidgetFixture.two(), config)
        }
    }

    @Test fun configTablet() = Lang.entries.forEach { lang ->
        shoot("config_tablet", lang, true, "w1280dp-h800dp-land") {
            WidgetConfigScreen(WidgetKind.VIEWS, WidgetChoice(), WidgetFixture.two(), config)
        }
    }
}
