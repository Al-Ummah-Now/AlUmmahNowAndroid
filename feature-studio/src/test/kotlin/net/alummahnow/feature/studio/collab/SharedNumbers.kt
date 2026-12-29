package net.alummahnow.feature.studio.collab

import java.time.LocalDate
import net.alummahnow.core.bridge.studio.DailyMetric
import net.alummahnow.core.bridge.studio.RetentionPoint
import net.alummahnow.core.bridge.studio.SharedAnalytics
import net.alummahnow.core.bridge.studio.widgets.WidgetAudience

/** Made-up numbers of one shared video: a full period, and a video nobody has watched yet. */
internal object SharedNumbers {
    private val end = LocalDate.of(2026, 12, 28)
    private val views = listOf(42L, 55, 61, 48, 70, 96, 120, 88, 74, 69, 81, 93, 140, 152) +
        listOf(110L, 98, 87, 91, 104, 133, 171, 149, 120, 112, 99, 105, 126, 84)
    private val titles = mapOf("en" to "Fiqh of Prayer", "ar" to "فقه الصلاة")

    private fun days(of: List<Long>) = of.mapIndexed { i, count ->
        DailyMetric(end.minusDays(of.size - 1L - i).toString(), count, count / 12, count / 40, 0, count * 190)
    }

    val full = SharedAnalytics(
        title = "Fiqh of Prayer",
        titleLocalized = titles,
        durationSeconds = 3_725.0,
        views = views.sum(),
        likes = 214,
        comments = 38,
        watchSeconds = 530_860,
        averageViewSeconds = 512.4,
        lifetimeViews = 48_200,
        daily = days(views),
        audience = WidgetAudience(
            views.sum(),
            mapOf("home" to 980L, "search" to 610, "channel" to 402, "external" to 215, "up_next" to 6, "unknown" to 565),
            mapOf("EG" to 940L, "SA" to 610, "US" to 388, "ID" to 240, "other" to 600),
            mapOf("phone" to 1_870L, "desktop" to 520, "tablet" to 208, "tv" to 160, "other" to 20)
        ),
        surfaces = mapOf("web" to 1_210L, "ios" to 640, "android" to 590, "embed" to 310, "other" to 28),
        languages = mapOf("ar" to 1_890L, "en" to 888),
        retention = List(20) { RetentionPoint(it, (1.0 - it * 0.031 - if (it > 3) 0.08 else 0.0)) },
        countedAt = "2026-12-28T10:00:00Z"
    )

    val new = SharedAnalytics("Fiqh of Prayer", titles, 3_725.0, daily = days(List(28) { 0L }))
}
