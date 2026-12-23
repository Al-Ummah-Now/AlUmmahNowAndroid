package net.alummahnow.feature.studio.widgets

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToLong
import kotlin.math.sin
import net.alummahnow.core.bridge.studio.widgets.ChannelDays
import net.alummahnow.core.bridge.studio.widgets.ChannelSnapshot
import net.alummahnow.core.bridge.studio.widgets.WidgetAudience
import net.alummahnow.core.bridge.studio.widgets.WidgetChannel
import net.alummahnow.core.bridge.studio.widgets.WidgetDay
import net.alummahnow.core.bridge.studio.widgets.WidgetLatest
import net.alummahnow.core.bridge.studio.widgets.WidgetLive
import net.alummahnow.core.bridge.studio.widgets.WidgetPart
import net.alummahnow.core.bridge.studio.widgets.WidgetPeriod
import net.alummahnow.core.bridge.studio.widgets.WidgetSession
import net.alummahnow.core.bridge.studio.widgets.WidgetSnapshot
import net.alummahnow.core.bridge.studio.widgets.WidgetStream
import net.alummahnow.core.bridge.studio.widgets.WidgetVideo

/** Two made-up channels at a fixed time, in both languages. */
internal object WidgetFixture {
    val NOW: Instant = Instant.parse("2026-12-23T09:05:00Z")
    val ZONE: ZoneId = ZoneId.of("UTC")
    private val TODAY = LocalDate.of(2026, 12, 23)

    const val MADINAH = "11111111-1111-4111-8111-111111111111"
    const val JOURNEYS = "22222222-2222-4222-8222-222222222222"

    private val madinah = WidgetChannel(MADINAH, "Madinah Diaries", mapOf("ar" to "يوميات المدينة"), "logo:madinah")
    private val journeys = WidgetChannel(JOURNEYS, "Journeys Through Andalusia", mapOf("ar" to "رحلات الأندلس"), "logo:journeys")

    fun <T> part(value: T, at: Instant = NOW) = WidgetPart(value, at.toEpochMilli())

    fun days(count: Int, scale: Double): List<WidgetDay> = (0 until count).map { i ->
        val wave = 1 + 0.35 * sin(i * 0.8) + 0.2 * sin(i * 2.7) + 0.7 * i / (count - 1)
        val views = (scale * wave * if (i == count - 1) 0.45 else 1.0).roundToLong()
        WidgetDay(TODAY.minusDays(count - 1L - i).toString(), views, views / 18, views / 90, views / 70, views * 215)
    }

    private fun videos(first: Long) = listOf(
        "A walk around the Prophet's Mosque before dawn" to "جولة حول المسجد النبوي قبل الفجر",
        "The date markets of Madinah, from farm to stall" to "أسواق التمور في المدينة من المزرعة إلى البائع",
        "How the old quarter is being restored" to "كيف يُرمم الحي القديم",
        "A day with the volunteers at Quba" to "يوم مع المتطوعين في قباء",
        "Mount Uhud at sunset" to "جبل أحد عند الغروب",
        "Questions from the community, answered" to "أسئلة المجتمع وأجوبتها"
    ).mapIndexed { i, (en, ar) ->
        WidgetVideo(
            "video-$i",
            en,
            mapOf("ar" to ar),
            "thumb:$i",
            isPublic = i != 3,
            views = first * (10 - i) / 10 / (i + 1),
            averageViewSeconds = 318.0 - i * 31
        )
    }

    fun channel(scale: Double): ChannelSnapshot {
        val top = videos((scale * 9).roundToLong())
        val total = (scale * 34).roundToLong()
        val audience = WidgetAudience(
            total,
            shares(total, "home" to 38, "search" to 24, "up_next" to 17, "external" to 12, "channel" to 8, "unknown" to 1),
            shares(total, "SA" to 31, "EG" to 22, "ID" to 14, "GB" to 9, "other" to 24),
            mapOf("phone" to total * 71 / 100, "desktop" to total * 17 / 100, "tv" to total * 8 / 100, "tablet" to total * 4 / 100)
        )
        return ChannelSnapshot(
            numbers = part(ChannelDays(days(180, scale), (scale * 640).roundToLong(), (scale * 41).roundToLong(), 164)),
            top = WidgetPeriod.entries.associate { it.days to part(top) },
            audience = WidgetPeriod.entries.associate { it.days to part(audience) },
            latest = part(
                WidgetLatest(
                    top[0].copy(views = 0),
                    "2026-12-14T08:00:00Z",
                    views = (scale * 12.4).roundToLong(),
                    likes = (scale * 0.9).roundToLong(),
                    comments = (scale * 0.13).roundToLong(),
                    days = days(10, scale * 0.8),
                    watchSeconds = (scale * 12.4 * 260).roundToLong(),
                    averageViewSeconds = 260.0
                )
            ),
            live = part(
                WidgetLive(
                    next = WidgetStream(
                        "next",
                        "Evening walk through the old quarter",
                        isPrivate = false,
                        startsAt = "2026-12-24T17:30:00Z"
                    )
                )
            )
        )
    }

    fun one(): WidgetSnapshot = two().let { it.copy(channels = listOf(madinah), byChannel = it.byChannel - JOURNEYS) }

    fun two(): WidgetSnapshot = WidgetSnapshot(
        session = WidgetSession.SIGNED_IN,
        owner = "mark",
        channels = listOf(madinah, journeys),
        channelsAt = NOW.toEpochMilli(),
        openChannelId = MADINAH,
        byChannel = mapOf(MADINAH to channel(620.0), JOURNEYS to channel(94.0))
    )

    fun WidgetSnapshot.with(id: String = MADINAH, change: (ChannelSnapshot) -> ChannelSnapshot): WidgetSnapshot =
        copy(byChannel = byChannel + (id to change(byChannel.getValue(id))))

    val onAir = WidgetLive(
        WidgetStream("live", "Evening walk through the old quarter", isPrivate = false, startedAt = "2026-12-23T08:19:00Z", viewers = 312)
    )

    private fun shares(total: Long, vararg parts: Pair<String, Int>): Map<String, Long> =
        parts.associate { (name, percent) -> name to total * percent / 100 }
}
