package net.alummahnow.design.components

import android.content.res.Configuration
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

/** Where a keyboard or a remote is, in the theme's focus colour, or in [color] on a ground that one does not stand out from. */
@Composable
fun Modifier.focusRing(shape: Shape, color: Color = Color.Unspecified): Modifier {
    var focused by remember { mutableStateOf(false) }
    val ring = color.takeOrElse { LocalFanous.current.colors.focusRing.color }
    return onFocusChanged { focused = it.hasFocus }.then(if (focused) Modifier.border(3.dp, ring, shape) else Modifier)
}

/** Whether the app runs on a TV: moved through with a remote, and always with something in focus. */
@Composable
fun isTelevision(): Boolean =
    LocalConfiguration.current.uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION
