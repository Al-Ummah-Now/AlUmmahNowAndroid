package net.alummahnow.core.bridge.studio

import java.text.Normalizer
import java.util.Locale

/**
 * The rules for tags, the same in every app and on the server: how typed or pasted text becomes tags, when two tags are
 * the same one, and how long and how many they can be. Nothing here cuts a tag; what can't be added is left to the box.
 */
object TagRules {
    /** Longest tag, in UTF-16 units, as the server counts them. */
    const val MAX_LENGTH = 50

    /** Most tags a video or a stream has, and most in one bulk edit. */
    const val MAX_COUNT = 30

    /** One tag found in a text, and where it is written there (its hash included). */
    data class Piece(val tag: String, val start: Int, val end: Int)

    /**
     * The tags of [text] in order, doubles included. Commas, semicolons, tabs and new lines separate; a space does not.
     * A hash at the start, or after a space or a separator, starts a tag; in such a tag `_` stands for a space.
     */
    fun pieces(text: String): List<Piece> {
        val out = mutableListOf<Piece>()
        var start = 0
        fun close(end: Int) {
            val raw = text.substring(start, end)
            // An invisible mark can stand before the hash; it is on its own then, and was dropped already
            val tag = clean(if (raw.firstOrNull()?.let(::isHash) == true) raw.drop(1).replace('_', ' ') else raw)
            if (key(tag).isNotEmpty()) out += Piece(tag, start, end)
        }
        text.indices.forEach { i ->
            if (isSeparator(text[i])) {
                close(i)
                start = i + 1
            } else if (startsWithHash(text, i)) {
                close(i)
                start = i
            }
        }
        close(text.length)
        return out
    }

    fun parse(text: String): List<String> = pieces(text).map { it.tag }

    /** Whether a tag ends, or another begins, at [index]. */
    fun isBoundary(text: String, index: Int): Boolean = isSeparator(text[index]) || startsWithHash(text, index)

    fun isSeparator(c: Char): Boolean = c in SEPARATORS

    private fun isHash(c: Char): Boolean = c == '#' || c == '\uFF03'

    private fun startsWithHash(text: String, index: Int): Boolean {
        if (!isHash(text[index])) return false
        var before = index - 1
        while (before >= 0 && isInvisible(text[before])) before--
        return before < 0 || isSeparator(text[before]) || text[before].isWhitespace() || startsWithHash(text, before)
    }

    /** Trims [tag]: no spaces, direction marks or other invisible characters at its ends, one space where it had more. */
    fun clean(tag: String): String {
        val trimmed = tag.trim { it.isWhitespace() || isInvisible(it) }
        return buildString(trimmed.length) {
            trimmed.forEach { c ->
                if (!c.isWhitespace()) {
                    append(c)
                } else if (!endsWith(' ')) {
                    append(' ')
                }
            }
        }
    }

    /** [tags] as they are kept and sent: trimmed, without empty ones and doubles. The first spelling stays. */
    fun list(tags: List<String>): List<String> = tags.map(::clean).filter { key(it).isNotEmpty() }.distinctBy(::key)

    /** What two tags are compared by: case, tashkeel, tatweel and invisible characters don't make another tag. */
    fun key(tag: String): String {
        val whole = Normalizer.normalize(tag, Normalizer.Form.NFC)
        return clean(whole.filterNot { it == TATWEEL || isTashkeel(it) || (isInvisible(it) && !it.isISOControl()) }).lowercase(Locale.ROOT)
    }

    fun tooLong(tag: String): Boolean = tag.length > MAX_LENGTH

    /** "ar" for a text with more Arabic letters than others, else "en". */
    fun languageOf(text: String): String {
        val letters = text.filter { it.isLetter() }
        val arabic = letters.count { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.ARABIC }
        return if (arabic * 2 > letters.length) "ar" else "en"
    }

    private fun isTashkeel(c: Char): Boolean = TASHKEEL.any { c in it }

    private fun isInvisible(c: Char): Boolean = c.isISOControl() || INVISIBLE.any { c in it }

    private const val TATWEEL = '\u0640'
    private const val SEPARATORS = ",\u060C;\u061B\t\n\r\u000B\u000C\u0085\u2028\u2029"
    private val TASHKEEL =
        listOf(
            '\u0610'..'\u061A',
            '\u064B'..'\u0652',
            '\u0656'..'\u065F',
            '\u0670'..'\u0670',
            '\u06D6'..'\u06DC',
            '\u06DF'..'\u06E8',
            '\u06EA'..'\u06ED'
        )

    /** Soft hyphen, direction marks, embeddings and isolates, zero-width characters, byte order mark. */
    private val INVISIBLE =
        listOf(
            '\u00AD'..'\u00AD',
            '\u061C'..'\u061C',
            '\u180E'..'\u180E',
            '\u200B'..'\u200F',
            '\u202A'..'\u202E',
            '\u2060'..'\u206F',
            '\uFEFF'..'\uFEFF'
        )
}
