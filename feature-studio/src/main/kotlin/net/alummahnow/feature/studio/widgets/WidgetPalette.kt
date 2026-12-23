package net.alummahnow.feature.studio.widgets

import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils
import net.alummahnow.fanous.FanousPalette
import net.alummahnow.fanous.FanousThemeTokens

/** What a colour is for. The value comes from the site theme, light or dark: never from the wallpaper. */
enum class WidgetInk { TEXT, SECONDARY, MUTED, GOOD, BAD, SIGN, TITLE, LIVE, ON_LIVE, BUTTON, ON_BUTTON, LATTICE, RULE, SHAPE, EDGE }

/** The Fanous colours of the widgets, both modes at once: the launcher picks, as it changes with the device. */
class WidgetPalette(private val tokens: FanousThemeTokens) {
    fun of(dark: Boolean): FanousPalette = tokens.mode(dark).colors

    @ColorInt
    fun ink(ink: WidgetInk, dark: Boolean): Int {
        val c = of(dark)
        return when (ink) {
            WidgetInk.TEXT -> c.textPrimary.argb
            WidgetInk.SECONDARY -> c.textSecondary.argb
            WidgetInk.MUTED -> c.textMuted.argb
            WidgetInk.GOOD -> c.successText.argb
            WidgetInk.BAD -> c.errorText.argb
            // Gold is too light for a thin line on the cream card: there it is the edge's deeper gold.
            WidgetInk.SIGN -> if (dark) c.accent.argb else c.primaryEdge.argb
            WidgetInk.TITLE -> if (dark) c.motif.argb else c.link.argb
            WidgetInk.LIVE -> c.live.argb
            WidgetInk.ON_LIVE -> c.onLive.argb
            WidgetInk.BUTTON -> c.primary.argb
            WidgetInk.ON_BUTTON -> c.onPrimary.argb
            WidgetInk.LATTICE -> c.motif.argb
            WidgetInk.RULE -> ColorUtils.blendARGB(c.surface.argb, c.outline.argb, RULE)
            WidgetInk.SHAPE -> c.surface.argb
            WidgetInk.EDGE -> ColorUtils.blendARGB(c.surface.argb, c.motif.argb, HALF)
        }
    }

    companion object {
        private const val RULE = 0.3f
        private const val HALF = 0.5f

        @ColorInt
        fun alpha(@ColorInt color: Int, alpha: Int): Int = ColorUtils.setAlphaComponent(color, alpha)

        @ColorInt
        fun mix(@ColorInt a: Int, @ColorInt b: Int, part: Float): Int = ColorUtils.blendARGB(a, b, part)
    }
}
