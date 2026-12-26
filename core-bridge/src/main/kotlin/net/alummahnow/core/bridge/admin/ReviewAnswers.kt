package net.alummahnow.core.bridge.admin

import java.time.Instant
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.alummahnow.core.bridge.admin.HttpReviewService.Companion.bool
import net.alummahnow.core.bridge.admin.HttpReviewService.Companion.instant
import net.alummahnow.core.bridge.studio.core.a
import net.alummahnow.core.bridge.studio.core.d
import net.alummahnow.core.bridge.studio.core.o
import net.alummahnow.core.bridge.studio.core.obj
import net.alummahnow.core.bridge.studio.core.s

// What people answer about a review (AlUmmahNow `apps/admin-api/src/lib/review/answers.ts`): whether each finding is right
// or wrong, what the check missed, and that it missed nothing. An answer never changes the video.

enum class FlagVerdict(val wire: String) { RIGHT("right"), WRONG("wrong") }

/** Who gave an answer, and when. */
data class AnsweredBy(
    val at: Instant?,
    val isMine: Boolean,
    private val name: String? = null,
    private val nameEn: String? = null,
    private val nameAr: String? = null
) {
    /** Null when the server does not know who it was. */
    fun name(language: String): String? = listOf(if (language == "ar") nameAr else nameEn, name).firstOrNull { !it.isNullOrEmpty() }
}

/** An answer about one finding. */
data class FlagAnswer(val verdict: FlagVerdict, val reason: String? = null, val by: AnsweredBy)

/** What a reviewer writes down of something the check missed. */
data class MissedDraft(val category: String? = null, val atMs: Long? = null, val note: String = "")

/** Something in the video that the check did not find. */
data class MissedFlag(val id: String, val category: String, val atMs: Long? = null, val note: String? = null, val by: AnsweredBy) {
    val draft: MissedDraft get() = MissedDraft(category, atMs, note.orEmpty())

    /** Where to start playing: a little before it, as for a finding. */
    val playMs: Long? get() = atMs?.let { (it - LEAD_MS).coerceAtLeast(0) }

    companion object {
        /** Child safety is not among them: it is told to a super admin. */
        val CATEGORIES = listOf(
            "sexual", "gore", "disturbing", "sexual_explicit_language", "hate", "sectarian_hate", "violent_extremism",
            "harassment", "charity_scam", "spam", "impersonation", "misinfo_health", "self_harm", "other"
        )
    }
}

/** The answers about a review as a whole; [clean] is who said that nothing was missed. */
data class ReviewAnswers(val missed: List<MissedFlag> = emptyList(), val clean: AnsweredBy? = null)

/** The list with [saved] in its old place, or first when it is new. */
fun List<MissedFlag>.with(saved: MissedFlag): List<MissedFlag> =
    if (any { it.id == saved.id }) map { if (it.id == saved.id) saved else it } else listOf(saved) + this

fun ReviewDetail.count(verdict: FlagVerdict): Int = findings.count { it.answer?.verdict == verdict }

val ReviewDetail.unanswered: Int get() = findings.count { it.answer == null }

/** "Nothing was missed" can be said of a video the check let through, once. */
val ReviewDetail.mayBeClean: Boolean
    get() = answers != null && item.route == "approve" && answers.clean == null && answers.missed.isEmpty()

/** What the server keeps of a reason or a note. */
const val LONGEST_ANSWER = 500

/** The bodies and answers of the routes above. */
internal object AnswerJson {
    fun verdict(findings: List<String>?, verdict: FlagVerdict?, reason: String?): JsonObject = buildJsonObject {
        put("findings", findings?.let { ids -> JsonArray(ids.map(::JsonPrimitive)) } ?: JsonPrimitive("all"))
        put("answer", verdict?.wire?.let(::JsonPrimitive) ?: JsonNull)
        if (!reason.isNullOrBlank()) put("reason", reason.trim().take(LONGEST_ANSWER))
    }

    fun missed(category: String, draft: MissedDraft): JsonObject = buildJsonObject {
        put("category", category)
        put("atMs", draft.atMs?.let(::JsonPrimitive) ?: JsonNull)
        draft.note.trim().takeIf { it.isNotEmpty() }?.let { put("note", it.take(LONGEST_ANSWER)) }
    }

    fun by(o: JsonObject) = AnsweredBy(
        at = instant(o.s("answered_at")),
        isMine = o.bool("answered_by_me"),
        name = o.s("answered_by_name"),
        nameEn = o.s("answered_by_name_en"),
        nameAr = o.s("answered_by_name_ar")
    )

    /** Null for no answer, and for one this app does not know. */
    fun answer(o: JsonObject?): FlagAnswer? {
        val verdict = FlagVerdict.entries.firstOrNull { it.wire == o?.s("answer") }
        return if (o == null || verdict == null) null else FlagAnswer(verdict, o.s("reason"), by(o))
    }

    fun missed(o: JsonObject) = MissedFlag(o.s("id").orEmpty(), o.s("category") ?: "other", o.d("at_ms")?.toLong(), o.s("note"), by(o))

    /** Null from a server that takes no answers: it does not count them. */
    fun whole(detail: JsonObject): ReviewAnswers? = detail.o("answers")?.let {
        ReviewAnswers(detail.a("missed").mapNotNull { m -> m.obj()?.let(::missed) }, detail.o("clean")?.let(::by))
    }
}
