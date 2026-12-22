package net.alummahnow.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.core.bridge.model.Rail
import net.alummahnow.core.bridge.model.RailKind
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The Home top bar with every action a signed-in creator sees (search, upload, notifications, avatar): the app
 * name stays on one line beside the logo at 360dp and 411dp phones and on a fold, in both languages.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class HomeHeaderScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private fun home(lang: Lang) = @Composable {
        HomeScreen(
            HomeUiState.Content(listOf(Rail(RailKind.TRENDING, sampleVideos.inLang(lang)))),
            onVideoClick = {},
            onRetry = {},
            onOpenSettings = null,
            onOpenNotifications = {},
            onOpenSearch = {},
            onOpenUpload = {},
            accountControl = { Avatar() }
        )
    }

    @Composable
    private fun Avatar() {
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.tertiary),
            contentAlignment = Alignment.Center
        ) { Text("M", color = MaterialTheme.colorScheme.onTertiary) }
    }

    private fun header(lang: Lang, mode: ThemeMode, device: Device) = shoot("home_header", lang, mode, device, home(lang))

    @Test fun phone360EnLight() = header(Lang.EN, ThemeMode.LIGHT, Device.SMALL_PHONE)

    @Test fun phone360EnDark() = header(Lang.EN, ThemeMode.DARK, Device.SMALL_PHONE)

    @Test fun phone360ArLight() = header(Lang.AR, ThemeMode.LIGHT, Device.SMALL_PHONE)

    @Test fun phone360ArDark() = header(Lang.AR, ThemeMode.DARK, Device.SMALL_PHONE)

    @Test fun phone411EnLight() = header(Lang.EN, ThemeMode.LIGHT, Device.PHONE)

    @Test fun phone411EnDark() = header(Lang.EN, ThemeMode.DARK, Device.PHONE)

    @Test fun phone411ArLight() = header(Lang.AR, ThemeMode.LIGHT, Device.PHONE)

    @Test fun phone411ArDark() = header(Lang.AR, ThemeMode.DARK, Device.PHONE)

    @Test fun foldEnLight() = header(Lang.EN, ThemeMode.LIGHT, Device.FOLD)

    @Test fun foldEnDark() = header(Lang.EN, ThemeMode.DARK, Device.FOLD)

    @Test fun foldArLight() = header(Lang.AR, ThemeMode.LIGHT, Device.FOLD)

    @Test fun foldArDark() = header(Lang.AR, ThemeMode.DARK, Device.FOLD)

    @Test fun `the English app name is one whole line at 360dp`() = assertOneLine(Lang.EN)

    @Test fun `the Arabic app name is one whole line at 360dp`() = assertOneLine(Lang.AR)

    private fun assertOneLine(lang: Lang) {
        RuntimeEnvironment.setQualifiers("${lang.qualifier}-${Device.SMALL_PHONE.qualifier}")
        val brand = RuntimeEnvironment.getApplication().getString(R.string.home_brand)
        compose.setContent { AunTheme(mode = ThemeMode.LIGHT) { home(lang)() } }
        val layouts = mutableListOf<TextLayoutResult>()
        // The header's name: a card of the brand's own channel carries the same words.
        compose.onNode(hasText(brand) and isHeading()).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertEquals(1, layout.lineCount)
        assertFalse("the name is cut", layout.didOverflowWidth || layout.isLineEllipsized(0))
    }
}
