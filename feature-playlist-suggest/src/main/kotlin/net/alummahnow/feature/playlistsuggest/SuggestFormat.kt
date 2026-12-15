package net.alummahnow.feature.playlistsuggest

import androidx.compose.runtime.Composable
import java.time.Duration
import java.time.Instant
import net.alummahnow.core.bridge.playlistsuggest.SuggestionSummary
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.compactCount
import net.alummahnow.design.format.joinMeta

/** "12 videos" / «١٢ مرئيًا»; a thousand and up is compact («ألف مرئي», "1K videos"): never grouped. */
@Composable
fun videoCountLabel(count: Long): String {
    val quantity = count.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
    return if (count >= COMPACT_FROM) {
        aunPlural(R.plurals.pls_video_count, quantity, compactCount(count, beforeNoun = true))
    } else {
        aunPlural(R.plurals.pls_video_count, quantity, quantity)
    }
}

/** "12 videos · Numbers 1–12" / «١٢ مرئيًا، الأرقام ١–١٢». */
@Composable
fun suggestionMeta(summary: SuggestionSummary): String = joinMeta(
    videoCountLabel(summary.memberCount),
    summary.numbers?.let { aunString(R.string.pls_number_range, it.first, it.last) }
)

/** "Last checked 2 hours ago" / «آخر بحث قبل ساعتين», or "Not checked yet". */
@Composable
fun lastCheckedLabel(iso: String?, now: Instant): String {
    val at = iso?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: return aunString(R.string.pls_never_checked)
    val seconds = Duration.between(at, now).seconds.coerceAtLeast(0)
    val ago = when {
        seconds < MINUTE -> return aunString(R.string.pls_last_checked, aunString(R.string.pls_just_now))
        seconds < HOUR -> (seconds / MINUTE).toInt().let { aunPlural(R.plurals.pls_minutes, it, it) }
        seconds < DAY -> (seconds / HOUR).toInt().let { aunPlural(R.plurals.pls_hours, it, it) }
        else -> (seconds / DAY).toInt().let { aunPlural(R.plurals.pls_days, it, it) }
    }
    return aunString(R.string.pls_last_checked, aunString(R.string.pls_ago, ago))
}

private const val COMPACT_FROM = 1_000L
private const val MINUTE = 60L
private const val HOUR = 3_600L
private const val DAY = 86_400L
