package net.alummahnow.player.captions

/**
 * Where the caption font "With vowel marks" may draw.
 *
 * The font (Tashkeel Captions) adds vowel marks to plain Arabic as it draws it, and sometimes gets one wrong. In Quran
 * text a wrong mark is serious, so Quran text never reaches the font: these runs say which parts of a cue it draws, and
 * everything else keeps the usual caption font, with exactly the marks in the text.
 *
 * Quran text in a cue is:
 * - what stands between the Quran brackets ﴿ ﴾, as recognized verses are served, with the reference that follows. A
 *   bracket left open runs on into the next cues until it closes; one that never closes runs to the end of its cue.
 * - the whole cue, when it is credited to Quran Foundation or written with the Quran's own signs but has no brackets, or
 *   when its first bracket closes text that was never opened.
 *
 * The same rule and the same test lines are in the website (caption-vowel-marks.ts) and the other apps.
 */
object CaptionVowelMarks {
    /** [credited]: the cue came with Quran Foundation's credit, already taken off [text]. */
    data class Cue(val text: String, val credited: Boolean = false)

    fun isArabic(language: String?): Boolean = language?.split('-', '_')?.first().equals("ar", ignoreCase = true)

    /** The runs the font draws in each cue of an Arabic track, in the track's order. */
    fun runs(cues: List<Cue>): List<List<IntRange>> {
        val reader = Reader(lastClose = cues.indexOfLast { CLOSE in it.text })
        return cues.mapIndexed(reader::read)
    }

    /** Reads the cues in order. [lastClose]: the last one that closes a bracket; one left open after it never closes. */
    private class Reader(private val lastClose: Int) {
        /** Inside a verse. */
        private var open = false

        fun read(index: Int, cue: Cue): List<IntRange> {
            val bare = !open && firstBracket(cue.text) == null
            if (bare && (cue.credited || cue.text.any(::isQuranSign))) return emptyList()
            val runs = outsideBrackets(cue.text)
            if (index >= lastClose) open = false
            // Signs of the Quran outside the brackets too: which words they belong to is not known
            return runs.takeUnless { found -> found.any { run -> run.any { isQuranSign(cue.text[it]) } } }.orEmpty()
        }

        private fun outsideBrackets(text: String): List<IntRange> {
            val reversed = !open && firstBracket(text) == CLOSE
            val runs = mutableListOf<IntRange>()
            var at = 0
            while (at < text.length) {
                val next = text.indexOf(if (open) CLOSE else OPEN, at).let { if (it < 0) text.length else it }
                if (!open) runs += arabicRuns(text, at, next)
                if (next == text.length) break
                at = if (open) endOfReference(text, next + 1) else next + 1
                open = !open
            }
            return if (reversed) emptyList() else runs
        }
    }

    private fun firstBracket(text: String) = text.firstOrNull { it == OPEN || it == CLOSE }

    private const val OPEN = '\uFD3F'
    private const val CLOSE = '\uFD3E'

    /** Signs only the Quran's own spelling has: pause marks, small letters, alef wasla, open tanween. */
    private fun isQuranSign(c: Char) = c in '\u06D6'..'\u06ED' || c == '\u0671' || c in '\u08F0'..'\u08F3'

    private fun isArabicLetter(c: Char) =
        c in '\u0620'..'\u063F' || c in '\u0641'..'\u064A' || c in '\u066E'..'\u0670' || c in '\u0672'..'\u06D3'

    /** Other scripts and digits keep the caption's own font. */
    private fun isOther(c: Char) = c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c in '\u00C0'..'\u024F' || c in "<>&"

    private fun arabicRuns(text: String, from: Int, to: Int): List<IntRange> {
        val ends = (from until to).filter { isOther(text[it]) } + to
        var start = from
        return ends.mapNotNull { end ->
            val run = trimmed(text, start, end)
            start = end + 1
            run.takeIf { range -> range.any { isArabicLetter(text[it]) } }
        }
    }

    private fun trimmed(text: String, from: Int, to: Int): IntRange {
        var (start, end) = from to to
        while (start < end && text[start].isWhitespace()) start++
        while (end > start && text[end - 1].isWhitespace()) end--
        return start until end
    }

    /** The end of the `(…)` or `[…]` that follows a verse, or [from] when there is none. */
    private fun endOfReference(text: String, from: Int): Int {
        val start = (from until text.length).firstOrNull { text[it] != ' ' && text[it] != '\t' } ?: return from
        val close = when (text[start]) {
            '(' -> ')'
            '[' -> ']'
            else -> return from
        }
        val end = (start + 1 until text.length).firstOrNull { text[it] == text[start] || text[it] == close || text[it] == '\n' }
        return if (end != null && text[end] == close) end + 1 else from
    }
}
