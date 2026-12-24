package net.alummahnow.feature.studio.widgets

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.children
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.core.bridge.studio.widgets.WidgetPeriod
import net.alummahnow.core.bridge.studio.widgets.WidgetSnapshot
import net.alummahnow.feature.studio.Lang
import net.alummahnow.feature.studio.widgets.WidgetFixture.NOW
import net.alummahnow.feature.studio.widgets.WidgetFixture.ZONE
import net.alummahnow.feature.studio.widgets.WidgetFixture.with
import net.alummahnow.widgets.R as WidgetR
import net.alummahnow.widgets.WidgetShots
import net.alummahnow.widgets.WidgetSize
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Lays every widget out at many sizes and text sizes: nothing may stick out of the card, and no figure may be cut. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetFitTest {
    @Test
    fun nothingIsCut() {
        val cuts = mutableListOf<String>()
        val live = WidgetFixture.two().with { it.copy(live = WidgetFixture.part(WidgetFixture.onAir)) }
        val snapshots = mapOf("one" to WidgetFixture.one(), "two" to live, "out" to WidgetSnapshot())
        for ((lang, scale) in Lang.entries.flatMap { lang -> SCALES.map { lang to it } }) {
            val context = WidgetShots.context(lang.qualifier, dark = true, fontScale = scale)
            val faces = WidgetFaces(context.resources, NOW, ZONE)
            for ((size, kind) in SIZES.flatMap { size -> WidgetKind.entries.map { size to it } }) {
                val (width, height) = size
                for ((said, snapshot) in snapshots) {
                    val face = faces.face(kind, kind.sizeFor(width, height), WidgetChoice(period = WidgetPeriod.DAYS_90), snapshot)
                    val view = WidgetShots.view(context, face, width, height)
                    cuts += cuts(view).map { "$lang ×$scale ${width.toInt()}×${height.toInt()} $kind $said: $it" }
                }
            }
        }
        assertEquals(emptyList<String>(), cuts)
    }

    @Test
    fun thePeriodComesBeforeTheWordUpdated() {
        val lost = mutableListOf<String>()
        for (lang in Lang.entries) {
            val context = WidgetShots.context(lang.qualifier, dark = true)
            val faces = WidgetFaces(context.resources, NOW, ZONE)
            val sample = WidgetSample.snapshot(context.resources, NOW, ZONE)
            for ((width, kind) in (260..420).flatMap { width -> listOf(WidgetKind.CHANNEL, WidgetKind.WATCH_TIME).map { width to it } }) {
                val face = faces.face(kind, WidgetSize.MEDIUM, WidgetChoice(), sample)
                val view = WidgetShots.view(context, face, width.toFloat(), 176f)
                fun said(id: Int) = view.findViewById<TextView>(id).text.toString()
                if (said(WidgetR.id.widget_stamp) == face.stamp?.long &&
                    said(WidgetR.id.widget_context).isEmpty()
                ) {
                    lost += "$lang $kind $width"
                }
            }
        }
        assertEquals(emptyList<String>(), lost)
    }

    private fun cuts(view: View): List<String> {
        val body = view.findViewById<ViewGroup>(WidgetR.id.widget_body)
        val inside = body.height - body.paddingBottom
        val low = body.children.filter { it.visibility == View.VISIBLE && it.bottom > inside + 1 }
            .map { "${name(it)} ends ${it.bottom - inside} px too low" }
        return low.toList() + texts(body).filter { it.isShown && it.id in FIGURES }
            .filter { it.layout.getEllipsisCount(0) > 0 || it.layout.height > it.height + 1 }
            .map { "${name(it)} “${it.text}” is cut" }
    }

    private fun texts(view: View): List<TextView> = when (view) {
        is TextView -> listOf(view)
        is ViewGroup -> view.children.flatMap(::texts).toList()
        else -> emptyList()
    }

    private fun name(view: View): String =
        if (view.id == View.NO_ID) view.javaClass.simpleName else view.resources.getResourceEntryName(view.id)

    private companion object {
        val SCALES = listOf(0.85f, 1f, 1.3f, 2f)
        val SIZES = listOf(
            130f to 102f, 168f to 176f, 210f to 210f, 250f to 110f, 352f to 176f, 172f to 223f, 360f to 223f,
            352f to 376f, 640f to 420f
        )

        /** A name or a title may end in “…”; these never. */
        val FIGURES = setOf(
            WidgetR.id.widget_number, WidgetR.id.widget_after, WidgetR.id.widget_aside_figure,
            WidgetR.id.widget_aside_caption, WidgetR.id.widget_change_figure, WidgetR.id.widget_change_caption,
            WidgetR.id.widget_stat_value, WidgetR.id.widget_stat_note, WidgetR.id.widget_row_value,
            WidgetR.id.widget_row_note, WidgetR.id.widget_axis_from, WidgetR.id.widget_axis_to,
            WidgetR.id.widget_axis_middle, WidgetR.id.widget_stamp, WidgetR.id.widget_context,
            WidgetR.id.widget_pill_text, WidgetR.id.widget_button_text
        )
    }
}
