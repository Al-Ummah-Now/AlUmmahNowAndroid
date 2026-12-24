package net.alummahnow.widgets

import android.util.SizeF

/** The room a kind of widget may have on a home screen, and the layout it gets there. */
interface WidgetCells {
    /** The smallest and the largest layout it has. */
    val smallest: WidgetSize
    val largest: WidgetSize

    /** Whether it is placed four cells wide although it also has a small layout. */
    val isWide: Boolean

    /** The layout for a place of [width] by [height] dp. */
    fun sizeFor(width: Float, height: Float): WidgetSize = when {
        width < MEDIUM_WIDTH -> WidgetSize.SMALL
        height < LARGE_HEIGHT -> WidgetSize.MEDIUM
        else -> WidgetSize.LARGE
    }.coerceIn(smallest, largest)

    /** Its size in dp where nobody has given it one: in the picker and on the app's page of widgets. */
    val usual: SizeF get() = SizeF(if (smallest == WidgetSize.SMALL && !isWide) 172f else 344f, 172f)

    /** The same cells on a taller phone, a little narrower so that it is also taken where they are just as tall. */
    val taller: SizeF get() = SizeF(usual.width - 12f, 208f)

    private companion object {
        const val MEDIUM_WIDTH = 236f
        const val LARGE_HEIGHT = 300f
    }
}
