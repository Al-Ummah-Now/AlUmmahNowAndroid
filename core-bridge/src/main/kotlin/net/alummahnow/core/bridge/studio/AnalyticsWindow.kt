package net.alummahnow.core.bridge.studio

import java.time.LocalDate
import java.time.ZoneId

/**
 * The calendar days a period covers, today included, as the web Studio's `rangeDates` counts them: a period ends on the
 * person's own today, so late in the evening in New York the chart still ends on that date while UTC is on the next one.
 * The Analytics page and the home screen widgets ask with the same window, so they show the same numbers.
 */
data class AnalyticsWindow(val from: LocalDate, val to: LocalDate, val zone: ZoneId) {
    /** The query parameters every analytics route takes. */
    fun params(): Map<String, String> = mapOf("dateFrom" to from.toString(), "dateTo" to to.toString(), "tz" to zone.id)

    companion object {
        /** The last [days] days up to and with [today]. */
        fun last(days: Int, today: LocalDate, zone: ZoneId): AnalyticsWindow =
            AnalyticsWindow(today.minusDays(days - 1L), today, zone)
    }
}
