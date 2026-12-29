package net.alummahnow.core.bridge.studio

import net.alummahnow.core.bridge.studio.widgets.WidgetAudience

/**
 * The numbers of one video that its channel shares with a channel credited on it: totals of that video only.
 * Every number is of the asked period, except [lifetimeViews].
 */
data class SharedAnalytics(
    val title: String,
    val titleLocalized: Map<String, String> = emptyMap(),
    val durationSeconds: Double? = null,
    val views: Long = 0,
    val likes: Long = 0,
    val comments: Long = 0,
    val watchSeconds: Long = 0,
    val averageViewSeconds: Double = 0.0,
    val lifetimeViews: Long = 0,
    val daily: List<DailyMetric> = emptyList(),
    val audience: WidgetAudience = WidgetAudience(),
    /** Views by app or site ("web", "ios", "embed", …). */
    val surfaces: Map<String, Long> = emptyMap(),
    /** Views by interface language. */
    val languages: Map<String, Long> = emptyMap(),
    /** Null while too few people watched to say anything. */
    val retention: List<RetentionPoint>? = null,
    /** ISO 8601: when views and watch time were last counted, where the server says so. */
    val countedAt: String? = null
) {
    fun localizedTitle(language: String): String = titleLocalized[language]?.takeIf { it.isNotBlank() } ?: title
}

/** The [share] (0 to 1) of those who started and still watch at the [bucket]th twentieth of the video. */
data class RetentionPoint(val bucket: Int, val share: Double) {
    /** Where in the video this is, 0 to 1. */
    val position: Double get() = bucket.toDouble() / BUCKETS

    private companion object {
        const val BUCKETS = 20
    }
}
