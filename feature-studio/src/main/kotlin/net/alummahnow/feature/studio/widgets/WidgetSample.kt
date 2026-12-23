package net.alummahnow.feature.studio.widgets

import android.content.res.Resources
import java.time.Instant
import java.time.ZoneId
import kotlin.math.max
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
import net.alummahnow.design.format.aunString
import net.alummahnow.feature.studio.R

/**
 * Made-up figures for the system's widget picker and the Widgets page: what a widget looks like before it is placed. The
 * channel is "Your channel", the videos are numbered and the figures are plainly round.
 */
object WidgetSample {
    private const val CHANNEL = "sample"

    fun snapshot(res: Resources, now: Instant, zone: ZoneId = ZoneId.systemDefault()): WidgetSnapshot {
        val at = now.toEpochMilli()
        fun video(number: Int) =
            WidgetVideo("sample-$number", res.aunString(R.string.studio_widget_sample_video, number), isPublic = true)
        fun <T> part(value: T) = WidgetPart(value, at)
        val days = days(now, zone, 2 * WidgetPeriod.DAYS_90.days)
        val top = (1..6).map { video(it).copy(views = 6_000L - it * 800, averageViewSeconds = 360.0 - it * 30) }
        val audience = WidgetAudience(
            total = 10_000,
            sources = mapOf("home" to 4_000, "search" to 2_500, "external" to 2_000, "channel" to 1_000, "playlist" to 500),
            countries = mapOf("EG" to 4_000, "SA" to 3_000, "ID" to 2_000, "other" to 1_000),
            devices = mapOf("phone" to 7_000, "desktop" to 2_000, "tv" to 1_000)
        )
        val since = days.takeLast(6).map { it.copy(views = it.views / 4) }
        return WidgetSnapshot(
            session = WidgetSession.SIGNED_IN,
            channels = listOf(WidgetChannel(CHANNEL, res.getString(R.string.studio_widget_sample_channel))),
            channelsAt = at,
            openChannelId = CHANNEL,
            byChannel = mapOf(
                CHANNEL to ChannelSnapshot(
                    numbers = part(ChannelDays(days, totalViews = 100_000, totalSubscribers = 2_500, totalVideos = 20)),
                    top = WidgetPeriod.entries.associate { it.days to part(top) },
                    audience = WidgetPeriod.entries.associate { it.days to part(audience) },
                    latest = part(
                        WidgetLatest(
                            video(1),
                            publishedAt = now.minusSeconds(5 * SECONDS_IN_DAY).toString(),
                            views = 5_000,
                            likes = 300,
                            comments = 40,
                            days = since,
                            watchSeconds = 500 * 3_600,
                            averageViewSeconds = 360.0
                        )
                    ),
                    live = part(
                        WidgetLive(
                            WidgetStream(
                                "sample-live",
                                res.getString(R.string.studio_widget_sample_stream),
                                isPrivate = false,
                                startedAt = now.minusSeconds(40 * 60).toString(),
                                viewers = 100
                            )
                        )
                    )
                )
            )
        )
    }

    private fun days(now: Instant, zone: ZoneId, count: Int): List<WidgetDay> {
        val today = now.atZone(zone).toLocalDate()
        return (0 until count).map { i ->
            val wave = 1 + 0.25 * sin(i * 0.9) + 0.12 * sin(i * 2.3) + 0.8 * i / max(1, count - 1)
            val views = (400 * (if (i == count - 1) 0.5 else 1.0) * wave).roundToLong()
            WidgetDay(today.minusDays(count - 1L - i).toString(), views, views / 20, views / 100, views / 80, views * 300)
        }
    }

    private const val SECONDS_IN_DAY = 86_400L
}
