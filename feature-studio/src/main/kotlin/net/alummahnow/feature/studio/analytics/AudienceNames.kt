package net.alummahnow.feature.studio.analytics

import android.content.res.Resources
import java.util.Locale
import net.alummahnow.core.bridge.studio.widgets.WidgetAudience
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.displayLocale
import net.alummahnow.feature.studio.R

/** The names of the groups the server counts views by; one this app does not know is "Other", never its key. */
internal fun Resources.sourceName(key: String): String = getString(SOURCES[key] ?: R.string.studio_audience_other)

internal fun Resources.deviceName(key: String): String = getString(DEVICES[key] ?: R.string.studio_audience_other)

internal fun Resources.surfaceName(key: String): String = getString(SURFACES[key] ?: R.string.studio_audience_other)

internal fun Resources.countryName(code: String): String = when (code) {
    WidgetAudience.OTHER -> getString(R.string.studio_widget_other_countries)
    WidgetAudience.UNKNOWN -> getString(R.string.studio_widget_device_unknown)
    else -> named(code) { it.setRegion(code).build().getDisplayCountry(displayLocale()) }
}

internal fun Resources.languageName(code: String): String = when (code) {
    WidgetAudience.OTHER -> getString(R.string.studio_audience_other)
    WidgetAudience.UNKNOWN -> getString(R.string.studio_widget_device_unknown)
    else -> named(code) { it.setLanguage(code).build().getDisplayLanguage(displayLocale()) }
}

private fun named(code: String, name: (Locale.Builder) -> String): String =
    runCatching { name(Locale.Builder()) }.getOrNull()?.ifEmpty { null } ?: code

/** A row's share of the views; one with views never reads as 0%. */
internal fun Resources.shareLabel(row: WidgetAudience.Row): String = if (row.share < UNDER_ONE) {
    aunString(R.string.studio_widget_less_than, AunFormat.percent(ONE_PERCENT, displayLocale()))
} else {
    AunFormat.percent(row.share, displayLocale())
}

private const val ONE_PERCENT = 0.01
private const val UNDER_ONE = 0.005

private val SOURCES = mapOf(
    "home" to R.string.studio_widget_source_home,
    "search" to R.string.studio_widget_source_search,
    "subscriptions" to R.string.studio_widget_source_subscriptions,
    "channel" to R.string.studio_widget_source_channel,
    "playlist" to R.string.studio_widget_source_playlist,
    "up_next" to R.string.studio_widget_source_up_next,
    "explore" to R.string.studio_widget_source_explore,
    "library" to R.string.studio_widget_source_library,
    "notification" to R.string.studio_widget_source_notification,
    "embed" to R.string.studio_widget_source_embed,
    "external" to R.string.studio_widget_source_external,
    "direct" to R.string.studio_widget_source_direct,
    "unknown" to R.string.studio_widget_source_unknown
)
private val DEVICES = mapOf(
    "phone" to R.string.studio_widget_device_phone,
    "tablet" to R.string.studio_widget_device_tablet,
    "desktop" to R.string.studio_widget_device_desktop,
    "tv" to R.string.studio_widget_device_tv,
    "unknown" to R.string.studio_widget_device_unknown
)
private val SURFACES = mapOf(
    "web" to R.string.studio_surface_web,
    "embed" to R.string.studio_widget_source_embed,
    "ios" to R.string.studio_surface_ios,
    "ipados" to R.string.studio_surface_ipados,
    "macos" to R.string.studio_surface_macos,
    "android" to R.string.studio_surface_android,
    "android_tv" to R.string.studio_surface_android_tv,
    "apple_tv" to R.string.studio_surface_apple_tv,
    "windows" to R.string.studio_surface_windows,
    "linux" to R.string.studio_surface_linux,
    "tizen" to R.string.studio_surface_tizen,
    "admin" to R.string.studio_surface_admin,
    "api" to R.string.studio_surface_api,
    "bot" to R.string.studio_surface_bot,
    "unknown" to R.string.studio_widget_device_unknown
)
