package net.alummahnow.design.format

/** A piece of user-written text: plain words, a time in the video ("12:34", "1:02:03") or a web address. */
sealed interface TextPiece {
    val value: String

    data class Plain(override val value: String) : TextPiece

    /** A time that seeks the player to [seconds] (the website's `comment-timestamps.ts`). */
    data class Time(override val value: String, val seconds: Long) : TextPiece

    data class Link(override val value: String) : TextPiece
}

/**
 * Splits comments and descriptions the website's way: `h:mm:ss`, `m:ss` or `mm:ss` that is not part of a longer number
 * or word becomes a [TextPiece.Time] (only up to [maxSeconds] when known), and `http(s)://` addresses become
 * [TextPiece.Link] (trailing punctuation stays text).
 */
object TextLinks {
    // The website's TIMESTAMP regex: h:mm:ss or m:ss / mm:ss, not inside a longer number or word.
    private val TIMESTAMP = Regex("""(?<![\w:])(?:(\d{1,2}):)?(\d{1,2}):(\d{2})(?![\d:])""")
    private val URL = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE)
    private const val TRAILING = ".,;:!?)]}'\"»،؛"
    private const val SECONDS_PER_MINUTE = 60
    private const val SECONDS_PER_HOUR = 3600
    private const val MAX_FIELD = 59

    /** Seconds for a matched time, or null when a field is out of range (the website's `timestampToSeconds`). */
    fun seconds(hours: String?, minutes: String, seconds: String): Long? {
        val h = hours?.toLongOrNull() ?: 0
        val m = minutes.toLong()
        val s = seconds.toLong()
        if (s > MAX_FIELD) return null
        if (hours != null && m > MAX_FIELD) return null
        return h * SECONDS_PER_HOUR + m * SECONDS_PER_MINUTE + s
    }

    private data class Hit(val start: Int, val end: Int, val piece: TextPiece)

    fun split(text: String, maxSeconds: Long? = null, times: Boolean = true, links: Boolean = true): List<TextPiece> {
        val hits = mutableListOf<Hit>()
        if (links) hits += linkHits(text)
        if (times) hits += timeHits(text, maxSeconds, hits.toList())
        if (hits.isEmpty()) return listOf(TextPiece.Plain(text))
        val out = mutableListOf<TextPiece>()
        var at = 0
        hits.sortedBy { it.start }.forEach { hit ->
            if (hit.start > at) out += TextPiece.Plain(text.substring(at, hit.start))
            out += hit.piece
            at = hit.end
        }
        if (at < text.length) out += TextPiece.Plain(text.substring(at))
        return out
    }

    private fun linkHits(text: String): List<Hit> = URL.findAll(text).mapNotNull { m ->
        val url = m.value.trimEnd { it in TRAILING }
        if (url.length > "https://".length) Hit(m.range.first, m.range.first + url.length, TextPiece.Link(url)) else null
    }.toList()

    /** Times outside [links], and not past [maxSeconds] when the length is known. */
    private fun timeHits(text: String, maxSeconds: Long?, links: List<Hit>): List<Hit> = TIMESTAMP.findAll(text).mapNotNull { m ->
        val (h, mm, ss) = m.destructured
        val value = seconds(h.ifEmpty { null }, mm, ss)
        val insideLink = links.any { m.range.first < it.end && m.range.last >= it.start }
        val tooLate = maxSeconds != null && maxSeconds > 0 && value != null && value > maxSeconds
        if (value == null || insideLink || tooLate) null else Hit(m.range.first, m.range.last + 1, TextPiece.Time(m.value, value))
    }.toList()
}
