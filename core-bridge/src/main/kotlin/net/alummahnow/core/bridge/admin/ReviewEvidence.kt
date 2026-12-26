package net.alummahnow.core.bridge.admin

import java.text.Normalizer
import net.alummahnow.core.bridge.SafeInput
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

// What the review page says about each thing the check found: the words or the picture it is about, where they are,
// how sure the check was and which one held the video. The same rules as the web admin (AlUmmahNow
// `apps/admin-web/src/lib/review-flags.ts` and `lib/moderation/evidence.ts`) and the Apple Admin app.

/** A passage around the [words] a check marked in it; they are empty when the check did not name them. */
data class MarkedText(
    val before: String = "",
    val words: String = "",
    val after: String = "",
    /** Only the start of the passage was kept. */
    val isCut: Boolean = false
) {
    val whole: String get() = before + words + after

    companion object {
        /** Null when [words] are not in [text]. */
        fun of(text: String, words: String?): MarkedText? {
            val at = if (words.isNullOrEmpty()) -1 else text.indexOf(words)
            return if (at < 0) null else MarkedText(text.take(at), words.orEmpty(), text.drop(at + words.orEmpty().length))
        }

        /** Letters and numbers only: vowel marks, spaces and signs are no change. */
        private fun bare(text: String?): String =
            Normalizer.normalize(text.orEmpty(), Normalizer.Form.NFKC).lowercase().codePoints()
                .filter { Character.isLetterOrDigit(it) || Character.getType(it).toByte() in OTHER_NUMBERS }
                .toArray().let { String(it, 0, it.size) }

        /** It was found in another text than the one there [now]. Either may be only a part of the other. */
        fun wasChanged(checked: String?, now: String?): Boolean {
            val (a, b) = bare(checked) to bare(now)
            return a.isNotEmpty() && b.isNotEmpty() && b !in a && a !in b
        }

        private val OTHER_NUMBERS = setOf(Character.LETTER_NUMBER, Character.OTHER_NUMBER)
    }
}

/** Where in the video it is, in milliseconds; [play] is where to start playing. */
data class FlagMoment(val kind: Kind, val from: Long, val to: Long?, val play: Long) {
    enum class Kind {
        EXACT,
        ABOUT,

        /** Somewhere in the passage that was checked. */
        PASSAGE
    }
}

enum class Sureness { VERY, FAIRLY, UNSURE, WEAK }

val ReviewFinding.sureness: Sureness
    get() = when {
        score >= VERY_SURE -> Sureness.VERY
        score >= FAIRLY_SURE -> Sureness.FAIRLY
        score >= UNSURE -> Sureness.UNSURE
        else -> Sureness.WEAK
    }

/** The passage with the words the finding is about; null for a picture. */
val ReviewFinding.words: MarkedText?
    get() {
        val passage = text.orEmpty()
        return when {
            !quote.isNullOrEmpty() -> MarkedText.of(passage, quote) ?: MarkedText(words = quote)
            passage.isEmpty() -> null
            else -> MarkedText(passage, isCut = passage.length >= EXCERPT)
        }
    }

val ReviewFinding.moment: FlagMoment?
    get() {
        val from = atMs ?: return null
        val isSaid = source == "transcript"
        val to = endMs?.takeIf { isSaid && it > from }
        if (isSaid && quote.isNullOrEmpty()) return FlagMoment(FlagMoment.Kind.PASSAGE, from, to, from)
        val kind = if (isAboutTime) FlagMoment.Kind.ABOUT else FlagMoment.Kind.EXACT
        return FlagMoment(kind, from, to, (from - LEAD_MS).coerceAtLeast(0))
    }

val ReviewFinding.isAboutPicture: Boolean get() = source in PICTURES

/** The picture that was checked is a file of the review, read through [ReviewService.picture]. */
val ReviewFinding.isPictureStored: Boolean get() = mediaKey?.startsWith("review/") == true

/** The published picture that was checked, at one of the brand's own [hosts]; an address of anybody else is never asked for. */
fun ReviewFinding.publishedPicture(hosts: Set<String>): String? = mediaKey?.takeIf { key ->
    val url = key.takeIf(SafeInput::isSafeBrowserUrl)?.toHttpUrlOrNull()
    isAboutPicture && url != null && url.isHttps && url.port == HTTPS_PORT && url.host in hosts
}

/** The title, description or tags were changed after this was found in them. */
fun ReviewFinding.wasFoundInAnotherThan(subject: ReviewSubject?): Boolean {
    if (source != "metadata" || subject == null) return false
    val tags = subject.tags.joinToString(" ")
    val now = when (field) {
        "title" -> subject.title
        "description" -> subject.description
        "tags" -> tags
        // Without the field, the text is of the title, the description and the tags together.
        else -> return !quote.isNullOrEmpty() && MarkedText.wasChanged(quote, "${subject.title} ${subject.description} $tags")
    }
    return MarkedText.wasChanged(text ?: quote, now) || (!text.isNullOrEmpty() && now.isEmpty())
}

/** Covered until an audited "Show": what the item says, or a picture among the findings that is of that kind. */
val ReviewDetail.isSensitive: Boolean get() = item.isSensitive || findings.any { it.isAboutPicture && it.category in COVERED }

/**
 * The findings the hold rests on. The server names them; for a review from before it did, the strongest one of the kind the
 * hold was for. None when the check let it through, or held it for another reason.
 */
val ReviewDetail.decisive: Set<String>
    get() {
        if (item.route == "approve") return emptySet()
        val named = findings.filter { it.isDecisive == true }
        if (named.isNotEmpty()) return named.map { it.id }.toSet()
        // A recitation is not counted against a video.
        val counted = findings.filter { it.quranRef == null }
        fun strongest(isKind: (ReviewFinding) -> Boolean) = counted.filter(isKind).maxByOrNull(::weighted)
        val top = when (item.holdCause) {
            HoldCause.NSFW -> strongest { it.category in NSFW }
            HoldCause.ESCALATION -> strongest { it.category in ESCALATED } ?: strongest { it.category == "minor_present" }
            HoldCause.RISK -> strongest { weighted(it) > 0 }
            HoldCause.APPEAL, HoldCause.BUDGET, HoldCause.CHECK_FAILED, null -> null
        }
        return setOfNotNull(top?.id)
    }

/** What held it first, then through the video, then what has no time. */
val ReviewDetail.orderedFindings: List<ReviewFinding>
    get() {
        val first = decisive
        return findings.sortedWith(
            compareBy<ReviewFinding> { it.id !in first }.thenBy { it.atMs ?: Long.MAX_VALUE }.thenByDescending { it.score }
        )
    }

private fun weighted(finding: ReviewFinding): Double = finding.score * (WEIGHTS[finding.category] ?: OTHER_WEIGHT)

private const val VERY_SURE = 0.85
private const val FAIRLY_SURE = 0.6
private const val UNSURE = 0.3
private const val HTTPS_PORT = 443

/** An older check kept only this much of a passage. */
private const val EXCERPT = 500

/** The player starts a little before the words or the picture, so they are heard and seen in context. */
internal const val LEAD_MS = 3_000L
private val PICTURES = setOf("frame", "thumbnail", "image")

// What a category weighs (AlUmmahNow `packages/shared-types/src/video-review.ts`), for reviews that do not say which finding held them.
private val NSFW = setOf("sexual", "gore", "disturbing", "sexual_explicit_language", "S12")
private val ESCALATED = setOf("violent_extremism", "child_safety", "S4", "S1")

/** A picture of one of these stays covered until it is asked for. */
private val COVERED = NSFW + "minor_present"
private const val OTHER_WEIGHT = 0.6
private val WEIGHTS = mapOf(
    "sexual" to 1.0,
    "gore" to 1.0,
    "disturbing" to 0.8,
    "minor_present" to 0.0,
    "violent_extremism" to 1.0,
    "child_safety" to 1.0,
    "hate" to 0.9,
    "sectarian_hate" to 0.9,
    "harassment" to 0.7,
    "charity_scam" to 0.8,
    "spam" to 0.5,
    "impersonation" to 0.7,
    "misinfo_health" to 0.6,
    "self_harm" to 0.9,
    "sexual_explicit_language" to 1.0,
    "religious_authenticity" to 0.0
)
