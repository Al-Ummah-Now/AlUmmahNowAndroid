package net.alummahnow.core.bridge.studio.widgets

import net.alummahnow.core.bridge.studio.AnalyticsWindow

/** What the home screen widgets read, one method a request (two for [latest] and for a stream on air). */
interface WidgetSource {
    suspend fun channels(): List<WidgetChannel>

    /** [lifetime]: also count the channel's views since it began, which costs the server more. */
    suspend fun days(channelId: String, window: AnalyticsWindow, lifetime: Boolean): ChannelDays
    suspend fun audience(channelId: String, window: AnalyticsWindow): WidgetAudience

    /** The most watched videos of the window. */
    suspend fun top(channelId: String, window: AnalyticsWindow, limit: Int): List<WidgetVideo>
    suspend fun latest(channelId: String, window: AnalyticsWindow): WidgetLatest
    suspend fun live(channelId: String): WidgetLive
}
