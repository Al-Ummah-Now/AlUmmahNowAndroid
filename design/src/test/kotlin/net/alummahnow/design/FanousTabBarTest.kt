package net.alummahnow.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import net.alummahnow.design.components.fanousTabBarInk
import net.alummahnow.design.components.shadowCoverage
import net.alummahnow.design.theme.FanousTheme
import net.alummahnow.fanous.FanousThemeId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The phone tab bar is the web's `.tabbar` (drawer colours) and the header edge is the web's box-shadow. */
class FanousTabBarTest {
    private fun contrast(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }

    private fun everyTheme() = FanousThemeId.entries.flatMap { id -> listOf(false, true).map { FanousTheme(id.tokens, it) } }

    /** The selected tab's label (and icon) reads as normal text, 4.5:1, on the bar and on its pill. */
    @Test fun selectedLabelMeetsTextContrastInEveryThemeAndMode() {
        for (theme in everyTheme()) {
            val ink = fanousTabBarInk(theme)
            val name = "${theme.tokens.id} ${if (theme.dark) "dark" else "light"}"
            assertTrue("$name selected label on bar", contrast(ink.activeText, ink.bar) >= 4.5f)
            assertTrue("$name selected label on pill", contrast(ink.activeText, ink.activeBg) >= 4.5f)
            assertTrue("$name label on bar", contrast(ink.text, ink.bar) >= 4.5f)
            assertTrue("$name icon on bar", contrast(ink.icon, ink.bar) >= 3f)
        }
    }

    @Test fun tabBarTakesTheWebDrawerColours() {
        val dark = FanousTheme(FanousThemeId.NAHAS.tokens, true)
        val ink = fanousTabBarInk(dark)
        assertEquals(Color(0xFF2E1A0E), ink.bar)
        assertEquals(Color(0xFFFFC46B), ink.activeText)
    }

    /** A blurred edge fades as CSS does: half strength at the shadow's edge, almost none two blur radii past it. */
    @Test fun blurredEdgeFadesLikeCss() {
        assertEquals(0.5f, shadowCoverage(0f), 1e-4f)
        assertEquals(0.0228f, shadowCoverage(2f), 1e-3f)
        assertEquals(0.9772f, shadowCoverage(-2f), 1e-3f)
        // Lantern: `0 10px 30px -18px` at 34% is about 10% just under the bar, never a solid band.
        assertTrue(0.34f * shadowCoverage(8f / 15f) < 0.11f)
    }
}
