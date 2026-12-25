package net.alummahnow.admin.widgets

import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.core.view.children
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.admin.SampleBoard
import net.alummahnow.admin.widgets.WidgetFixture.Lang
import net.alummahnow.admin.widgets.WidgetFixture.NOW
import net.alummahnow.admin.widgets.WidgetFixture.ZONE
import net.alummahnow.core.bridge.admin.AdminWidgetSnapshot
import net.alummahnow.widgets.R as WidgetR
import net.alummahnow.widgets.WidgetFace
import net.alummahnow.widgets.WidgetShots
import net.alummahnow.widgets.WidgetSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Lays every widget out at many sizes and text sizes: nothing may stick out of the card, and no figure may be cut. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AdminWidgetFitTest {
    private fun cutsAt(scale: Float) {
        val cuts = mutableListOf<String>()
        for (lang in Lang.entries) {
            val context = WidgetShots.context(lang.qualifier, dark = true, fontScale = scale)
            val faces = AdminWidgetFaces(context.resources, NOW, if (lang == Lang.AR) "الأمة الآن" else "Al Ummah Now", ZONE)
            val held =
                SampleBoard.State.entries.associate { it.name to WidgetFixture.snapshot(lang, it) } + ("out" to AdminWidgetSnapshot())
            for ((size, kind) in SIZES.flatMap { size -> AdminWidgetKind.entries.map { size to it } }) {
                val (width, height) = size
                for ((said, snapshot) in held) {
                    val face = faces.face(kind, kind.sizeFor(width, height), AdminWidgetChoice(days = 90), snapshot)
                    val view = WidgetShots.view(context, face, width, height)
                    val found = cuts(view) + unnamed(face, view) + namesCut(face, view) + halfSaid(face, view)
                    cuts += found.map { "$lang ×$scale ${width.toInt()}×${height.toInt()} $kind $said: $it" }
                }
            }
        }
        assertEquals(emptyList<String>(), cuts)
    }

    @Test fun `nothing is cut in small text`() = cutsAt(0.85f)

    @Test fun `nothing is cut in usual text`() = cutsAt(1f)

    @Test fun `nothing is cut in large text`() = cutsAt(1.3f)

    @Test fun `nothing is cut in the largest text`() = cutsAt(2f)

    /** Which rows a widget shows is the person's choice: none may be missing where the usual text has room. */
    @Test
    fun `a medium overview shows every row of its preset`() {
        val missing = mutableListOf<String>()
        for (lang in Lang.entries) {
            val context = WidgetShots.context(lang.qualifier, dark = true)
            val faces = AdminWidgetFaces(context.resources, NOW, "", ZONE)
            for ((preset, state) in AdminWidgetPreset.entries.flatMap { one -> SampleBoard.State.entries.map { one to it } }) {
                for ((width, height) in MEDIUM) {
                    val choice = AdminWidgetChoice(preset = preset)
                    val face = faces.face(AdminWidgetKind.OVERVIEW, WidgetSize.MEDIUM, choice, WidgetFixture.snapshot(lang, state))
                    val shown = texts(WidgetShots.view(context, face, width, height)).map { it.text.toString() }
                    assertEquals(preset.kinds.size, face.lines.size)
                    missing += face.lines.filter { it.name !in shown || it.value !in shown }
                        .map { "$lang $preset $state $height: ${it.name}" }
                }
            }
        }
        assertEquals(emptyList<String>(), missing)
    }

    /** "4 running" in red reads as four failures. */
    @Test
    fun `only the failed jobs are red`() {
        for (lang in Lang.entries) {
            val context = WidgetShots.context(lang.qualifier, dark = true)
            val faces = AdminWidgetFaces(context.resources, NOW, "", ZONE)
            val failed = if (lang == Lang.AR) "فشلت ٢" else "2 failed"
            val running = if (lang == Lang.AR) "تعمل ٤" else "4 running"
            fun face(kind: AdminWidgetKind, size: WidgetSize, state: SampleBoard.State = SampleBoard.State.USUAL) =
                faces.face(kind, size, AdminWidgetChoice(preset = AdminWidgetPreset.CRITICAL), WidgetFixture.snapshot(lang, state))
            for (size in WidgetSize.entries) {
                val jobs = face(AdminWidgetKind.JOBS, size)
                assertEquals(false, jobs.headline?.alert)
                assertEquals(failed to WidgetFace.Tone.BAD, jobs.aside?.let { it.figure to it.tone })
                assertTrue(jobs.lines.none { it.valueAlert })
                val line = face(AdminWidgetKind.OVERVIEW, size).lines[3]
                assertEquals(failed to true, line.value to line.valueAlert)
                assertEquals(running.takeIf { size == WidgetSize.LARGE } to false, line.detail to line.detailAlert)
                assertEquals(false, face(AdminWidgetKind.OVERVIEW, size, SampleBoard.State.QUIET).lines[3].alert)
            }
        }
    }

    /** Twenty that wait are not twenty that are late, and neither is the money spent a forecast over the budget. */
    @Test
    fun `a total is never red`() {
        val faces = AdminWidgetFaces(WidgetShots.context(Lang.EN.qualifier, dark = true).resources, NOW, "", ZONE)
        val snapshot = WidgetFixture.snapshot(Lang.EN, SampleBoard.State.TROUBLE)
        for (size in WidgetSize.entries) {
            val waiting = faces.face(AdminWidgetKind.ATTENTION, size, AdminWidgetChoice(), snapshot)
            assertEquals("20" to false, waiting.headline?.let { it.number to it.alert })
            assertEquals("1 overdue" to WidgetFace.Tone.BAD, waiting.aside?.let { it.figure to it.tone })
            assertTrue(waiting.lines.none { it.valueAlert })
            assertEquals(false, faces.face(AdminWidgetKind.COSTS, size, AdminWidgetChoice(), snapshot).headline?.alert)
            val (attention, health, costs) = faces.face(AdminWidgetKind.OVERVIEW, size, AdminWidgetChoice(), snapshot).lines
            assertEquals("1 overdue" to true, attention.value to attention.valueAlert)
            assertEquals("20 waiting".takeIf { size == WidgetSize.LARGE } to false, attention.detail to attention.detailAlert)
            assertTrue(listOf(health, costs).all { it.alert && it.detailAlert && !it.valueAlert })
        }
    }

    /** The jobs are fifth of eight: where fewer fit, they take the place of a line that is well. */
    @Test
    fun `a line that needs attention is never left out`() {
        val context = WidgetShots.context(Lang.EN.qualifier, dark = true, fontScale = 1.3f)
        val faces = AdminWidgetFaces(context.resources, NOW, "", ZONE)
        val face = faces.face(AdminWidgetKind.OVERVIEW, WidgetSize.SMALL, AdminWidgetChoice(), WidgetFixture.snapshot(Lang.EN))
        val shown = texts(WidgetShots.view(context, face, 168f, 176f)).map { it.text.toString() }
        assertTrue("$shown", face.lines.count { it.name in shown } < face.lines.size)
        assertTrue("$shown", face.lines.filter { it.alert }.all { it.name in shown && it.value in shown })
    }

    /** A row never looks calm when something is wrong: its words are red, or the sign stands before it, at any size. */
    @Test
    fun `every alarm shows in the smallest overview`() {
        val calm = mutableListOf<String>()
        for ((lang, scale) in Lang.entries.flatMap { one -> listOf(0.85f, 1f, 1.3f, 2f).map { one to it } }) {
            val context = WidgetShots.context(lang.qualifier, dark = true, fontScale = scale)
            val faces = AdminWidgetFaces(context.resources, NOW, "", ZONE)
            for ((preset, state) in AdminWidgetPreset.entries.flatMap { one -> SampleBoard.State.entries.map { one to it } }) {
                val choice = AdminWidgetChoice(preset = preset)
                val face = faces.face(AdminWidgetKind.OVERVIEW, WidgetSize.SMALL, choice, WidgetFixture.snapshot(lang, state))
                for ((width, height) in SMALL) {
                    calm += calm(face, WidgetShots.view(context, face, width, height)).map { "$lang ×$scale $width $preset $state: $it" }
                }
            }
        }
        assertEquals(emptyList<String>(), calm)
    }

    /** The amounts of Arabic are longer: beside their names where they do not fit under them. */
    @Test
    fun `costs say more than one amount where there is room`() {
        val states = listOf(SampleBoard.State.USUAL, SampleBoard.State.TROUBLE)
        for ((lang, state) in Lang.entries.flatMap { one -> states.map { one to it } }) {
            val context = WidgetShots.context(lang.qualifier, dark = true)
            val faces = AdminWidgetFaces(context.resources, NOW, "", ZONE)
            fun shown(size: WidgetSize, width: Float, height: Float): Pair<WidgetFace, View> {
                val face = faces.face(AdminWidgetKind.COSTS, size, AdminWidgetChoice(), WidgetFixture.snapshot(lang, state))
                return face to WidgetShots.view(context, face, width, height)
            }
            for ((width, height) in MEDIUM) {
                val (face, view) = shown(WidgetSize.MEDIUM, width, height)
                val words = texts(view).map { it.text.toString() }
                assertEquals(2, face.stats.size)
                assertTrue("$lang $state $height: $words", face.stats.all { it.label in words && it.value in words })
            }
            val (_, narrow) = shown(WidgetSize.SMALL, 140f, 118f)
            assertTrue("$lang $state: the bar", views(narrow).any { it.id == WidgetR.id.widget_meter })
            val (face, view) = shown(WidgetSize.SMALL, 172f, 172f)
            assertTrue("$lang $state: today", texts(view).any { it.text == face.spare.first().name })
        }
    }

    @Test
    fun `the plan's meters fill a large widget`() {
        val context = WidgetShots.context(Lang.EN.qualifier, dark = true)
        val faces = AdminWidgetFaces(context.resources, NOW, "", ZONE)
        val face = faces.face(AdminWidgetKind.CLOUD, WidgetSize.LARGE, AdminWidgetChoice(), WidgetFixture.snapshot(Lang.EN))
        val body = WidgetShots.view(context, face, 352f, 376f).findViewById<ViewGroup>(WidgetR.id.widget_body)
        val last = body.children.last { row -> views(row).any { it.id == WidgetR.id.widget_line } }
        assertTrue("${last.bottom} of ${body.height}", last.bottom > body.height * 0.85f)
    }

    /** The system refuses a widget whose pictures take more than one and a half screens of four bytes a pixel. */
    @Test
    fun `a widget in every size a foldable asks for is far below what the system takes`() {
        val context = WidgetShots.context(Lang.EN.qualifier, dark = true).also { RuntimeEnvironment.setQualifiers("+xxhdpi") }
        val faces = AdminWidgetFaces(context.resources, NOW, "", ZONE)
        val sizes = listOf(SizeF(172f, 223f), SizeF(360f, 223f), SizeF(360f, 460f), SizeF(640f, 420f))
        val heaviest = AdminWidgetKind.entries.maxOf { kind ->
            val all = RemoteViews(
                sizes.associateWith {
                    val face = faces.face(kind, kind.sizeFor(it.width, it.height), AdminWidgetChoice(), WidgetFixture.snapshot(Lang.EN))
                    WidgetShots.views(context, face, it.width, it.height)
                }
            )
            RemoteViews::class.java.getMethod("estimateMemoryUsage").invoke(all) as Int
        }
        val most = 6 * 1080 * 2400
        assertTrue("${heaviest / 1024} KB of ${most / 1024} KB", heaviest < most / 2)
    }

    private fun cuts(view: View): List<String> {
        val body = view.findViewById<ViewGroup>(WidgetR.id.widget_body)
        val inside = body.height - body.paddingBottom
        val low = body.children.filter { it.visibility == View.VISIBLE && it.bottom > inside + 1 }
            .map { "${name(it)} ends ${it.bottom - inside} px too low" }.toList()
        val (given, asked) = body.children.filter { it.visibility == View.VISIBLE }.map { it.height to wanted(it) }.toList().unzip()
        // The last line gets what the ones above leave, so it is asked how much it wants.
        val squeezed = body.children.filter { it.visibility == View.VISIBLE }.toList().filterIndexed { i, _ -> asked[i] > given[i] + 1 }
            .map { "${name(it)} has ${it.height} px of the ${wanted(it)} it needs" }
        val out = texts(body).filter { it.text.isNotEmpty() }.mapNotNull { text ->
            // Without the room kept for tails: the letters themselves.
            var bottom = text.bottom - text.paddingBottom
            var over = 0
            generateSequence(text.parent as? ViewGroup) { it.parent as? ViewGroup }.takeWhile { it !== body }.forEach {
                over = maxOf(over, bottom - it.height)
                bottom += it.top
            }
            "${name(text)} “${text.text}” hangs $over px out of its row".takeIf { over > 1 }
        }
        return low + squeezed + out + texts(body).filter { it.id in FIGURES }
            .filter { it.layout.getEllipsisCount(0) > 0 || it.layout.height > it.height + 1 }
            .map { "${name(it)} “${it.text}” is cut" }
    }

    /** An amount, a share or a count that needs its name is never shown without it. */
    private fun unnamed(face: WidgetFace, view: View): List<String> {
        val shown = texts(view).filter { it.text.isNotEmpty() }.associateBy { it.id }
        val figure = shown[WidgetR.id.widget_change_figure]?.text ?: return emptyList()
        return listOf("“$figure” does not say what it is").filter {
            face.aside?.named == true && WidgetR.id.widget_change_caption !in shown
        }
    }

    /** The widget's own name and the names of its lines are whole at any size; only somebody's own title may end in “…”. */
    private fun namesCut(face: WidgetFace, view: View): List<String> {
        val titles = (face.lines + face.spare).filter { it.isTitle }.map { it.name }
        return texts(view).filter { it.id == WidgetR.id.widget_label || it.id == WidgetR.id.widget_line_name }
            .filter { it.text.isNotEmpty() && it.text.toString() !in titles && it.layout.getEllipsisCount(0) > 0 }
            .map { "“${it.text}” is cut" }
    }

    /** A rule parts two things, and the next stream's title says nothing without "Next" and its time. */
    private fun halfSaid(face: WidgetFace, view: View): List<String> {
        val parts = view.findViewById<ViewGroup>(WidgetR.id.widget_body).children.filter { it.visibility == View.VISIBLE }.toList()
        val last = parts.lastOrNull { it.id == WidgetR.id.widget_rule_box || texts(it).any { text -> text.text.isNotEmpty() } }
        val shown = texts(view).map { it.text.toString() }
        return listOfNotNull(
            "nothing is under its rule".takeIf { last?.id == WidgetR.id.widget_rule_box },
            "“${face.line}” does not say when".takeIf { face.line in shown && face.spare.any { it.name !in shown } }
        )
    }

    private fun wanted(view: View): Int {
        if ((view.layoutParams as LinearLayout.LayoutParams).weight > 0) return 0
        val given = view.measuredHeight
        val width = View.MeasureSpec.makeMeasureSpec(view.width, View.MeasureSpec.EXACTLY)
        view.measure(width, View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val wanted = view.measuredHeight
        view.measure(width, View.MeasureSpec.makeMeasureSpec(given, View.MeasureSpec.EXACTLY))
        return wanted
    }

    /** The texts that are seen; `isShown` is always false for a view that is in no window. */
    private fun texts(view: View): List<TextView> = when {
        view.visibility != View.VISIBLE -> emptyList()
        view is TextView -> listOf(view)
        view is ViewGroup -> view.children.flatMap(::texts).toList()
        else -> emptyList()
    }

    /** The rows that look well although they are not, and those a screen reader does not say in full. */
    private fun calm(face: WidgetFace, view: View): List<String> =
        views(view).filter { it.id == WidgetR.id.widget_line }.mapNotNull { row ->
            val name = row.findViewById<TextView>(WidgetR.id.widget_line_name).text.toString()
            val value = row.findViewById<TextView>(WidgetR.id.widget_line_value).text.toString()
            val line = face.lines.single { it.name == name }
            val isMarked = row.findViewById<View>(WidgetR.id.widget_line_sign).visibility == View.VISIBLE ||
                (line.valueAlert && value == line.value)
            when {
                line.alert && !isMarked -> "$name $value"
                line.value !in row.contentDescription -> "a screen reader says ${row.contentDescription}"
                else -> null
            }
        }

    private fun views(view: View): List<View> = listOf(view) + ((view as? ViewGroup)?.children?.flatMap(::views)?.toList() ?: emptyList())

    private fun name(view: View): String =
        if (view.id == View.NO_ID) view.javaClass.simpleName else view.resources.getResourceEntryName(view.id)

    private companion object {
        val SIZES = listOf(
            130f to 102f, 168f to 176f, 210f to 210f, 250f to 110f, 352f to 176f, 172f to 223f, 360f to 223f,
            352f to 376f, 640f to 420f
        )

        val SMALL = listOf(130f to 102f, 168f to 176f)
        val MEDIUM = listOf(352f to 176f, 360f to 223f)

        /** A name or a title may end in “…”; these never. */
        val FIGURES = setOf(
            WidgetR.id.widget_number, WidgetR.id.widget_after, WidgetR.id.widget_aside_figure,
            WidgetR.id.widget_aside_caption, WidgetR.id.widget_change_figure, WidgetR.id.widget_change_caption,
            WidgetR.id.widget_stat_value, WidgetR.id.widget_stat_note, WidgetR.id.widget_axis_from, WidgetR.id.widget_axis_to,
            WidgetR.id.widget_axis_middle, WidgetR.id.widget_stamp, WidgetR.id.widget_context, WidgetR.id.widget_button_text,
            WidgetR.id.widget_line_value, WidgetR.id.widget_line_change, WidgetR.id.widget_line_detail
        )
    }
}
