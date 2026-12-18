package net.alummahnow.design.components

import androidx.compose.material3.NavigationBarItemColors
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRailItemColors
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import net.alummahnow.design.theme.FanousTheme
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

/**
 * The colours of the phone tab bar, as the web draws it (`.tabbar` in apps/web/src/theme/system.css): it sits on the
 * page, so it takes the drawer's colours, never the night header's `nav*` ones, in every theme and mode. [activeText]
 * is the selected tab's label and icon; [activeBg] is the pill behind the selected icon (the drawer's active row);
 * [rule] is the bar's top line (`box-shadow: 0 -1px 0` primary at 30%).
 *
 * Material's own defaults put the selected label in `secondary`, a brown or dim colour on the dark bars.
 */
@Immutable
data class FanousTabBarInk(
    val bar: Color,
    val text: Color,
    val icon: Color,
    val activeText: Color,
    val activeBg: Color,
    val rule: Color
)

/** The tab bar colours of [theme]. */
fun fanousTabBarInk(theme: FanousTheme): FanousTabBarInk = theme.parts.let {
    FanousTabBarInk(
        bar = it.drawerBg.color,
        text = it.drawerText.color,
        icon = it.drawerIcon.color,
        activeText = it.drawerActiveText.color,
        activeBg = it.drawerActiveBg.color,
        rule = theme.colors.primary.color.copy(alpha = 0.3f)
    )
}

/** [NavigationBarItemColors] for the window theme's tab bar (see [FanousTabBarInk]). */
@Composable
fun fanousNavigationBarItemColors(ink: FanousTabBarInk = fanousTabBarInk(LocalFanous.current)): NavigationBarItemColors =
    NavigationBarItemDefaults.colors(
        selectedIconColor = ink.activeText,
        selectedTextColor = ink.activeText,
        indicatorColor = ink.activeBg,
        unselectedIconColor = ink.icon,
        unselectedTextColor = ink.text
    )

/** [NavigationRailItemColors] for the window theme's rail, the tab bar's colours on a wide window. */
@Composable
fun fanousNavigationRailItemColors(ink: FanousTabBarInk = fanousTabBarInk(LocalFanous.current)): NavigationRailItemColors =
    NavigationRailItemDefaults.colors(
        selectedIconColor = ink.activeText,
        selectedTextColor = ink.activeText,
        indicatorColor = ink.activeBg,
        unselectedIconColor = ink.icon,
        unselectedTextColor = ink.text
    )
