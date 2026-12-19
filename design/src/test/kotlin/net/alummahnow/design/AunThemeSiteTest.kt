package net.alummahnow.design

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.FanousTheme
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.design.theme.color
import net.alummahnow.design.theme.siteLantern
import net.alummahnow.fanous.FanousThemeId
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** AunTheme draws the site theme it is given, in both modes, and the site default when it is given none. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class AunThemeSiteTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `every site theme reaches the window in light and dark`() {
        val seen = mutableListOf<Triple<FanousTheme, Color, Color>>()
        compose.setContent {
            for (id in FanousThemeId.entries) {
                for (mode in ThemeMode.entries) {
                    AunTheme(mode = mode, site = id) {
                        seen += Triple(LocalFanous.current, MaterialTheme.colorScheme.background, siteLantern)
                    }
                }
            }
        }
        compose.waitForIdle()
        var i = 0
        for (id in FanousThemeId.entries) {
            for (mode in ThemeMode.entries) {
                val (theme, background, lantern) = seen[i++]
                val dark = mode == ThemeMode.DARK
                assertEquals(id.tokens, theme.tokens)
                assertEquals(dark, theme.dark)
                assertEquals("$id $mode background", id.tokens.mode(dark).colors.background.color, background)
                assertEquals("$id $mode lantern", id.tokens.dark.colors.primary.color, lantern)
            }
        }
    }

    @Test fun `no site theme is the site default`() {
        var tokens: Any? = null
        compose.setContent { AunTheme(mode = ThemeMode.DARK) { tokens = LocalFanous.current.tokens } }
        compose.waitForIdle()
        assertEquals(FanousThemeId.FALLBACK.tokens, tokens)
    }
}
