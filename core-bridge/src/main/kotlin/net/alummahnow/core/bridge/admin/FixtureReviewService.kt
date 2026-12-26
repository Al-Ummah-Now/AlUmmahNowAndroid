package net.alummahnow.core.bridge.admin

import android.util.Base64
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.alummahnow.core.bridge.CoreError

/**
 * The review queue in memory, for UI tests, screenshots and unit tests: no network, no real pushes, no AI.
 * The same items as the Apple app's `FixtureReviewService`.
 *
 * `fx-conflict` is always decided first by "Amina" (a version conflict); `fx-minor` only exists for seniors, as on
 * the server; `fx-recorded` has answers of another reviewer. Decisions move items to History
 * and can be undone while `undoUntil` has not passed.
 */
class FixtureReviewService(
    private val role: Role = Role.REVIEWER,
    private val now: () -> Instant = Instant::now
) : ReviewService,
    PushRegistrar {
    enum class Role { REVIEWER, SENIOR, VIEWER }

    private val lock = Mutex()
    private val open = mutableListOf<ReviewItem>()
    private val decided = mutableListOf<ReviewItem>()
    private val recorded = mutableListOf<ReviewItem>()
    private val passed = mutableListOf<ReviewItem>()
    private val answers = mutableMapOf<String, FlagAnswer>()
    private val whole = mutableMapOf<String, ReviewAnswers>()
    private var written = 0
    val reveals = mutableListOf<String>()
    val claims = mutableListOf<String>()
    val captures = mutableListOf<CaptureEvent>()
    val registeredInstalls = mutableMapOf<String, String>()

    @Volatile var offline = false

    init {
        val start = now()
        fun due(minutes: Long): Instant = start.plus(Duration.ofMinutes(minutes))
        open += listOf(
            ReviewItem(
                id = "fx-nsfw", subjectId = "v-nsfw", title = "Evening market walk", channelId = "c-1",
                channelName = "Old City Walks", channelTrust = "new", risk = 0.82, nsfw = true, holdCause = HoldCause.NSFW,
                topCategory = "sexual", slaDueAt = due(3), version = 1
            ),
            ReviewItem(
                id = "fx-risk", subjectId = "v-risk", title = "Charity drive update", channelId = "c-2",
                channelName = "Hope Relief", channelTrust = "trusted", risk = 0.41, holdCause = HoldCause.RISK,
                topCategory = "charity_scam", slaDueAt = due(12), version = 1, picturesChecked = 62, picturesSkipped = 5
            ),
            ReviewItem(
                id = "fx-conflict", subjectId = "v-conflict", title = "Ramadan recipes", channelId = "c-3",
                channelName = "Family Kitchen", channelTrust = "trusted", risk = 0.33, holdCause = HoldCause.RISK,
                topCategory = "misleading_metadata", slaDueAt = due(12), version = 1
            ),
            ReviewItem(
                id = "fx-appeal", subjectId = "v-appeal", status = "appealed", title = "Debate night", channelId = "c-4",
                channelName = "Campus Voices", channelTrust = "warned", risk = 0.55, holdCause = HoldCause.APPEAL,
                topCategory = "harassment", slaDueAt = due(25), version = 1
            )
        )
        if (role == Role.SENIOR) {
            open.add(
                0,
                ReviewItem(
                    id = "fx-minor", subjectId = "v-minor", title = "Swimming for beginners", channelId = "c-5",
                    channelName = "Sports Club", channelTrust = "new", risk = 0.7, escalate = true, minor = true,
                    holdCause = HoldCause.ESCALATION, topCategory = "minor_present", slaDueAt = due(5), version = 1
                )
            )
        }
        decided += ReviewItem(
            id = "fx-old", subjectId = "v-old", status = "approved", title = "Morning reminder", channelId = "c-2",
            channelName = "Hope Relief", risk = 0.2, holdCause = HoldCause.RISK, topCategory = "spam", slaDueAt = due(-60),
            decision = "approve", decidedAt = due(-50), decidedByName = "Yusuf Haddad", version = 2
        )
        addChecked(::due)
    }

    /** What the check only recorded or let through: nothing waits in it. */
    private fun addChecked(due: (Long) -> Instant) {
        recorded += listOf(
            ReviewItem(
                id = "fx-recorded", subjectId = "v-risk", status = "shadow", title = "Charity drive update", channelId = "c-2",
                channelName = "Hope Relief", channelTrust = "trusted", risk = 0.72, holdCause = HoldCause.RISK,
                topCategory = "charity_scam", checkedAt = due(-90), route = "hold", picturesChecked = 62, picturesSkipped = 5
            ),
            ReviewItem(
                id = "fx-recorded-2", subjectId = "v-appeal", status = "shadow", title = "Debate night", channelId = "c-4",
                channelName = "Campus Voices", channelTrust = "new", risk = 0.48, holdCause = HoldCause.RISK,
                topCategory = "harassment", checkedAt = due(-210), route = "hold", picturesChecked = 40
            )
        )
        passed += listOf(
            ReviewItem(
                id = "fx-passed", subjectId = "v-conflict", status = "approved", title = "Ramadan recipes", channelId = "c-3",
                channelName = "Family Kitchen", channelTrust = "trusted", risk = 0.02, checkedAt = due(-30), route = "approve",
                picturesChecked = 48
            ),
            ReviewItem(
                id = "fx-passed-2", subjectId = "v-nsfw", status = "approved", title = "Evening market walk", channelId = "c-1",
                channelName = "Old City Walks", channelTrust = "new", risk = 0.05, checkedAt = due(-120), route = "approve",
                picturesChecked = 31, picturesSkipped = 2
            )
        )
        val other = AnsweredBy(due(-45), isMine = false, nameEn = "Amina Saleh", nameAr = "أمينة صالح")
        answers["fx-recorded-f1"] = FlagAnswer(FlagVerdict.WRONG, "It is the charity’s own account.", other)
        whole["fx-recorded"] = ReviewAnswers(listOf(MissedFlag("fx-missed", "spam", 41_000, "A phone number is read out.", other)))
    }

    private fun online() {
        if (offline) throw ReviewError.Offline()
    }

    private val me: String get() = if (role == Role.SENIOR) "fx-senior" else "fx-reviewer"
    private val myName: String get() = if (role == Role.SENIOR) "Huda Karim" else "Yusuf Haddad"

    override suspend fun profile(): StaffProfile {
        online()
        return when (role) {
            Role.VIEWER -> throw ReviewError.NotStaff()
            Role.REVIEWER -> StaffProfile("fx-reviewer", "Yusuf Haddad", listOf("content_reviewer"))
            Role.SENIOR -> StaffProfile("fx-senior", "Huda Karim", listOf("senior_reviewer"))
        }
    }

    override suspend fun queue(tab: ReviewTab, query: String?, cursor: String?): ReviewPage = lock.withLock {
        online()
        val source = when (tab) {
            ReviewTab.ACTION_NEEDED -> open.toList()
            ReviewTab.HISTORY -> decided.sortedByDescending { it.decidedAt }
            ReviewTab.RECORDED -> recorded
            ReviewTab.PASSED -> passed
        }
        val q = query?.trim()?.lowercase().orEmpty()
        val items = if (q.isEmpty()) {
            source
        } else {
            source.filter { item ->
                listOfNotNull(item.title, item.channelName, item.topCategory, item.holdCause?.wire).any { it.lowercase().contains(q) }
            }
        }
        ReviewPage(items)
    }

    override suspend fun detail(id: String): ReviewDetail = lock.withLock {
        online()
        val item = (open + decided + recorded + passed).firstOrNull { it.id == id } ?: throw CoreError.NotFound("review")
        val case = CASES.getValue(item.id)
        val frameKey = { ms: Long -> "review/${item.subjectId}/r1/frame-${ms / MS_PER_S}.jpg" }
        val found = buildList {
            // Nothing was found in what passed.
            if (item.route == "approve") return@buildList
            add(
                ReviewFinding(
                    id = "$id-f1",
                    source = "frame",
                    category = item.topCategory ?: "other",
                    score = item.risk ?: case.frameScore,
                    atMs = case.flaggedAtMs,
                    mediaKey = frameKey(case.flaggedAtMs),
                    rationale = case.rationale
                )
            )
            case.others.forEachIndexed { i, finding -> add(finding.copy(id = "$id-f${i + 2}")) }
        }
        val findings = found.map { it.copy(answer = answers[it.id], earlierAnswer = if (it.id == "fx-recorded-f4") EARLIER else null) }
        val manifest = case.manifestMs.map { ReviewFrame(frameKey(it), it, false) }
        ReviewDetail(
            item = item,
            findings = findings,
            history = listOf(ReviewHistoryEntry("$id-h1", "approved", "approve", decidedAt = now().minus(Duration.ofDays(7)))),
            subject = ReviewSubject(item.subjectId, item.title.orEmpty(), case.description, case.tags, durationSeconds = case.seconds),
            frames = ReviewDetail.frames(findings, manifest),
            answers = whole[id] ?: ReviewAnswers()
        )
    }

    private val mine: AnsweredBy get() = AnsweredBy(now(), isMine = true, name = myName)

    override suspend fun answer(id: String, findings: List<String>?, verdict: FlagVerdict?, reason: String?): List<String> {
        val shown = detail(id).findings
        val asked = findings ?: shown.filter { it.answer == null }.map { it.id }
        if (!shown.map { it.id }.containsAll(asked)) throw CoreError.NotFound("review")
        for (finding in asked) {
            if (verdict == null) answers -= finding else answers[finding] = FlagAnswer(verdict, reason?.ifEmpty { null }, mine)
        }
        return asked
    }

    override suspend fun saveMissed(id: String, draft: MissedDraft, replacing: String?): MissedFlag {
        online()
        val missed = replacing ?: "fx-missed-${++written}"
        val saved = MissedFlag(missed, checkNotNull(draft.category), draft.atMs, draft.note.ifEmpty { null }, mine)
        whole[id] = ReviewAnswers(whole[id]?.missed.orEmpty().with(saved))
        return saved
    }

    override suspend fun removeMissed(id: String, missed: String) {
        online()
        whole[id] = whole[id].let { all -> ReviewAnswers(all?.missed.orEmpty().filter { it.id != missed }, all?.clean) }
    }

    override suspend fun setClean(id: String, clean: Boolean) {
        online()
        whole[id] = ReviewAnswers(whole[id]?.missed.orEmpty(), mine.takeIf { clean })
    }

    override suspend fun claim(id: String) = lock.withLock {
        online()
        claims += id
        val i = open.indexOfFirst { it.id == id }
        if (i >= 0) open[i] = open[i].copy(assignedTo = me, assignedToName = myName)
    }

    override suspend fun reveal(id: String, target: String) = lock.withLock {
        online()
        reveals += "$id:$target"
        Unit
    }

    override suspend fun decide(id: String, decision: ReviewDecision, reason: ReviewReason?, note: String?, version: Int?): ReviewItem =
        lock.withLock {
            online()
            if (decision == ReviewDecision.UNDO) return@withLock undo(id)
            val index = open.indexOfFirst { it.id == id }
            if (index < 0) throw ReviewError.AlreadyDecided(null, null, null)
            if (id == "fx-conflict") throw ReviewError.AlreadyDecided("approve", "Amina", now().minusSeconds(CONFLICT_AGO_S))
            if (decision == ReviewDecision.ESCALATE) {
                val item = open[index].copy(escalate = true, holdCause = HoldCause.ESCALATION)
                if (role == Role.SENIOR) open[index] = item else open.removeAt(index)
                return@withLock item
            }
            val removed = open.removeAt(index)
            val item = removed.copy(
                status = when (decision) {
                    ReviewDecision.APPROVE -> "approved"
                    else -> "rejected"
                },
                decision = decision.wire,
                decidedAt = now(),
                decidedBy = me,
                decidedByName = myName,
                undoUntil = now().plus(Duration.ofMinutes(UNDO_MINUTES)),
                version = (removed.version ?: 1) + 1
            )
            decided += item
            item
        }

    private fun undo(id: String): ReviewItem {
        val index = decided.indexOfFirst { it.id == id }
        if (index < 0) throw ReviewError.UndoExpired()
        val until = decided[index].undoUntil
        if (until == null || !until.isAfter(now())) throw ReviewError.UndoExpired()
        val removed = decided.removeAt(index)
        val item = removed.copy(
            status = if (removed.holdCause == HoldCause.APPEAL) "appealed" else "in_review",
            decision = null,
            decidedAt = null,
            decidedBy = null,
            decidedByName = null,
            undoUntil = null,
            version = (removed.version ?: 1) + 1
        )
        open += item
        open.sortBy { it.slaDueAt ?: Instant.MAX }
        return item
    }

    override suspend fun media(id: String, key: String): ByteArray {
        online()
        return Base64.decode(FRAME_PNG, Base64.DEFAULT)
    }

    override suspend fun picture(id: String, finding: ReviewFinding): ByteArray =
        media(id, finding.mediaKey ?: throw CoreError.NotFound("picture"))

    override suspend fun recordCapture(event: CaptureEvent, reviewId: String?, installId: String) {
        captures += event
    }

    override suspend fun register(installId: String, token: String, locale: String, appVersion: String) {
        registeredInstalls[installId] = token
    }

    override suspend fun unregister(installId: String) {
        registeredInstalls.remove(installId)
    }

    /** What a fixture item's review shows: its creator text, length, frames and the model's findings. */
    private class Case(
        val description: String,
        val tags: List<String>,
        val seconds: Double,
        val flaggedAtMs: Long,
        val manifestMs: List<Long>,
        val rationale: String,
        val frameScore: Double = 0.5,
        val others: List<ReviewFinding> = emptyList()
    )

    companion object {
        private const val MS_PER_S = 1_000L

        // Each item has its own story: a realistic creator description, its own frame times and its own scores.
        private val NSFW_CASE = Case(
            "A slow walk through the old city's evening market: spice stalls, lanterns and the call to prayer at sunset.",
            listOf("travel", "old city"),
            seconds = 468.0,
            flaggedAtMs = 195_000,
            manifestMs = listOf(0, 90_000, 285_000),
            rationale = "Partial nudity on a poster in the crowd scored above the screen threshold."
        )

        private val RISK_CASE = Case(
            "Where your donations went this month, and how to join the winter appeal.",
            listOf("charity", "winter appeal"),
            seconds = 252.0,
            flaggedAtMs = 128_000,
            manifestMs = listOf(0, 60_000, 190_000),
            rationale = "A personal bank account number is shown for donations.",
            // One of each: words said, a description that was changed since, and a picture that is gone.
            others = listOf(
                ReviewFinding(
                    "", source = "transcript", category = "charity_scam", score = 0.91, atMs = 96_000, endMs = 101_000,
                    text = "This week we reached forty families. If you want to help, send it to my own account, " +
                        "not to the charity, and I will pass it on. Thank you all.",
                    quote = "send it to my own account, not to the charity", isDecisive = true,
                    rationale = "The speaker asks for money to a personal account instead of the charity's."
                ),
                ReviewFinding(
                    "",
                    source = "metadata",
                    category = "spam",
                    score = 0.64,
                    text = "Donate for winter: last chance, it closes tonight.",
                    quote = "last chance, it closes tonight",
                    field = "description",
                    rationale = "It presses people to give in a hurry."
                ),
                ReviewFinding("", source = "thumbnail", category = "impersonation", score = 0.34)
            )
        )

        private val CONFLICT_CASE = Case(
            "Three quick iftar dishes from our family kitchen: lentil soup, stuffed dates and kunafa.",
            listOf("ramadan", "recipes"),
            seconds = 755.0,
            flaggedAtMs = 444_000,
            manifestMs = listOf(0, 180_000, 600_000),
            rationale = "An on-screen giveaway is not mentioned anywhere in the description.",
            others = listOf(
                ReviewFinding(
                    "",
                    source = "metadata",
                    category = "misleading_metadata",
                    score = 0.27,
                    text = "Free iftar box for every viewer"
                )
            )
        )

        private val APPEAL_CASE = Case(
            "The student union's open debate on free speech, recorded live in the main hall.",
            listOf("debate", "campus"),
            seconds = 3_490.0,
            flaggedAtMs = 1_297_000,
            manifestMs = listOf(0, 600_000, 2_100_000),
            rationale = "A speaker is shouted down and insulted by name.",
            others = listOf(
                ReviewFinding(
                    "",
                    source = "transcript",
                    category = "harassment",
                    score = 0.48,
                    atMs = 1_301_000,
                    text = "Sit down, nobody wants to hear you"
                )
            )
        )

        private val CASES = mapOf(
            "fx-nsfw" to NSFW_CASE,
            "fx-risk" to RISK_CASE,
            "fx-conflict" to CONFLICT_CASE,
            "fx-appeal" to APPEAL_CASE,
            "fx-minor" to Case(
                "Week three of the beginners' swimming class: floating and breathing.",
                listOf("swimming", "sport"),
                seconds = 365.0,
                flaggedAtMs = 72_000,
                manifestMs = listOf(0, 150_000, 240_000),
                rationale = "A child appears in swimwear; a senior reviewer decides."
            ),
            "fx-recorded" to RISK_CASE,
            "fx-recorded-2" to APPEAL_CASE,
            "fx-passed" to CONFLICT_CASE,
            "fx-passed-2" to NSFW_CASE,
            "fx-old" to Case(
                "A short morning reminder to start the day with gratitude.",
                listOf("reminder"),
                seconds = 300.0,
                flaggedAtMs = 30_000,
                manifestMs = listOf(0, 120_000, 200_000),
                rationale = "Repeated text on screen looked like spam."
            )
        )

        /** A 2×2 grey PNG: decoded in memory like a real frame. */
        const val FRAME_PNG = "iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAAAAABX3VL4AAAADklEQVR4nGNoaGBoaAAABgYCASzBUNcAAAAASUVORK5CYII="
        private const val CONFLICT_AGO_S = 20L
        private const val UNDO_MINUTES = 10L
        private val EARLIER =
            FlagAnswer(FlagVerdict.WRONG, by = AnsweredBy(Instant.parse("2026-11-04T09:00:00Z"), isMine = false, name = "Amina Saleh"))
    }
}
