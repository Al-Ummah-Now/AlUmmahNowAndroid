package net.alummahnow.design.components

import androidx.compose.material3.Badge
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

/** Uses the same destructive background and foreground tokens as the website's notification badge. */
@Composable
fun NotificationCountBadge(label: String, modifier: Modifier = Modifier, textModifier: Modifier = Modifier) {
    val parts = LocalFanous.current.parts
    Badge(
        modifier = modifier,
        containerColor = parts.buttonDestructiveBg.color,
        contentColor = parts.buttonDestructiveText.color
    ) {
        Text(label, modifier = textModifier)
    }
}
