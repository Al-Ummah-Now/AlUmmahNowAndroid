package net.alummahnow.feature.viewer.profile

import android.icu.text.TimeZoneNames
import android.icu.util.ULocale
import androidx.annotation.StringRes
import java.util.Locale
import net.alummahnow.feature.viewer.R

/** The web's timezone list (`COMMON_TIMEZONES`), by region. */
internal enum class TimezoneRegion(@param:StringRes val title: Int, val zones: List<String>) {
    NORTH_AMERICA(
        R.string.viewer_tz_north_america,
        listOf("America/New_York", "America/Chicago", "America/Denver", "America/Los_Angeles", "America/Anchorage", "Pacific/Honolulu")
    ),
    EUROPE(
        R.string.viewer_tz_europe,
        listOf("Europe/London", "Europe/Paris", "Europe/Berlin", "Europe/Rome", "Europe/Athens", "Europe/Moscow", "Europe/Istanbul")
    ),
    MIDDLE_EAST(
        R.string.viewer_tz_middle_east,
        listOf("Asia/Dubai", "Asia/Riyadh", "Asia/Kuwait", "Asia/Qatar", "Asia/Bahrain", "Asia/Jerusalem", "Asia/Amman", "Asia/Beirut")
    ),
    ASIA(
        R.string.viewer_tz_asia,
        listOf(
            "Asia/Karachi", "Asia/Kolkata", "Asia/Dhaka", "Asia/Bangkok", "Asia/Singapore", "Asia/Hong_Kong", "Asia/Shanghai",
            "Asia/Tokyo", "Asia/Seoul"
        )
    ),
    AFRICA(R.string.viewer_tz_africa, listOf("Africa/Cairo", "Africa/Lagos", "Africa/Johannesburg", "Africa/Nairobi")),
    PACIFIC(R.string.viewer_tz_pacific, listOf("Australia/Sydney", "Australia/Melbourne", "Australia/Perth", "Pacific/Auckland")),
    SOUTH_AMERICA(
        R.string.viewer_tz_south_america,
        listOf("America/Sao_Paulo", "America/Buenos_Aires", "America/Bogota", "America/Santiago")
    );

    companion object {
        fun isListed(zone: String) = entries.any { zone in it.zones }
    }
}

/** A zone's city in [locale] ("Amman", «عمّان»), from the platform's time zone names. */
internal fun timezoneCity(zone: String, locale: Locale): String =
    runCatching { TimeZoneNames.getInstance(ULocale.forLocale(locale)).getExemplarLocationName(zone) }.getOrNull()
        ?.takeIf { it.isNotBlank() }
        ?: zone.substringAfterLast('/').replace('_', ' ')
