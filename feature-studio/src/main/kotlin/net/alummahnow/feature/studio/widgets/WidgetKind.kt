package net.alummahnow.feature.studio.widgets

import android.util.SizeF
import androidx.annotation.StringRes
import net.alummahnow.core.bridge.studio.widgets.WidgetNeed
import net.alummahnow.core.bridge.studio.widgets.WidgetPeriod
import net.alummahnow.feature.studio.R
import net.alummahnow.widgets.WidgetFace
import net.alummahnow.widgets.WidgetFace.Shape
import net.alummahnow.widgets.WidgetFace.Sign
import net.alummahnow.widgets.WidgetSize

/** The widgets, in the order of the picker and of the Widgets page. */
enum class WidgetKind(
    @param:StringRes val label: Int,
    @param:StringRes val about: Int,
    val sign: Sign,
    val shape: Shape,
    val need: WidgetNeed,
    /** The smallest and the largest layout it has. */
    val smallest: WidgetSize,
    val largest: WidgetSize
) {
    CHANNEL(
        R.string.studio_widget_kind_channel,
        R.string.studio_widget_about_channel,
        Sign.CHANNEL,
        Shape.FIGURES,
        WidgetNeed.NUMBERS,
        WidgetSize.SMALL,
        WidgetSize.LARGE
    ),
    VIEWS(
        R.string.studio_widget_kind_views,
        R.string.studio_widget_about_views,
        Sign.EYE,
        Shape.FIGURES,
        WidgetNeed.NUMBERS,
        WidgetSize.SMALL,
        WidgetSize.LARGE
    ),
    SUBSCRIBERS(
        R.string.studio_widget_kind_subscribers,
        R.string.studio_widget_about_subscribers,
        Sign.PEOPLE,
        Shape.FIGURES,
        WidgetNeed.NUMBERS,
        WidgetSize.SMALL,
        WidgetSize.MEDIUM
    ),
    WATCH_TIME(
        R.string.studio_widget_kind_watch,
        R.string.studio_widget_about_watch,
        Sign.WATCH,
        Shape.FIGURES,
        WidgetNeed.NUMBERS,
        WidgetSize.SMALL,
        WidgetSize.MEDIUM
    ),
    LATEST(
        R.string.studio_widget_kind_latest,
        R.string.studio_widget_about_latest,
        Sign.FILM,
        Shape.CLIP,
        WidgetNeed.LATEST,
        WidgetSize.MEDIUM,
        WidgetSize.LARGE
    ),
    TOP(
        R.string.studio_widget_kind_top,
        R.string.studio_widget_about_top,
        Sign.RANK,
        Shape.CLIPS,
        WidgetNeed.TOP,
        WidgetSize.MEDIUM,
        WidgetSize.LARGE
    ),
    LIVE(
        R.string.studio_widget_kind_live,
        R.string.studio_widget_about_live,
        Sign.AIR,
        Shape.LIVE,
        WidgetNeed.LIVE,
        WidgetSize.SMALL,
        WidgetSize.MEDIUM
    ),
    AUDIENCE(
        R.string.studio_widget_kind_audience,
        R.string.studio_widget_about_audience,
        Sign.GLOBE,
        Shape.GROUPS,
        WidgetNeed.AUDIENCE,
        WidgetSize.MEDIUM,
        WidgetSize.LARGE
    );

    /** The latest video and the stream are what they are now; everything else is of a period. */
    val hasPeriod: Boolean get() = need != WidgetNeed.LATEST && need != WidgetNeed.LIVE

    /** The layout for a place of [width] by [height] dp. */
    fun sizeFor(width: Float, height: Float): WidgetSize = when {
        width < MEDIUM_WIDTH -> WidgetSize.SMALL
        height < LARGE_HEIGHT -> WidgetSize.MEDIUM
        else -> WidgetSize.LARGE
    }.coerceIn(smallest, largest)

    /** Its size in dp where nobody has given it one: in the picker and on the Widgets page. */
    val usual: SizeF get() = SizeF(if (smallest == WidgetSize.SMALL && this !in WIDE) 172f else 344f, 172f)

    /** The same cells on a taller phone, a little narrower so that it is also taken where they are just as tall. */
    val taller: SizeF get() = SizeF(usual.width - 12f, 208f)

    private companion object {
        val WIDE = setOf(CHANNEL, VIEWS)
        const val MEDIUM_WIDTH = 236f
        const val LARGE_HEIGHT = 300f
    }
}

@get:StringRes
val WidgetPeriod.label: Int
    get() = when (this) {
        WidgetPeriod.DAYS_7 -> R.string.studio_widget_period_7
        WidgetPeriod.DAYS_28 -> R.string.studio_widget_period_28
        WidgetPeriod.DAYS_90 -> R.string.studio_widget_period_90
    }

/** The pages of Studio a widget opens. */
sealed interface StudioTap : WidgetFace.Tap {
    data class Analytics(val channelId: String, val period: WidgetPeriod) : StudioTap
    data class Video(val channelId: String, val videoId: String) : StudioTap
    data class Live(val channelId: String) : StudioTap
}

/** What one placed widget shows: its own channel (null: the one open in Studio) and period. */
data class WidgetChoice(val channelId: String? = null, val period: WidgetPeriod = WidgetPeriod.DEFAULT)
