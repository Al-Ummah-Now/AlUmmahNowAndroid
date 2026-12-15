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

/** The website's label for each listed zone ("Eastern Time (ET)", «التوقيت الشرقي (أمريكا)»). */
internal val TIMEZONE_LABELS: Map<String, Int> = mapOf(
    "America/New_York" to R.string.viewer_tz_america_new_york,
    "America/Chicago" to R.string.viewer_tz_america_chicago,
    "America/Denver" to R.string.viewer_tz_america_denver,
    "America/Los_Angeles" to R.string.viewer_tz_america_los_angeles,
    "America/Anchorage" to R.string.viewer_tz_america_anchorage,
    "Pacific/Honolulu" to R.string.viewer_tz_pacific_honolulu,
    "Europe/London" to R.string.viewer_tz_europe_london,
    "Europe/Paris" to R.string.viewer_tz_europe_paris,
    "Europe/Berlin" to R.string.viewer_tz_europe_berlin,
    "Europe/Rome" to R.string.viewer_tz_europe_rome,
    "Europe/Athens" to R.string.viewer_tz_europe_athens,
    "Europe/Moscow" to R.string.viewer_tz_europe_moscow,
    "Europe/Istanbul" to R.string.viewer_tz_europe_istanbul,
    "Asia/Dubai" to R.string.viewer_tz_asia_dubai,
    "Asia/Riyadh" to R.string.viewer_tz_asia_riyadh,
    "Asia/Kuwait" to R.string.viewer_tz_asia_kuwait,
    "Asia/Qatar" to R.string.viewer_tz_asia_qatar,
    "Asia/Bahrain" to R.string.viewer_tz_asia_bahrain,
    "Asia/Jerusalem" to R.string.viewer_tz_asia_jerusalem,
    "Asia/Amman" to R.string.viewer_tz_asia_amman,
    "Asia/Beirut" to R.string.viewer_tz_asia_beirut,
    "Asia/Karachi" to R.string.viewer_tz_asia_karachi,
    "Asia/Kolkata" to R.string.viewer_tz_asia_kolkata,
    "Asia/Dhaka" to R.string.viewer_tz_asia_dhaka,
    "Asia/Bangkok" to R.string.viewer_tz_asia_bangkok,
    "Asia/Singapore" to R.string.viewer_tz_asia_singapore,
    "Asia/Hong_Kong" to R.string.viewer_tz_asia_hong_kong,
    "Asia/Shanghai" to R.string.viewer_tz_asia_shanghai,
    "Asia/Tokyo" to R.string.viewer_tz_asia_tokyo,
    "Asia/Seoul" to R.string.viewer_tz_asia_seoul,
    "Africa/Cairo" to R.string.viewer_tz_africa_cairo,
    "Africa/Lagos" to R.string.viewer_tz_africa_lagos,
    "Africa/Johannesburg" to R.string.viewer_tz_africa_johannesburg,
    "Africa/Nairobi" to R.string.viewer_tz_africa_nairobi,
    "Australia/Sydney" to R.string.viewer_tz_australia_sydney,
    "Australia/Melbourne" to R.string.viewer_tz_australia_melbourne,
    "Australia/Perth" to R.string.viewer_tz_australia_perth,
    "Pacific/Auckland" to R.string.viewer_tz_pacific_auckland,
    "America/Sao_Paulo" to R.string.viewer_tz_america_sao_paulo,
    "America/Buenos_Aires" to R.string.viewer_tz_america_buenos_aires,
    "America/Bogota" to R.string.viewer_tz_america_bogota,
    "America/Santiago" to R.string.viewer_tz_america_santiago
)

/** A zone outside the list (one the profile already had): its city in [locale] from the platform's names. */
internal fun timezoneCity(zone: String, locale: Locale): String =
    runCatching { TimeZoneNames.getInstance(ULocale.forLocale(locale)).getExemplarLocationName(zone) }.getOrNull()
        ?.takeIf { it.isNotBlank() }
        ?: zone.substringAfterLast('/').replace('_', ' ')
