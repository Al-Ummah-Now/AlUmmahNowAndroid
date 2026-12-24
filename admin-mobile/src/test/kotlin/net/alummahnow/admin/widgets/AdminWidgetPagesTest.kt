package net.alummahnow.admin.widgets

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
import net.alummahnow.admin.widgets.WidgetFixture.Lang
import net.alummahnow.admin.widgets.WidgetFixture.everywhere
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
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
@Config(sdk = [35], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AdminWidgetPagesTest {
    @get:Rule val compose = createComposeRule()

    private val done = mutableListOf<Any>()

    private fun text(id: Int) = ApplicationProvider.getApplicationContext<Context>().getString(id)

    @Composable
    private fun Page(onAdd: ((AdminWidgetKind) -> Unit)? = { done += it }) {
        val context = LocalContext.current
        WidgetsPage(
            AdminWidgetsPage(
                pace = WidgetPace.HOUR,
                placed = mapOf(AdminWidgetKind.OVERVIEW to 2, AdminWidgetKind.USERS to 1),
                sample = { kind, size ->
                    val face = AdminWidgetFaces(context.resources, WidgetFixture.NOW, "", WidgetFixture.ZONE).face(
                        kind,
                        kind.sizeFor(size.width, size.height),
                        AdminWidgetChoice(),
                        AdminWidgetSample.snapshot(context.resources, WidgetFixture.NOW)
                    )
                    WidgetShots.views(context, face, size.width, size.height)
                },
                onAdd = onAdd,
                onPace = { done += it },
                onRefresh = { done += "refresh" }
            )
        )
    }

    @Test
    fun `one choice sets how often every widget updates`() {
        compose.setContent { AunTheme { Page() } }
        compose.onNodeWithTag("pace-hour").assertIsSelected()
        compose.onNodeWithTag("pace-live").performScrollTo().performClick()
        compose.onNodeWithTag("widgets-update-now").performScrollTo().performClick()
        assertEquals(listOf<Any>(WidgetPace.LIVE, "refresh"), done)
    }

    @Test
    @Config(qualifiers = "w411dp-h1600dp")
    fun `a launcher that takes no widgets from apps gets words instead of a button`() {
        compose.setContent { AunTheme { Page(onAdd = null) } }
        compose.onNodeWithText(text(WidgetR.string.widget_add_by_hand)).assertIsDisplayed()
        compose.onNodeWithTag("add-overview").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w411dp-h2200dp")
    fun `a widget is added from its own card`() {
        compose.setContent { AunTheme { Page() } }
        compose.onNodeWithTag("add-overview").performClick()
        assertEquals(listOf<Any>(AdminWidgetKind.OVERVIEW), done)
    }

    private fun config(kind: AdminWidgetKind) = compose.setContent {
        AunTheme { AdminWidgetConfigScreen(kind, AdminWidgetChoice(), onBack = { done += "back" }, onSave = { done += it }) }
    }

    @Test
    fun `a widget gets its own period`() {
        config(AdminWidgetKind.VIEWS)
        compose.onNodeWithTag("choice-30").assertIsSelected()
        compose.onNodeWithTag("choice-7").performClick()
        compose.onNodeWithTag("widget-save").performScrollTo().performClick()
        assertEquals(listOf<Any>(AdminWidgetChoice(days = 7)), done)
    }

    @Test
    fun `the overview gets its own numbers and no period`() {
        config(AdminWidgetKind.OVERVIEW)
        compose.onNodeWithTag("choice-30").assertDoesNotExist()
        compose.onNodeWithTag("choice-costs").performScrollTo().performClick()
        compose.onNodeWithTag("widget-save").performScrollTo().performClick()
        assertEquals(listOf<Any>(AdminWidgetChoice(preset = AdminWidgetPreset.COSTS)), done)
    }

    private fun shoot(name: String, lang: Lang, dark: Boolean, size: String, content: @Composable () -> Unit) {
        RuntimeEnvironment.setQualifiers("${lang.qualifier}-$size-${if (dark) "night" else "notnight"}-xhdpi")
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        captureRoboImage(WidgetFixture.name(name, lang, dark)) {
            AunTheme(mode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT) { androidx.compose.material3.Surface(content = content) }
        }
    }

    @Test fun pagePhone() = everywhere { lang, dark -> shoot("page_phone", lang, dark, "w411dp-h4900dp-port") { Page() } }

    @Test fun pageTablet() = everywhere { lang, dark -> shoot("page_tablet", lang, dark, "w1280dp-h2300dp-port") { Page() } }

    @Test fun configPhone() = everywhere { lang, dark ->
        shoot("config_overview_phone", lang, dark, "w411dp-h891dp-port") {
            AdminWidgetConfigScreen(AdminWidgetKind.OVERVIEW, AdminWidgetChoice(), {}, {})
        }
        shoot("config_period_phone", lang, dark, "w411dp-h891dp-port") {
            AdminWidgetConfigScreen(AdminWidgetKind.VISITS, AdminWidgetChoice(), {}, {})
        }
    }

    @Test fun configTablet() = Lang.entries.forEach { lang ->
        shoot("config_tablet", lang, true, "w1280dp-h800dp-land") {
            AdminWidgetConfigScreen(AdminWidgetKind.OVERVIEW, AdminWidgetChoice(), {}, {})
        }
    }
}
