package net.alummahnow.widgets

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.DrawableRes
import androidx.annotation.IdRes
import androidx.annotation.LayoutRes
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.avatarInitial
import net.alummahnow.design.format.displayLocale
import net.alummahnow.widgets.WidgetFace.Clip
import net.alummahnow.widgets.WidgetFace.Shape
import net.alummahnow.widgets.WidgetFace.Sign
import net.alummahnow.widgets.WidgetFace.Stat
import net.alummahnow.widgets.WidgetFace.Tone

/** The pictures a widget may show, already on the device; null while there is none. */
fun interface WidgetPictures {
    fun of(url: String?): Bitmap?
}

/** What the parts of a widget do when they are tapped. */
interface WidgetTaps {
    fun onWidget(views: RemoteViews, @IdRes id: Int, tap: WidgetFace.Tap)
    fun onRefresh(views: RemoteViews, @IdRes id: Int)

    object None : WidgetTaps {
        override fun onWidget(views: RemoteViews, id: Int, tap: WidgetFace.Tap) = Unit
        override fun onRefresh(views: RemoteViews, id: Int) = Unit
    }
}

/**
 * Builds a widget's [RemoteViews] from what it says, for a place of a given size.
 *
 * RemoteViews and not Glance, for three things the design needs: the app may be in another language than the launcher, so
 * the direction is set on the views; a large number and its smaller unit share a baseline; and the colours are the site
 * theme's, day and night, chosen at run time and never the wallpaper's.
 *
 * Every text is measured here first, with the person's text size, so what does not fit is left out whole: a number is
 * never cut.
 *
 * @param context in the app's language ([net.alummahnow.design.language.AppLanguage.wrap])
 */
class WidgetViews(
    private val context: Context,
    private val palette: WidgetPalette,
    private val pictures: WidgetPictures = WidgetPictures { null },
    private val taps: WidgetTaps = WidgetTaps.None
) {
    private val res = context.resources

    /** Not `density`: Canvas and TextPaint have one of their own, which an `apply` block would read instead. */
    private val screen = res.displayMetrics.density
    private val night = res.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
        android.content.res.Configuration.UI_MODE_NIGHT_YES
    private val rtl = AunFormat.isArabic(res.displayLocale())
    private val drawing = WidgetDrawing(palette, min(screen, FINEST), rtl)
    private val pattern = WidgetPattern(min(screen, FINEST), rtl)

    /** The person's text size, as far as a widget can follow it: past this the figures would not fit at all. */
    private val text = res.configuration.fontScale.coerceIn(SMALLEST_TEXT, LARGEST_TEXT)
    private val face = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    private val bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)

    /** A widget of [width] by [height] dp. */
    fun of(face: WidgetFace, width: Float, height: Float): RemoteViews = Card(face, width, height).build()

    private fun views(@LayoutRes layout: Int) = RemoteViews(context.packageName, layout)

    /**
     * The height of [value] in a widget's text view. Lines have the Latin font's height in every language: Arabic's own is
     * half as much again and would leave no room for the numbers. What hangs below a line gets [foot].
     */
    private fun textHeight(value: String, size: Float, wide: Float = ONE_LINE, isBold: Boolean = false, lines: Int = 1): Float {
        if (value.isEmpty()) return 0f
        val paint = pen(size, isBold)
        return StaticLayout.Builder.obtain(value, 0, value.length, paint, (wide * screen).roundToInt().coerceAtLeast(1))
            .setIncludePad(false).setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, if (lines > 1) LINE_SPACING else 1f)
            .apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) setUseLineSpacingFromFallbacks(false) }
            .build().height / screen + foot(value, size)
    }

    /** Room under a line for the tails of Arabic letters, which are longer than the line's own. */
    private fun foot(value: String, size: Float): Float = if (value.any(::hangs)) size * ARABIC_FOOT else 0f

    /** The dots of a last ي are all under the line: without room for them it is another letter. */
    private fun dots(value: String, size: Float): Float =
        if (value.split(' ', '\u00A0').any { it.endsWith('\u064A') }) foot(value, size) else 0f

    /** An Arabic letter; the digits stand on the line. */
    private fun hangs(c: Char) = c in '\u0621'..'\u064A'

    private fun ascent(size: Float, isBold: Boolean) = -pen(size, isBold).fontMetricsInt.ascent / screen

    private fun textWidth(value: String, size: Float, isBold: Boolean = false): Float = pen(size, isBold).measureText(value) / screen

    private fun pen(size: Float, isBold: Boolean) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size * screen
        typeface = if (isBold) bold else this@WidgetViews.face
        textLocale = res.displayLocale()
    }

    // Colours: the launcher picks day or night itself where it can (Android 12 on).

    private fun RemoteViews.color(@IdRes id: Int, method: String, ink: WidgetInk) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            setColorInt(id, method, palette.ink(ink, dark = false), palette.ink(ink, dark = true))
        } else {
            setInt(id, method, palette.ink(ink, night))
        }
    }

    private fun RemoteViews.picture(@IdRes id: Int, draw: (dark: Boolean) -> Bitmap) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            setIcon(id, "setImageIcon", Icon.createWithBitmap(draw(false)), Icon.createWithBitmap(draw(true)))
        } else {
            setImageViewBitmap(id, draw(night))
        }
    }

    private fun RemoteViews.sign(@IdRes id: Int, @DrawableRes drawable: Int, ink: WidgetInk) {
        setImageViewResource(id, drawable)
        color(id, "setColorFilter", ink)
        setViewVisibility(id, View.VISIBLE)
    }

    private fun RemoteViews.say(@IdRes id: Int, value: String, size: Float, ink: WidgetInk, foot: Float = foot(value, size)) {
        setTextViewText(id, value)
        setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_DIP, size)
        color(id, "setTextColor", ink)
        setViewVisibility(id, View.VISIBLE)
        if (id !in PADDED) setViewPadding(id, 0, 0, 0, px(foot))
    }

    /** [value], or no line at all. */
    private fun RemoteViews.sayAny(@IdRes id: Int, value: String?, size: Float, ink: WidgetInk) =
        if (value.isNullOrEmpty()) setViewVisibility(id, View.GONE) else say(id, value, size, ink)

    private fun RemoteViews.pad(@IdRes id: Int, start: Float = 0f, top: Float = 0f, end: Float = 0f, bottom: Float = 0f) {
        val left = if (rtl) end else start
        val right = if (rtl) start else end
        setViewPadding(id, px(left), px(top), px(right), px(bottom))
    }

    private fun whole(dp: Float) = floor(dp * screen) / screen

    private fun px(dp: Float) = (dp * screen).roundToInt()

    /** A widget of lines is named after what it is of, so its name gets smaller before it is cut. */
    private fun titleSize(face: WidgetFace, room: Float): Float {
        var size = TITLE * text
        while (face.shape == Shape.LINES && textWidth(face.label, size, isBold = true) + 1f > room && size > LEAST_WORDS) size -= 0.5f
        return size
    }

    /**
     * One line of the card, and the least height it needs; [stretches] when it shares what is left. Its pictures are made by
     * [draw] once the layout is chosen, with the height the line has in the end.
     */
    private class Block(
        val views: RemoteViews,
        val height: Float,
        val stretches: Boolean = false,
        /** How far from the far side its words begin, and how far they go: null when it has none there. */
        val words: ClosedFloatingPointRange<Float>? = EVERYWHERE,
        val draw: (high: Float) -> Unit = {}
    )

    private fun space(least: Float) = Block(views(R.layout.widget_space), least, stretches = true, words = null)

    private fun rule(top: Float = 0f): Block {
        val v = views(R.layout.widget_rule)
        v.color(R.id.widget_rule, "setColorFilter", WidgetInk.RULE)
        v.pad(R.id.widget_rule_box, top = top)
        return Block(v, 1f + top, words = null)
    }

    /** Figures with their names, beside each other or a line each, over [wide]. */
    private inner class Figures(private val wide: Float) {
        private val quiet = 12f * text

        fun row(stats: List<Stat>, columns: Int): Block {
            val row = views(R.layout.widget_stats)
            row.removeAllViews(R.id.widget_stats)
            val room = wide / columns - 26f
            var tallest = 0f
            // The same room under every value, so the notes stand on one line.
            val foot = stats.maxOf { foot(it.value, STAT * text) }
            stats.forEachIndexed { i, stat ->
                if (i > 0) {
                    val rule = views(R.layout.widget_rule_upright)
                    rule.color(R.id.widget_rule, "setColorFilter", WidgetInk.RULE)
                    row.addView(R.id.widget_stats, rule)
                }
                val v = views(R.layout.widget_stat)
                var size = STAT * text
                while (textWidth(stat.value, size, true) > room && size > 11f) size -= 1f
                v.say(R.id.widget_stat_label, stat.label, quiet, WidgetInk.MUTED)
                v.say(R.id.widget_stat_value, stat.value, size, WidgetInk.TEXT, foot)
                val note = stat.note
                if (note == null) {
                    // An empty line of the same height keeps the figures of a row on one line.
                    v.setViewVisibility(R.id.widget_stat_note_row, if (stats.any { it.note != null }) View.INVISIBLE else View.GONE)
                    v.setTextViewText(R.id.widget_stat_note, " ")
                    v.setTextViewTextSize(R.id.widget_stat_note, TypedValue.COMPLEX_UNIT_DIP, quiet)
                } else {
                    if (stat.sign != Sign.NONE) v.sign(R.id.widget_stat_sign, signOf(stat.sign), inkOf(stat.tone))
                    v.say(R.id.widget_stat_note, note, quiet, if (stat.sign == Sign.NONE) WidgetInk.MUTED else inkOf(stat.tone))
                }
                val noted = note?.let { textHeight(it, quiet) + 1f } ?: 0f
                tallest = max(tallest, textHeight(stat.label, quiet) + textHeight("0", STAT * text, isBold = true) + foot + noted + 2f)
                row.addView(R.id.widget_stats, v)
            }
            // The last row of an odd list keeps its columns.
            repeat(columns - stats.size) {
                val empty = views(R.layout.widget_stat)
                listOf(R.id.widget_stat_label, R.id.widget_stat_value, R.id.widget_stat_note_row).forEach {
                    empty.setViewVisibility(it, View.GONE)
                }
                row.addView(R.id.widget_stats, empty)
            }
            row.pad(R.id.widget_stats, top = STAT_GAP)
            return Block(row, tallest + STAT_GAP)
        }

        /** A figure in a small widget: a line. */
        fun line(stat: Stat): Block {
            val v = views(R.layout.widget_stat_line)
            v.say(R.id.widget_stat_label, stat.label, quiet, WidgetInk.MUTED)
            v.say(R.id.widget_stat_value, stat.value, 14f * text, WidgetInk.TEXT)
            val note = stat.note
            val left = wide - textWidth(stat.label, quiet) - textWidth(stat.value, 14f * text, true) - 10f
            if (note != null && textWidth(note, quiet, true) + 20f <= left) {
                if (stat.sign != Sign.NONE) v.sign(R.id.widget_stat_sign, signOf(stat.sign), inkOf(stat.tone))
                v.say(R.id.widget_stat_note, note, quiet, inkOf(stat.tone))
            }
            v.pad(R.id.widget_stat, top = 5f)
            return Block(v, max(textHeight(stat.value, 14f * text, isBold = true), textHeight(stat.label, quiet)) + 5f)
        }
    }

    /** Names and values under each other, in [columns] that share [wide], all of one size: the largest that leaves every name whole. */
    private inner class Lines(said: List<WidgetFace.Line>, private val columns: Int, private val wide: Float) {
        private val cell = (wide - (columns - 1) * COLUMN_GAP) / columns
        val all = said.map { if (it.brief != null && isCut(it, LEAST_WORDS)) it.copy(value = it.brief, valueAlert = false) else it }

        /** Words go below their smallest size before a neutral value loses its sign. */
        private val least = if (all.any { it.alert && !it.valueAlert }) LEAST_SIGNED else LEAST_WORDS
        private val plain = generateSequence(13f * text) { it - 0.5f }
            .first { size -> size <= least || all.none { !it.isTitle && isCut(it, size) } }
        private val quiet = min(12f * text, plain)

        /** With the sign of a neutral value, which is never left out. */
        private fun isCut(line: WidgetFace.Line, size: Float): Boolean {
            val sign = if (line.alert && !line.valueAlert) LINE_SIGN else 0f
            return textWidth(line.name, size) + textWidth(line.value, size, isBold = true) + sign + GAP + 2f > cell
        }

        /** Red words need no sign: all of them have one, or none. A neutral value has nothing else to mark it. */
        private val signs = all.filter { it.valueAlert }.all {
            textWidth(it.name, plain) + textWidth(it.value, plain, isBold = true) + LINE_SIGN + GAP + 1f <= cell
        }

        private fun hasSign(line: WidgetFace.Line) = line.alert && (signs || !line.valueAlert)

        /** Side by side the names would be too small to read: then they stand under each other. */
        val isTight get() = columns > 1 && plain < LEAST_IN_COLUMNS

        fun height(line: WidgetFace.Line): Float =
            maxOf(textHeight(line.name, plain), textHeight(line.value, plain, isBold = true), if (hasSign(line)) LINE_SIGN_HEIGHT else 0f) +
                if (line.share == null) 0f else LINE_BAR

        /** Every line under the one before, sharing [room] as far as they still read as one list. */
        fun under(room: Float): List<Block> {
            if (all.isEmpty()) return emptyList()
            val step = max(all.maxOf(::height) + LINE_GAP, whole(min(room / all.size, MOST_LINE * text)))
            return all.map { Block(row(listOf(it), step), step) }
        }

        /** A few figures with their names beside them, under a rule: under each other in the [left] height, or side by side. */
        fun ruled(left: Float): List<Block> {
            val top = rule(8f)
            if (columns == 1) return listOf(top) + under(left - top.height - ROUNDING)
            val step = all.maxOf(::height) + 2 * LINE_GAP
            return listOf(top, Block(row(all, step), step))
        }

        /** The most room a line gets; with a bar under it, it stays one thing with more air around it. */
        val most = text * if (said.any { it.share != null }) MOST_SHARE else MOST_LINE

        fun row(lines: List<WidgetFace.Line>, step: Float): RemoteViews {
            if (columns == 1) return line(lines.single(), wide, step)
            val row = views(R.layout.widget_lines)
            row.removeAllViews(R.id.widget_lines)
            repeat(columns) { i ->
                val v = views(R.layout.widget_line_cell)
                // Each cell is as wide as the others, so the space between two is on their inner sides.
                val inner = COLUMN_GAP * (columns - 1) / columns
                val before = inner * i / (columns - 1)
                v.pad(R.id.widget_line_cell, start = before, end = inner - before)
                lines.getOrNull(i)?.let { v.addView(R.id.widget_line_cell, line(it, cell, step)) }
                row.addView(R.id.widget_lines, v)
            }
            return row
        }

        private fun line(line: WidgetFace.Line, width: Float, step: Float): RemoteViews {
            val v = views(R.layout.widget_line)
            v.say(R.id.widget_line_name, line.name, plain, WidgetInk.TEXT)
            v.say(R.id.widget_line_value, line.value, plain, if (line.valueAlert) WidgetInk.BAD else WidgetInk.TEXT)
            rest(v, line, width)
            line.share?.let { share ->
                v.setViewVisibility(R.id.widget_line_bar, View.VISIBLE)
                v.picture(R.id.widget_line_bar) { dark -> drawing.bar(share, width, dark, line.alert) }
            }
            val spare = whole((step - height(line)).coerceAtLeast(0f) / 2)
            v.pad(R.id.widget_line, top = spare, bottom = spare)
            line.tap?.let {
                taps.onWidget(v, R.id.widget_line, it)
                v.setContentDescription(
                    R.id.widget_line,
                    listOfNotNull(line.name, line.spoken ?: line.value, line.detail).joinToString(if (rtl) "\u060C " else ", ")
                )
            }
            return v
        }

        /** The value always, then the name, then as much of the rest as leaves the name whole. */
        private fun rest(v: RemoteViews, line: WidgetFace.Line, width: Float) {
            val name = textWidth(line.name, plain)
            val needed = if (!line.isTitle || name <= width * SHORT_NAME) name + 1f else width / 2
            var left = width - textWidth(line.value, plain, isBold = true) - GAP - needed
            fun fits(part: Float) = (part <= left).also { if (it) left -= part }
            if (hasSign(line) && fits(LINE_SIGN)) v.sign(R.id.widget_line_sign, R.drawable.widget_sign_warning, WidgetInk.BAD)
            val change = line.change
            if (change != null && fits(textWidth(change.figure, quiet) + LINE_CHANGE)) {
                v.sign(R.id.widget_line_change_sign, signOf(change.sign), inkOf(change.tone))
                v.say(R.id.widget_line_change, change.figure, quiet, inkOf(change.tone))
            }
            val detail = line.detail
            if (detail != null && fits(textWidth(detail, quiet) + GAP + 1f)) {
                v.say(R.id.widget_line_detail, detail, quiet, if (line.detailAlert) WidgetInk.BAD else WidgetInk.MUTED)
            }
        }
    }

    private inner class Card(private val face: WidgetFace, private val width: Float, private val height: Float) {
        private val small = face.size == WidgetSize.SMALL
        private val large = face.size == WidgetSize.LARGE
        private val pad = if (small) 14f else 16f

        /** Inside the padding and the 1 dp edge. */
        private val wide = width - 2 * (pad + 1)
        private val tall = height - 2 * pad

        /** Sizes in dp, with the person's text size. */
        private val quiet = 12f * text
        private val plain = 13f * text
        private val figures = Figures(wide)

        /** The height under the header. */
        private var room = 0f

        fun build(): RemoteViews {
            val root = views(R.layout.widget_root)
            root.setInt(android.R.id.background, "setLayoutDirection", if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR)
            root.setContentDescription(android.R.id.background, face.spoken)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                root.picture(R.id.widget_edge, drawing::edge)
                root.picture(R.id.widget_ground, drawing::ground)
            } else {
                root.setInt(R.id.widget_edge, "setColorFilter", palette.ink(WidgetInk.EDGE, night))
                root.setInt(R.id.widget_ground, "setColorFilter", palette.ink(WidgetInk.SHAPE, night))
            }
            root.pad(R.id.widget_body, pad, pad - 1, pad, pad - 1)
            root.removeAllViews(R.id.widget_body)
            val blocks = layout()
            val stretching = blocks.filter { it.stretches }
            val fixed = blocks.filterNot { it.stretches }.sumOf { it.height.toDouble() }.toFloat()
            val room = (tall - fixed) / stretching.size.coerceAtLeast(1)
            var top = pad - 1
            val words = mutableListOf<RectF>()
            blocks.forEach {
                val high = if (it.stretches) max(room, it.height) else it.height
                it.draw(high)
                root.addView(R.id.widget_body, it.views)
                it.words?.let { at -> words += RectF(pad + at.start, top, pad + min(at.endInclusive, wide), top + high) }
                top += high
            }
            // Before Android 12 the card's corners are drawn, not cut.
            val corner = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0f else CORNER
            root.setImageViewBitmap(R.id.widget_lattice, pattern.of(width - 2, height - 2, small, words, corner))
            root.color(R.id.widget_lattice, "setColorFilter", WidgetInk.LATTICE)
            taps.onWidget(root, android.R.id.background, face.tap)
            if (face.stamp != null) {
                root.setViewVisibility(R.id.widget_refresh, View.VISIBLE)
                root.setContentDescription(R.id.widget_refresh, res.getString(R.string.widget_refresh_cd))
                taps.onRefresh(root, R.id.widget_refresh)
            }
            return root
        }

        /** The fullest layout that fits the height, the header first: no line is ever cut by the card's edge. */
        private fun layout(): List<Block> {
            val header = header()
            room = tall - header.height
            val body = bodies().firstOrNull { it.fits(room) } ?: bodies().last()
            return listOf(header) + body
        }

        /** Lines that stretch share the room evenly, so each has to fit its share. */
        private fun List<Block>.fits(room: Float): Boolean {
            val (stretching, fixed) = partition { it.stretches }
            val left = room - fixed.sumOf { it.height.toDouble() }.toFloat()
            // A list has many texts, and each is rounded to whole pixels.
            return left >= (if (face.shape == Shape.LINES) ROUNDING else 0f) && stretching.all { it.height <= left / stretching.size }
        }

        /** From the fullest to the barest. */
        private fun bodies(): Sequence<List<Block>> = when {
            face.loading -> sequenceOf(listOf(skeleton(wide)))
            face.message != null -> message(face.message)
            face.shape == Shape.CLIP -> latest()
            face.shape == Shape.CLIPS -> top()
            face.shape == Shape.LIVE -> live()
            face.shape == Shape.GROUPS -> audience()
            face.shape == Shape.LINES -> lines()
            else -> figures()
        }

        // The first line

        private fun header(): Block {
            val rows = face.clips.isNotEmpty() || face.groups.isNotEmpty() || (face.lines.isNotEmpty() && face.headline == null)
            val gap = if (rows && face.message == null) 5f else 0f
            val time = face.stamp?.let { textWidth(it.text, quiet) + GAP + STAMP } ?: 0f
            val label = textWidth(face.label, TITLE * text, isBold = true)
            val pill = face.onAir?.let { textWidth(it, PILL * text, isBold = true) + 25f } ?: 0f
            val oneLine = face.owner == null && SIGN + GAP + label + pill + time <= wide
            return if (small && !oneLine) smallHeader(label, pill) else wideHeader(label, pill, gap)
        }

        /** The name, the period where there is room, and at the other end when the numbers are from. */
        private fun wideHeader(usual: Float, pill: Float, gap: Float): Block {
            val v = views(R.layout.widget_header)
            val owner = face.owner
            val drawn = mark(v)
            val timed = face.stamp?.let { textWidth(it.text, quiet) + STAMP + GAP } ?: 0f
            val title = titleSize(face, wide - drawn.first - pill - timed)
            val label = min(usual, textWidth(face.label, title, isBold = true))
            var room = wide - drawn.first - pill
            // The name is where the pattern is gone; without a time the far side is empty.
            var words = near(drawn.first + pill + label)
            pill(v)
            v.say(R.id.widget_label, face.label, title, WidgetInk.TEXT)
            val stamp = face.stamp
            if (stamp != null) {
                val context = face.context.takeIf { it.isNotEmpty() }?.let { textWidth(it, quiet) + GAP + 2f } ?: 0f
                val long = !small && label + context + textWidth(stamp.long, quiet) + STAMP + GAP <= room
                val time = stamp(v, stamp, if (long) stamp.long else stamp.text)
                room -= time + GAP
                words = 0f..time
            }
            if (!small) {
                listOfNotNull(face.longContext, face.context.takeIf { it.isNotEmpty() })
                    .firstOrNull { label + GAP + textWidth(it, quiet) + 2f <= room }
                    ?.let { v.say(R.id.widget_context, it, quiet, WidgetInk.MUTED) }
            }
            if (owner != null) v.say(R.id.widget_owner, owner.line, quiet, WidgetInk.SECONDARY)
            v.pad(R.id.widget_header, bottom = gap)
            val lines = textHeight(face.label, TITLE * text, isBold = true) + (owner?.let { textHeight(it.line, quiet) } ?: 0f)
            return Block(v, max(if (owner == null) SIGN else LOGO, lines) + gap, words = words, draw = { drawn.second() })
        }

        /** In a small widget the time goes to a second line, beside whose numbers these are, so neither is cut short. */
        private fun smallHeader(label: Float, pill: Float): Block {
            val v = views(R.layout.widget_header_small)
            val owner = face.owner
            val first = pill + label + STAMP
            val mark = if (owner == null) SIGN + GAP else LOGO + GAP
            val marked = max(if (pill > 0) pill + STAMP else first, smallOwnerWidth()) + mark <= wide
            val drawn = if (marked) mark(v) else 0f to {}
            if (!marked) v.setViewVisibility(R.id.widget_sign, View.GONE)
            pill(v)
            // On air, the mark says what the widget is of.
            val named = first + drawn.first <= wide || pill == 0f
            v.say(R.id.widget_label, if (named) face.label else "", titleSize(face, wide - STAMP - drawn.first), WidgetInk.TEXT)
            face.stamp?.let { stamp(v, it, if (owner == null && textWidth(it.long, quiet) + drawn.first <= wide) it.long else it.text) }
            v.sayAny(R.id.widget_owner, owner?.line, quiet, WidgetInk.SECONDARY)
            val height = max(if (marked) mark - GAP else 0f, smallHeaderLines())
            val gap = gapToList(tall - height)
            v.pad(R.id.widget_header, bottom = gap)
            return Block(v, height + gap, draw = { drawn.second() })
        }

        /** A list starts right under it, and would look like its third line. One line alone needs the room [under] it itself. */
        private fun gapToList(under: Float): Float {
            val isList = face.shape == Shape.LINES && face.lines.isNotEmpty() && face.headline == null
            return if (isList && under > 2 * MOST_LINE) 5f else 0f
        }

        /** The second line, with the least of a name that says whose the numbers are. */
        private fun smallOwnerWidth(): Float {
            val owner = face.owner ?: return 0f
            return min(textWidth(owner.line, quiet), LEAST_NAME) + (face.stamp?.let { textWidth(it.text, quiet) + GAP } ?: 0f)
        }

        private fun smallHeaderLines(): Float = textHeight(face.label, TITLE * text, isBold = true) +
            if (face.owner == null && face.stamp == null) 0f else textHeight(face.label, quiet)

        /** The widget's sign, or the channel's logo: the width it takes, and how it is drawn. */
        private fun mark(v: RemoteViews): Pair<Float, () -> Unit> {
            val owner = face.owner
            if (owner == null) {
                v.sign(R.id.widget_sign, signOf(face.sign), WidgetInk.SIGN)
                return SIGN + GAP to {}
            }
            v.setViewVisibility(R.id.widget_sign, View.GONE)
            v.setViewVisibility(R.id.widget_logo, View.VISIBLE)
            return LOGO + GAP to {
                val picture = pictures.of(owner.picture)
                v.picture(R.id.widget_logo) { dark -> drawing.logo(picture, avatarInitial(owner.name).ifEmpty { "?" }, LOGO, dark) }
            }
        }

        private fun pill(v: RemoteViews) {
            val said = face.onAir ?: return
            v.setViewVisibility(R.id.widget_pill, View.VISIBLE)
            v.color(R.id.widget_pill_ground, "setColorFilter", WidgetInk.LIVE)
            v.say(R.id.widget_pill_text, said, PILL * text, WidgetInk.ON_LIVE)
        }

        /** When the numbers are from, always, and the sign to refresh them, or of what is the matter. */
        private fun stamp(v: RemoteViews, stamp: WidgetFace.Stamp, said: String): Float {
            val fresh = stamp.sign == Sign.CLOCK
            val ink = if (fresh) WidgetInk.MUTED else WidgetInk.SECONDARY
            v.say(R.id.widget_stamp, said, quiet, ink)
            v.sign(R.id.widget_stamp_sign, if (fresh) R.drawable.widget_sign_refresh else signOf(stamp.sign), ink)
            return textWidth(said, quiet) + STAMP
        }

        // Figures

        private fun figures(): Sequence<List<Block>> = sequence {
            val sizes = if (large) {
                listOf(44f, 38f, 32f)
            } else if (small) {
                listOf(38f, 34f, 30f, 26f)
            } else {
                listOf(40f, 36f, 32f, 28f, 24f)
            }
            val rows = face.stats.chunked(columns)
            // The number gives up some of its size before a part is left out; then the last parts go first.
            val parts = sequenceOf(rows, if (small) rows else rows.map { row -> row.map { it.copy(note = null) } }) +
                (rows.size - 1 downTo 0).asSequence().map(rows::take)
            if (spares) {
                for (size in sizes.take(3)) yield(figures(size * text, rows, withChart = true))
            }
            for (withChart in if (spares) listOf(false) else listOf(true, false)) {
                for (shown in parts) {
                    for (size in sizes) yield(figures(size * text, shown, withChart))
                }
            }
            yield(listOf(headline(SMALLEST_NUMBER * text)))
            yield(listOf(headline(SMALLEST_NUMBER)))
        }

        private val spares = face.spares && !large

        private val columns get() = if (small) {
            1
        } else if (large && face.stats.size == 4) {
            2
        } else {
            3
        }

        private fun figures(size: Float, rows: List<List<Stat>>, withChart: Boolean): List<Block> = buildList {
            add(headline(size))
            if (small) face.aside?.let(::change)?.let(::add)
            val chart = face.chart?.takeIf { withChart }
            if (chart != null) {
                add(chart(chart, if (large) 72f else 30f, top = if (small) 6f else 8f))
                if (!small && !spares) add(axis(chart))
            } else if (rows.isNotEmpty()) {
                add(space(4f))
            }
            addAll(rows(rows, underChart = chart != null))
        }

        private fun rows(rows: List<List<Stat>>, underChart: Boolean): List<Block> = when {
            rows.isEmpty() -> emptyList()
            small -> listOf(rule(if (underChart) 7f else 0f)) + rows.flatten().map(figures::line)
            else -> rows.flatMap { row -> listOf(rule(if (underChart) 9f else 0f), figures.row(row, columns)) }
        }

        /** Without [captioned] what it is compared with stands alone, and the screen reader has the words. */
        private fun headline(size: Float, captioned: Boolean = true): Block {
            val v = views(R.layout.widget_headline)
            val head = face.headline ?: return Block(v, 0f)
            val aside = beside(captioned)
            val room = wide - (aside?.let(::asideWidth) ?: 0f)
            val after = head.after.trim(' ', '\u00A0')
            // What follows the number gives way first: the number is what the widget is for.
            var lesser = if (after.length > 3) 0.46f else 0.55f
            fun total(s: Float, l: Float) =
                textWidth(head.number, s, true) + if (after.isEmpty()) 0f else 5f + textWidth(after, s * l, true)
            while (total(size, lesser) > room && lesser > 0.34f) lesser -= 0.04f
            var fitted = size
            while (total(fitted, lesser) > room && fitted > 12f) fitted -= 1f
            v.say(R.id.widget_number, head.number, fitted, if (head.alert) WidgetInk.BAD else WidgetInk.TEXT)
            if (after.isNotEmpty()) {
                v.say(R.id.widget_after, after, fitted * lesser, WidgetInk.MUTED)
                v.pad(
                    R.id.widget_after,
                    start = if (head.after.first().isWhitespace()) 3f else 0f,
                    bottom = dots(after, fitted * lesser)
                )
            }
            val own = max(textHeight(head.number, fitted, isBold = true), textHeight(after, fitted * lesser, isBold = true))
            val high = max(own, beside(v, aside))
            val row = max(own, high - ASIDE_GAP)
            val hang = if (face.shape == Shape.LINES) (pushed(aside, fitted) + own - row).coerceAtLeast(0f) else 0f
            v.pad(R.id.widget_headline, top = 4f, bottom = hang)
            return Block(v, max(high, row + hang) + 4f, words = wordsBy(aside, total(fitted, lesser)))
        }

        private fun beside(captioned: Boolean): WidgetFace.Aside? {
            val aside = face.aside.takeUnless { small }
            return if (captioned) aside else aside?.copy(caption = "")
        }

        /** How far down a number of [size] goes to stand on the line of the words beside it; its row does not grow by itself. */
        private fun pushed(aside: WidgetFace.Aside?, size: Float): Float {
            if (aside == null) return 0f
            val caption = if (aside.caption.isEmpty()) 0f else ascent(asideCaption, isBold = false)
            val line = textHeight(aside.figure, asideFigure, isBold = true) + caption
            return (line - ascent(size, isBold = true)).coerceAtLeast(0f)
        }

        /** Words of [width] that begin on the side of the name, as [Block.words] counts. */
        private fun near(width: Float) = (wide - width).coerceAtLeast(0f)..wide

        /** Where the pattern gives way beside a number of [width]: to what it is compared with, or to the number alone. */
        private fun wordsBy(aside: WidgetFace.Aside?, width: Float) = if (aside == null) near(width) else 0f..asideWidth(aside)

        private val asideFigure = 16f * text
        private val asideCaption = 12f * text

        private fun asideWidth(aside: WidgetFace.Aside): Float {
            val figure = textWidth(aside.figure, asideFigure, isBold = true) + if (aside.sign == Sign.NONE) 0f else 16f
            return max(figure, textWidth(aside.caption, asideCaption)) + 14f
        }

        /** What the number is compared with, on the opposite side: the height it takes. */
        private fun beside(v: RemoteViews, aside: WidgetFace.Aside?): Float {
            if (aside == null) return 0f
            v.setViewVisibility(R.id.widget_aside, View.VISIBLE)
            v.say(R.id.widget_aside_figure, aside.figure, asideFigure, inkOf(aside.tone))
            if (aside.sign != Sign.NONE) v.sign(R.id.widget_aside_sign, signOf(aside.sign), inkOf(aside.tone))
            // The figure stands on the number's line by this one, so it stays, with no height of its own, when there is nothing to say.
            v.say(R.id.widget_aside_caption, aside.caption, if (aside.caption.isEmpty()) 1f else asideCaption, WidgetInk.MUTED)
            return textHeight(aside.figure, asideFigure, isBold = true) + textHeight(aside.caption, asideCaption) + ASIDE_GAP
        }

        /** What the number is compared with, under it in a small widget. */
        private fun change(aside: WidgetFace.Aside): Block? {
            var plain = plain
            var quiet = quiet
            val figure = { if (aside.figure.isEmpty()) 0f else textWidth(aside.figure, plain, isBold = true) + 24f }
            val fits = { figure() + textWidth(aside.caption, quiet) <= wide }
            if (aside.named) {
                while (!fits() && quiet > LEAST_NAMED) {
                    plain -= 0.5f
                    quiet -= 0.5f
                }
                if (!fits()) return null
            }
            val v = views(R.layout.widget_change)
            if (aside.sign != Sign.NONE) v.sign(R.id.widget_change_sign, signOf(aside.sign), inkOf(aside.tone))
            v.sayAny(R.id.widget_change_figure, aside.figure, plain, inkOf(aside.tone))
            // Half a caption says nothing: without its room the change stands alone, and the screen reader has the words.
            if (fits()) {
                v.say(R.id.widget_change_caption, aside.caption, quiet, WidgetInk.MUTED)
            } else {
                v.setViewVisibility(R.id.widget_change_caption, View.GONE)
            }
            return Block(v, max(textHeight(aside.figure, plain, isBold = true), textHeight(aside.caption, quiet)))
        }

        private fun chart(chart: WidgetFace.Chart, least: Float, top: Float): Block {
            val v = views(R.layout.widget_chart)
            val head = chart.top?.let { textHeight(it, quiet) + 2f } ?: 0f
            chart.top?.let { v.say(R.id.widget_chart_top, it, quiet, WidgetInk.MUTED) }
            v.pad(R.id.widget_chart_box, top = top)
            return Block(v, least + top + head, stretches = true, words = null) { high ->
                v.picture(R.id.widget_chart) { dark -> drawing.chart(chart, wide, min(high - top, MOST_CHART), head, dark) }
            }
        }

        private fun axis(chart: WidgetFace.Chart): Block {
            val v = views(R.layout.widget_axis)
            v.say(R.id.widget_axis_from, chart.from, quiet, WidgetInk.MUTED)
            v.say(R.id.widget_axis_to, chart.to, quiet, WidgetInk.SECONDARY)
            val keyed = chart.average != null || chart.before != null
            val left = wide - textWidth(chart.from, quiet) - textWidth(chart.to, quiet) - 16f
            val middle = chart.middle?.takeIf { textWidth(it, quiet) + (if (keyed) 24f else 0f) <= left }
            if (middle != null) {
                v.say(R.id.widget_axis_middle, middle, quiet, WidgetInk.MUTED)
                if (keyed) {
                    v.setViewVisibility(R.id.widget_axis_key, View.VISIBLE)
                    v.picture(R.id.widget_axis_key) { dark -> drawing.key(average = chart.before == null, dark) }
                }
            } else if (face.shape == Shape.LINES) {
                // An empty text has the height of its own size, which would push the list down.
                v.setViewVisibility(R.id.widget_axis_middle, View.GONE)
            }
            v.pad(R.id.widget_axis, top = 4f)
            return Block(v, max(textHeight(chart.from, quiet), textHeight(chart.to, quiet)) + 4f)
        }

        // Words

        private fun message(message: WidgetFace.Message): Sequence<List<Block>> = sequence {
            for (said in MESSAGES) {
                val lines = said.lines
                val v = views(R.layout.widget_message)
                var height = 0f
                if (said.sign) {
                    v.sign(R.id.widget_message_sign, signOf(message.sign), WidgetInk.SIGN)
                    height += 30f
                } else {
                    v.setViewVisibility(R.id.widget_message_sign, View.GONE)
                }
                val title = said.title * text
                v.say(R.id.widget_message_title, message.title, title, WidgetInk.TEXT)
                height += textHeight(message.title, title, wide, isBold = true, lines = 2)
                var longest = textWidth(message.title, title, isBold = true)
                if (lines > 0) {
                    v.say(R.id.widget_message_body, message.body, plain, WidgetInk.SECONDARY)
                    v.setInt(R.id.widget_message_body, "setMaxLines", lines)
                    height += textHeight(message.body, plain, wide, lines = lines) + 3f
                    longest = max(longest, textWidth(message.body, plain))
                } else {
                    v.setViewVisibility(R.id.widget_message_body, View.GONE)
                }
                if (said.button && message.button != null) {
                    v.color(R.id.widget_button_ground, "setColorFilter", WidgetInk.BUTTON)
                    v.say(R.id.widget_button_text, message.button, plain, WidgetInk.ON_BUTTON)
                    height += textHeight(message.button, plain, isBold = true) + 26f
                } else {
                    v.setViewVisibility(R.id.widget_message_button, View.GONE)
                }
                yield(
                    listOf(
                        space(
                            if (said.sign) {
                                8f
                            } else if (lines > 0) {
                                3f
                            } else {
                                0f
                            }
                        ),
                        Block(v, height, words = near(longest)),
                        space(0f)
                    )
                )
            }
        }

        // Videos

        private fun top(): Sequence<List<Block>> = sequence {
            for (lines in if (large) listOf(2, 1) else listOf(1)) {
                for (count in face.clips.size downTo if (large && lines == 2) LEAST_CLIPS else 1) {
                    yield(face.clips.take(count).map { row(it, lines) })
                }
            }
        }

        private fun row(clip: Clip, lines: Int): Block {
            val v = views(R.layout.widget_clip)
            val title = 13.5f * text
            // Every row has the room of a full title, so the pictures stand at even steps.
            val words = textHeight("A\nB".take(2 * lines - 1), title, lines = lines) + (lines * foot(clip.title, title)) / lines +
                textHeight(clip.note.orEmpty(), quiet) + 1f
            clip.tap?.let { taps.onWidget(v, R.id.widget_clip, it) }
            v.setContentDescription(R.id.widget_clip, listOfNotNull(clip.title, clip.note).joinToString(if (rtl) "\u060C " else ", "))
            words(v, clip, title, lines)
            return Block(v, max(words, if (large) 44f else 34f) + (if (large) 6f else 3f), stretches = true) { step ->
                thumb(v, clip, min(step - (if (large) 7f else 4f), if (large) 60f else 48f))
            }
        }

        private fun words(v: RemoteViews, clip: Clip, title: Float, lines: Int) {
            v.say(R.id.widget_clip_title, clip.title, title, if (clip.hidden) WidgetInk.SECONDARY else WidgetInk.TEXT)
            v.setInt(R.id.widget_clip_title, "setMaxLines", lines)
            v.sayAny(R.id.widget_clip_note, clip.note, quiet, WidgetInk.MUTED)
        }

        private fun latest(): Sequence<List<Block>> = sequence {
            val pictures = if (large) listOf(84f, 68f) else listOf(80f, 68f, 56f, 46f, 38f)
            for (parts in LatestParts.entries) {
                if (!large && parts != LatestParts.ALL) continue
                for (high in pictures) {
                    val rest = if (large) details(parts) else listOf(space(0f), figures.row(face.stats, 3))
                    for (lines in listOf(3, 2, 1)) yield(listOf(video(high, lines)) + rest)
                }
            }
            yield(listOf(video(38f, 1)))
            yield(listOf(video(28f, 1, noted = false)))
        }

        private fun video(high: Float, lines: Int, noted: Boolean = true): Block {
            val clip = face.clips.first().let { if (noted) it else it.copy(note = null) }
            val v = views(R.layout.widget_video)
            val title = (if (large) 15f else 14f) * text
            words(v, clip, title, lines)
            v.pad(R.id.widget_clip, top = 3f)
            val beside = wide - high * WIDE_PICTURE - 12f
            val words = textHeight(clip.title, title, beside, lines = lines) + textHeight(clip.note.orEmpty(), quiet) + 2f
            return Block(v, max(high, words) + 3f) { thumb(v, clip, high) }
        }

        /** Under the video in a large widget: how it is doing, its days, and what the days add up to. */
        private fun details(parts: LatestParts): List<Block> = buildList {
            add(figures.row(face.stats.take(3), 3))
            val chart = face.chart
            if (parts != LatestParts.TOTALS && chart != null) {
                add(rule(9f))
                section(face.chartTitle, face.chartSpan)?.let(::add)
                add(chart(chart, 40f, top = 6f))
                add(axis(chart))
            } else {
                add(space(0f))
            }
            if (parts != LatestParts.TOTALS_AND_CHART) add(figures.row(face.stats.drop(3), 2))
        }

        private fun section(title: String?, span: String?): Block? {
            if (title == null) return null
            val v = views(R.layout.widget_section)
            v.say(R.id.widget_section_title, title, quiet, WidgetInk.TITLE)
            v.sayAny(R.id.widget_section_span, span, quiet, WidgetInk.MUTED)
            v.pad(R.id.widget_section, top = 9f)
            return Block(v, textHeight(title, quiet, isBold = true) + 9f)
        }

        // Audience

        private fun audience(): Sequence<List<Block>> = sequence {
            val row = textHeight(face.groups.first().rows.first().name, plain) + 3f
            val most = face.groups.maxOf { it.rows.size }
            // The whole of every group, then fewer rows of each, then fewer groups.
            for (groups in face.groups.size downTo 1) {
                val shown = face.groups.take(groups)
                for (rows in most downTo 2) yield(groups(shown, rows, row))
            }
        }

        private fun groups(shown: List<WidgetFace.Group>, most: Int, step: Float): List<Block> {
            val rows = shown.flatMap { it.rows.take(most) }
            val names = min(wide * 0.36f, rows.maxOf { textWidth(it.name, plain) } + 2f)
            val values = rows.maxOf { textWidth(it.value, plain, true) } + 2f
            val notes = rows.maxOf { textWidth(it.note, quiet) } + 2f
            val bar = (wide - names - values - notes - 28f).coerceAtLeast(20f)
            return shown.flatMap { group ->
                val title = if (face.groups.size > 1) section(group.title, null) else null
                listOfNotNull(title) + group.rows.take(most).map { row ->
                    val v = views(R.layout.widget_row)
                    v.say(R.id.widget_row_name, row.name, plain, WidgetInk.SECONDARY)
                    v.setInt(R.id.widget_row_name, "setWidth", px(names))
                    v.say(R.id.widget_row_note, row.note, quiet, WidgetInk.MUTED)
                    v.setInt(R.id.widget_row_note, "setWidth", px(notes))
                    v.say(R.id.widget_row_value, row.value, plain, WidgetInk.TEXT)
                    v.setInt(R.id.widget_row_value, "setWidth", px(values))
                    Block(v, step, stretches = true) { v.picture(R.id.widget_row_bar) { dark -> drawing.bar(row.share, bar, dark) } }
                }
            }
        }

        // Lines

        /** A list alone, or a figure with a meter or a chart, more figures and a list under it. */
        private fun lines(): Sequence<List<Block>> = sequence {
            val most = face.lines.size
            if (face.headline == null) {
                for (count in most downTo 1) yield(list(count, emptyList()))
                return@sequence
            }
            val sizes = when (face.size) {
                WidgetSize.SMALL -> listOf(36f, 30f, 25f)
                WidgetSize.MEDIUM -> listOf(36f, 30f, 25f)
                WidgetSize.LARGE -> listOf(40f, 34f, 28f)
            }
            yieldAll(spares(sizes.first() * text))
            for (parts in lineParts) {
                for (count in most downTo min(most, LEAST_LINES * face.columns)) {
                    for (size in sizes) yield(list(count, above(size * text, parts)))
                }
            }
            // Then a list of one, and none.
            for (count in min(most, LEAST_LINES * face.columns) - 1 downTo 0) {
                for (parts in lineParts) for (size in sizes) yield(list(count, above(size * text, parts)))
            }
            // How much is used says more than what the number is compared with.
            val meter = face.meter?.takeIf { small }
            if (meter != null) for (size in sizes) yield(list(0, listOf(headline(size * text), meter(meter, wide))))
            val least = listOf(SMALLEST_NUMBER * text, SMALLEST_NUMBER, LEAST_NUMBER, LEAST_NUMBER - 3f)
            for (captioned in listOf(true, false)) least.forEach { yield(listOf(headline(it, captioned))) }
        }

        /** The figure at its full [size] with something more under it, where there is something. */
        private fun spares(size: Float): Sequence<List<Block>> {
            if (!small || (face.spare.isEmpty() && face.line == null)) return emptySequence()
            // The words belong to the line above them: they stand alone only where there is none.
            val counts = (face.spare.size downTo min(1, face.spare.size)).asSequence()
            return counts.flatMap { sequenceOf(it to 8f, it to 5f) }.map { (count, gap) ->
                val above = above(size, LineParts.ALL)
                above + spare(count, room - above.sumOf { it.height.toDouble() }.toFloat(), gap)
            }
        }

        /** What a taller small widget says [gap] under its figure: the first [count] lines share the [left] height, then the words. */
        private fun spare(count: Int, left: Float, gap: Float): List<Block> {
            val title = face.line?.let { words(it, quiet, WidgetInk.MUTED, lines = 2, top = if (count > 0) 0f else 6f) }
            val top = rule(gap)
            val rows = Lines(face.spare.take(count), 1, wide).under(left - top.height - (title?.height ?: 0f) - ROUNDING)
            return listOf(top) + rows + listOfNotNull(title) + space(0f)
        }

        /** Everything over the list. */
        private fun above(size: Float, parts: LineParts): List<Block> = buildList {
            add(headline(size))
            face.headlineNote?.takeIf {
                parts < LineParts.NO_NOTE
            }?.let { add(words(it, quiet, WidgetInk.MUTED, lines = if (small) 2 else 1)) }
            if (small) face.aside?.let(::change)?.let(::add)
            face.meter?.let { add(meter(it, wide)) }
            val chart = face.chart?.takeIf { parts < LineParts.NO_CHART }
            if (chart != null) {
                // A strip says the same at any height: it leaves the room to the list.
                val isLow = chart.strip.isNotEmpty() && face.lines.isNotEmpty()
                add(if (isLow) strip(chart, wide) else chart(chart, if (large) 48f else 22f, top = 7f))
                if (!small && parts < LineParts.NO_AXIS) add(axis(chart))
            }
            if (face.stats.isEmpty() || parts >= LineParts.NO_STATS) return@buildList
            val columns = parts.statColumns
            addAll(
                if (columns == null) {
                    rows(listOf(face.stats), underChart = chart != null)
                } else {
                    val left = room - sumOf { it.height.toDouble() }.toFloat()
                    Lines(face.stats.map { WidgetFace.Line(it.label, it.value) }, columns, wide).ruled(left)
                }
            )
        }

        /** The parts to try, from the fullest; figures as lines only where they are all there is under the number. */
        private val lineParts = LineParts.entries.filter {
            it.statColumns == null || (!small && face.chart == null && face.lines.isEmpty() && face.stats.size == 2)
        }

        /** [above] with the first [count] lines under it; without a chart they share the room, as far as they still read as one list. */
        private fun list(count: Int, above: List<Block>): List<Block> {
            if (count == 0) return if (above.any { it.stretches }) above else above + space(0f)
            val shown = face.lines.kept(count)
            val beside = Lines(shown, face.columns, wide)
            val columns = if (beside.isTight) 1 else face.columns
            val list = if (beside.isTight) Lines(shown, 1, wide) else beside
            val steps = (count + columns - 1) / columns
            val head = if (above.isEmpty()) emptyList() else listOfNotNull(rule(8f), section(face.linesTitle, null))
            val top = above + head
            val least = list.all.maxOf(list::height) + LINE_GAP
            // As much as `fits` leaves free: a list that filled all of it would lose a line for nothing.
            val left = room - top.sumOf { it.height.toDouble() }.toFloat() - ROUNDING
            // Whole pixels, so that what is rounded off the lines does not add up to a cut one.
            val step = if (top.any { it.stretches }) least else whole((left / steps).coerceIn(least, max(least, list.most)))
            val rows = (0 until steps).map { row -> Block(list.row(list.all.filterIndexed { i, _ -> i % steps == row }, step), step) }
            return top + rows + if (top.any { it.stretches }) emptyList() else listOf(space(0f))
        }

        // Live

        private fun live(): Sequence<List<Block>> = sequence {
            val sizes = if (small) listOf(38f, 32f, 26f) else listOf(42f, 36f, 30f, 24f)
            for (withNote in listOf(true, false)) {
                for (lines in listOf(2, 1)) {
                    for (size in sizes) yield(live(size * text, lines, withNote && !small))
                }
            }
            yield(listOfNotNull(face.headline?.let { headline(24f) }, face.headlineNote?.let { words(it, quiet, WidgetInk.MUTED) }))
        }

        private fun live(size: Float, lines: Int, withNote: Boolean): List<Block> = buildList {
            if (face.headline != null) add(headline(size))
            face.headlineNote?.let { add(words(it, plain, WidgetInk.MUTED)) }
            if (small) face.aside?.let(::change)?.let(::add)
            add(space(4f))
            if (!small) add(rule())
            face.line?.let { add(words(it, 14f * text, WidgetInk.TEXT, lines, top = 6f)) }
            if (withNote) face.note?.let { add(words(it, quiet, WidgetInk.MUTED, top = 2f)) }
        }

        private fun words(value: String, size: Float, ink: WidgetInk, lines: Int = 1, top: Float = 0f): Block {
            val v = views(R.layout.widget_text)
            v.say(R.id.widget_text, value, size, ink)
            v.setInt(R.id.widget_text, "setMaxLines", lines)
            v.pad(R.id.widget_text, top = top, bottom = if (face.shape == Shape.LINES) dots(value, size) else 0f)
            return Block(v, textHeight(value, size, wide, lines = lines) + top)
        }
    }

    private fun strip(chart: WidgetFace.Chart, wide: Float): Block {
        val v = views(R.layout.widget_strip)
        v.picture(R.id.widget_strip) { dark -> drawing.chart(chart, wide, STRIP, 0f, dark) }
        v.pad(R.id.widget_strip_box, top = 7f)
        return Block(v, STRIP + 7f, words = null)
    }

    private fun skeleton(wide: Float): Block {
        val v = views(R.layout.widget_chart)
        v.pad(R.id.widget_chart_box, top = 12f)
        return Block(v, 40f, stretches = true, words = null) { high ->
            v.picture(R.id.widget_chart) { dark -> drawing.skeleton(wide, min(high - 12f, MOST_CHART), dark) }
        }
    }

    private fun thumb(v: RemoteViews, clip: Clip, high: Float) {
        val picture = pictures.of(clip.picture)
        v.picture(R.id.widget_thumb) { dark -> drawing.thumb(picture, high * WIDE_PICTURE, high, dark) }
        if (picture == null) v.sign(R.id.widget_thumb_sign, signOf(if (clip.hidden) Sign.LOCK else Sign.FILM), WidgetInk.SIGN)
    }

    private fun meter(meter: WidgetFace.Meter, wide: Float): Block {
        val v = views(R.layout.widget_meter)
        v.picture(R.id.widget_meter) { dark -> drawing.bar(meter.share, wide, dark, meter.alert) }
        v.pad(R.id.widget_meter_box, top = 7f)
        return Block(v, WidgetDrawing.BAR + 7f, words = null)
    }

    /** What a message says when there is less and less room: the sign goes first, the title never. */
    private data class Said(val sign: Boolean, val button: Boolean, val lines: Int, val title: Float)

    /** What a list's widget leaves out when there is less and less room: each leaves out what those before it do. */
    private enum class LineParts(
        /** The figures are lines, in this many columns. */
        val statColumns: Int? = null
    ) {
        ALL,
        NO_AXIS,
        STAT_LINES(1),
        STATS_BESIDE(2),
        NO_STATS,
        NO_CHART,
        NO_NOTE
    }

    private enum class LatestParts { ALL, TOTALS_AND_CHART, TOTALS }

    private fun inkOf(tone: Tone) = when (tone) {
        Tone.GOOD -> WidgetInk.GOOD
        Tone.BAD -> WidgetInk.BAD
        Tone.QUIET -> WidgetInk.SECONDARY
    }

    @DrawableRes
    private fun signOf(sign: Sign): Int = when (sign) {
        Sign.UP -> R.drawable.widget_sign_up
        Sign.DOWN -> R.drawable.widget_sign_down
        Sign.LEVEL, Sign.NONE -> R.drawable.widget_sign_level
        Sign.CLOCK -> R.drawable.widget_sign_clock
        Sign.OFFLINE -> R.drawable.widget_sign_offline
        Sign.WARNING -> R.drawable.widget_sign_warning
        Sign.KEY -> R.drawable.widget_sign_key
        Sign.CHANNEL -> R.drawable.widget_sign_channel
        Sign.LOCK -> R.drawable.widget_sign_lock
        Sign.FILM -> R.drawable.widget_sign_film
        Sign.RANK -> R.drawable.widget_sign_rank
        Sign.GLOBE -> R.drawable.widget_sign_globe
        Sign.AIR -> R.drawable.widget_sign_air
        Sign.EYE -> R.drawable.widget_sign_eye
        Sign.PEOPLE -> R.drawable.widget_sign_people
        Sign.WATCH -> R.drawable.widget_sign_watch
        Sign.GRID -> R.drawable.widget_sign_grid
        Sign.BELL -> R.drawable.widget_sign_bell
        Sign.PULSE -> R.drawable.widget_sign_pulse
        Sign.JOBS -> R.drawable.widget_sign_jobs
        Sign.WAVE -> R.drawable.widget_sign_wave
        Sign.CARD -> R.drawable.widget_sign_card
        Sign.GAUGE -> R.drawable.widget_sign_gauge
        Sign.MAIL -> R.drawable.widget_sign_mail
    }

    private companion object {
        /** Pictures no finer than this: the launcher takes only so many bytes for one widget. */
        const val FINEST = 3f

        /** `widget_shape`'s corner, inside the edge. */
        const val CORNER = 21f
        val EVERYWHERE = 0f..ONE_LINE
        const val SMALLEST_TEXT = 0.9f
        const val LARGEST_TEXT = 1.3f
        const val ONE_LINE = 4_000f
        const val SIGN = 18f
        const val LOGO = 30f
        const val GAP = 8f
        const val STAMP = 19f
        const val ASIDE_GAP = 2f

        /** The smallest words a figure that needs its name is shown in. */
        const val LEAST_NAMED = 10f

        /** The smallest a name gets rather than being cut. */
        const val LEAST_WORDS = 9f
        const val LEAST_IN_COLUMNS = 11f
        const val LEAST_SIGNED = 7.5f
        const val TITLE = 14f
        const val PILL = 11.5f
        const val STAT = 18f
        const val SMALLEST_NUMBER = 24f
        const val LEAST_NUMBER = 18f
        const val ROUNDING = 2f
        const val LEAST_NAME = 56f
        const val LEAST_CLIPS = 4
        const val LEAST_LINES = 2

        /** `widget_strip`'s height. */
        const val STRIP = 26f
        const val LINE_GAP = 4f
        const val MOST_LINE = 36f
        const val MOST_SHARE = 60f
        const val LINE_SIGN = 19f
        const val LINE_SIGN_HEIGHT = 13f
        const val LINE_CHANGE = 20f

        /** A share's bar and the space over it. */
        const val LINE_BAR = 10f
        const val COLUMN_GAP = 18f

        /** A name that takes no more than this part of a line is never cut for what stands beside it. */
        const val SHORT_NAME = 0.62f
        const val ARABIC_FOOT = 0.2f
        const val LINE_SPACING = 1.12f

        val MESSAGES = listOf(
            Said(sign = true, button = true, lines = 4, title = 15f),
            Said(sign = false, button = true, lines = 4, title = 15f),
            Said(sign = false, button = true, lines = 2, title = 15f),
            Said(sign = false, button = false, lines = 3, title = 15f),
            Said(sign = false, button = false, lines = 0, title = 15f),
            Said(sign = false, button = false, lines = 0, title = 11f)
        )

        /** Texts with a padding of their own, on a ground. */
        val PADDED = setOf(R.id.widget_pill_text, R.id.widget_button_text)
        const val STAT_GAP = 7f
        const val MOST_CHART = 260f
        const val WIDE_PICTURE = 16f / 9
    }
}
