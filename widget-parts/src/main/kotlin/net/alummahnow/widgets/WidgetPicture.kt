package net.alummahnow.widgets

import android.util.SizeF
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.theme.LocalFanous

/** The widget itself on an app's page, with example numbers: what the launcher will draw. [spoken] is read instead of them. */
@Composable
fun WidgetPicture(cells: WidgetCells, width: Dp, spoken: String, sample: (SizeF) -> RemoteViews) {
    val high = cells.usual.height
    val views = remember(cells, width, LocalFanous.current.dark, currentLocale()) { sample(SizeF(width.value, high)) }
    AndroidView(
        factory = { FrameLayout(it) },
        // Read as one sentence; the figures are nobody's.
        modifier = Modifier.size(width, high.dp).clearAndSetSemantics { contentDescription = spoken },
        update = { frame ->
            frame.removeAllViews()
            frame.addView(views.apply(frame.context, frame))
        }
    )
}
