package net.alummahnow.core.bridge.studio

import java.text.Normalizer
import java.util.Locale
import kotlin.math.roundToInt

/** Why a file is likely the one a failed video was first uploaded from, strongest first (as Desktop's ReuploadMatchReason). */
enum class ReuploadMatchReason {
    /** The name and the file size the server kept are the same. */
    NAME_AND_SIZE,

    /** The file has the name the video was first uploaded with. */
    FILENAME,

    /** The file's name is the video's title (in any of its languages). */
    TITLE,

    /** Only the file size the server kept is the same. */
    SIZE
}

/** A file of a searched list, with how well it fits the video and the search (Desktop's ReuploadFileHit). */
data class ReuploadFileHit(val path: String, val size: Long, val folder: String, val score: Int, val reason: ReuploadMatchReason?)

/**
 * A picked file compared with the video it is meant for. Mobile pickers cannot be searched or filtered by name, so the
 * check comes after the pick: a file that does not look like the video's is warned about, never refused.
 */
data class ReuploadCheck(
    val reason: ReuploadMatchReason?,
    /** The server kept the original size and this file's is another. */
    val sizeDiffers: Boolean,
    /** The video's file name or title is known and this file's name is neither (its size does not vouch for it). */
    val nameDiffers: Boolean
) {
    /** Worth a warning before it is uploaded. */
    val warn: Boolean get() = sizeDiffers || nameDiffers
}

/**
 * Desktop's re-upload matching (AlUmmahNowDesktop `ReuploadFolderScanner.Key` and `ReuploadFileSearch`), shared word for
 * word so a file is judged the same on every platform: names compared as people write them (case, spacing,
 * punctuation, Arabic diacritics and tatweel, the forms of alef, ya, ta marbuta, hamza seats and kaf, Arabic and Persian
 * digits aside), files ranked by the original name, the title, the kept size, then the searched words and the title's.
 */
object ReuploadMatcher {
    /**
     * What to look for: the name the video was first uploaded with (without its extension), else its title in
     * [language], else its title.
     */
    fun lookFor(video: StudioVideo, language: String): String {
        video.originalFilename?.trim()?.takeIf { it.isNotEmpty() }?.let { name ->
            val stem = stemOf(name).trim()
            if (stem.isNotEmpty()) return stem
        }
        val title = video.titleLocalized[language]?.takeIf { it.isNotBlank() } ?: video.title
        return title.trim()
    }

    /** The original file name as the creator would see it (with its extension), or null when the API did not keep it. */
    fun originalName(video: StudioVideo): String? = video.originalFilename?.trim()?.takeIf { stemOf(it).isNotBlank() }

    /**
     * A name as it is compared: compatibility-normalized, lower case, without Arabic diacritics or tatweel, Arabic and
     * Persian digits as 0–9, every run of punctuation, symbols and spaces as one space, trimmed.
     */
    fun normalize(text: String?): String {
        if (text.isNullOrBlank()) return ""
        val s = Normalizer.normalize(text, Normalizer.Form.NFKC)
        val sb = StringBuilder(s.length)
        var space = false
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            i += Character.charCount(cp)
            val type = Character.getType(cp)
            if (type == Character.NON_SPACING_MARK.toInt() || type == Character.ENCLOSING_MARK.toInt() || cp == TATWEEL) continue
            val c = when (cp) {
                in ARABIC_ZERO..ARABIC_ZERO + 9 -> '0'.code + (cp - ARABIC_ZERO)
                in PERSIAN_ZERO..PERSIAN_ZERO + 9 -> '0'.code + (cp - PERSIAN_ZERO)
                else -> cp
            }
            if (Character.isLetterOrDigit(c)) {
                if (space && sb.isNotEmpty()) sb.append(' ')
                space = false
                sb.append(String(Character.toChars(c)).lowercase(Locale.ROOT))
            } else {
                space = true
            }
        }
        return sb.toString()
    }

    /**
     * A name as it is matched: [normalize], then the Arabic letters people write either way folded into one
     * (أ إ آ ٱ as ا, ى ی ئ as ي, ة as ه, ؤ as و, ک as ك), so «خطبة» finds «خطبه» and «إيمان» finds «ايمان».
     */
    fun key(text: String?): String {
        val s = normalize(text)
        if (s.isEmpty()) return s
        return buildString(s.length) {
            for (c in s) {
                append(
                    when (c) {
                        'أ', 'إ', 'آ', 'ٱ' -> 'ا'
                        'ى', 'ی', 'ئ' -> 'ي'
                        'ة' -> 'ه'
                        'ؤ' -> 'و'
                        'ک' -> 'ك'
                        else -> c
                    }
                )
            }
        }
    }

    /** The video's titles as they are matched (every language), blanks left out. */
    fun titlesOf(v: StudioVideo): Set<String> = (listOf(v.title) + v.titleLocalized.values).map(::key).filter { it.isNotEmpty() }.toSet()

    /** The searched words, as names are matched ([key]), each once. */
    fun words(query: String?): List<String> = key(query).split(' ').filter { it.isNotEmpty() }.distinct()

    /** Compares a picked file ([name] with its extension, [size] in bytes, 0 or less when unknown) with [video]. */
    fun check(video: StudioVideo, name: String, size: Long): ReuploadCheck {
        val stem = key(stemOf(name))
        val original = video.originalFilename?.takeIf { it.isNotBlank() }?.let { key(stemOf(it)) }.orEmpty()
        val titles = titlesOf(video)
        val byFilename = original.isNotEmpty() && stem == original
        val byTitle = stem.isNotEmpty() && stem in titles
        val known = video.fileSize?.takeIf { it > 0 }
        val bySize = known != null && size > 0 && known == size
        val sizeDiffers = known != null && size > 0 && known != size
        val nameKnown = original.isNotEmpty() || titles.isNotEmpty()
        val nameDiffers = nameKnown && !byFilename && !byTitle && !bySize
        return ReuploadCheck(reasonOf(byFilename, byTitle, bySize), sizeDiffers, nameDiffers)
    }

    /**
     * The files that fit [query], best first (Desktop's `ReuploadFileSearch.Rank`). An empty search lists every file. A
     * file fits when its name (or, for half as much, its folder's) has half the searched words at least, or when it is
     * likely the video's file (same name or size). Paths use `/`; [root] is the searched folder.
     */
    fun rank(files: List<Pair<String, Long>>, video: StudioVideo, query: String?, root: String? = null): List<ReuploadFileHit> {
        val target = Target(
            words = words(query),
            original = video.originalFilename?.takeIf { it.isNotBlank() }?.let { key(stemOf(it)) }.orEmpty(),
            titles = titlesOf(video),
            known = video.fileSize?.takeIf { it > 0 }
        )
        return files.mapNotNull { (path, size) -> hit(target, path, size, root) }.sortedWith { a, b ->
            val c = b.score.compareTo(a.score)
            if (c != 0) c else naturalCompare(fileNameOf(a.path), fileNameOf(b.path))
        }
    }

    /** What a file is compared with: the searched words and the video's name, titles and kept size. */
    private class Target(val words: List<String>, val original: String, val titles: Set<String>, val known: Long?) {
        val titleWords = titles.map { it.split(' ') }
    }

    /** One file's hit, or null when it does not fit. */
    private fun hit(t: Target, path: String, size: Long, root: String?): ReuploadFileHit? {
        val stem = key(stemOf(fileNameOf(path)))
        val folder = relativeFolder(root, path)
        val byFilename = t.original.isNotEmpty() && stem == t.original
        val byTitle = stem.isNotEmpty() && stem in t.titles
        val bySize = t.known == size
        val coverage = coverage(t.words, stem, key(folder))
        val likely = byFilename || byTitle || bySize
        // Half the searched words at least, so each word typed narrows the list; a likely file always stays
        if (t.words.isNotEmpty() && coverage < HALF && !likely) return null
        val score = (if (byFilename) SCORE_FILENAME else 0) + (if (byTitle) SCORE_TITLE else 0) + (if (bySize) SCORE_SIZE else 0) +
            (SCORE_COVERAGE * coverage).roundToInt() + (SCORE_TITLE_SHARE * titleShare(t.titleWords, stem)).roundToInt() +
            // A name that starts as searched comes before one that only has it
            (if (t.words.isNotEmpty() && stem.startsWith(t.words[0])) SCORE_STARTS else 0)
        return ReuploadFileHit(path, size, folder, score, reasonOf(byFilename, byTitle, bySize))
    }

    /** The share of the searched words found in the name (a folder's name counts for half). */
    private fun coverage(words: List<String>, stem: String, folderKey: String): Double {
        if (words.isEmpty()) return 0.0
        val found = words.sumOf { w ->
            when {
                stem.contains(w) -> 1.0
                folderKey.contains(w) -> HALF
                else -> 0.0
            }
        }
        return found / words.size
    }

    /** How much of a title the name has (its best language). */
    private fun titleShare(titleWords: List<List<String>>, stem: String): Double {
        val stemWords = stem.split(' ').filter { it.isNotEmpty() }.toSet()
        return titleWords.maxOfOrNull { t -> if (t.isEmpty()) 0.0 else t.count { it in stemWords } / t.size.toDouble() } ?: 0.0
    }

    private fun reasonOf(byFilename: Boolean, byTitle: Boolean, bySize: Boolean): ReuploadMatchReason? = when {
        (byFilename || byTitle) && bySize -> ReuploadMatchReason.NAME_AND_SIZE
        byFilename -> ReuploadMatchReason.FILENAME
        byTitle -> ReuploadMatchReason.TITLE
        bySize -> ReuploadMatchReason.SIZE
        else -> null
    }

    /** The file's folder from [root] ("" when it is right in it, the full folder when outside it). */
    fun relativeFolder(root: String?, path: String): String {
        val dir = path.substringBeforeLast('/', "")
        if (root.isNullOrEmpty()) return dir
        val base = root.trimEnd('/')
        return when {
            dir == base -> ""
            dir.startsWith("$base/") -> dir.removePrefix("$base/")
            else -> dir
        }
    }

    internal fun fileNameOf(path: String): String = path.substringAfterLast('/')

    /** A file name without its extension (".mp4"), as .NET's GetFileNameWithoutExtension. */
    internal fun stemOf(name: String): String {
        val file = fileNameOf(name)
        val dot = file.lastIndexOf('.')
        return if (dot > 0) {
            file.substring(0, dot)
        } else if (dot == 0) {
            ""
        } else {
            file
        }
    }

    /** Names in the order people expect: "part 2" before "part 10", case aside. */
    fun naturalCompare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                val si = i
                val sj = j
                while (i < a.length && a[i].isDigit()) i++
                while (j < b.length && b[j].isDigit()) j++
                val na = a.substring(si, i).trimStart('0')
                val nb = b.substring(sj, j).trimStart('0')
                if (na.length != nb.length) return na.length.compareTo(nb.length)
                val c = na.compareTo(nb)
                if (c != 0) return c
            } else {
                val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (c != 0) return c
                i++
                j++
            }
        }
        return (a.length - i).compareTo(b.length - j)
    }

    private const val TATWEEL = 0x0640
    private const val ARABIC_ZERO = 0x0660
    private const val PERSIAN_ZERO = 0x06F0
    private const val HALF = 0.5
    private const val SCORE_FILENAME = 2000
    private const val SCORE_TITLE = 1500
    private const val SCORE_SIZE = 1000
    private const val SCORE_COVERAGE = 400
    private const val SCORE_TITLE_SHARE = 200
    private const val SCORE_STARTS = 20
}
