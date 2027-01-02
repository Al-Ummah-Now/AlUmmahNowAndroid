package net.alummahnow.core.bridge.ads

import java.time.Duration
import java.time.Instant
import kotlin.random.Random
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError

/** Who would see the ad, as far as it matters here. Never part of a request for ads or a count. */
sealed interface AdViewer {
    /** Nobody is signed in, and that is certain. */
    data object Guest : AdViewer

    data class Account(val id: String) : AdViewer

    /** There is an account that must sign in again, or nobody can say whether there is one. It may be a paying member's. */
    data object Unknown : AdViewer
}

/** What the ads need from the app. */
interface AdsHost {
    val viewer: AdViewer

    /** The account's token; null or an error when it has expired and can't be renewed now. */
    suspend fun accessToken(): String?

    /** `features.ads` of `GET /api/me/features`, asked with [token], or without one for a guest. Null when unreadable. */
    suspend fun adsFeature(token: String?): Boolean?

    val isOnline: Boolean
}

/** The ad picked for one page opening. [askedAtMs] is on [OwnAds]' own clock, which no change of the date moves. */
data class AdPick(val ad: AdItem, val askedAtMs: Long)

/**
 * Our own ads, placed by our team (AlUmmahNow `docs/features/ads.md`): no ad network, SDK or advertising ID. Whatever is
 * missing, unknown, slow or refused means no ad. Answers are kept in memory only, for five minutes at most.
 */
class OwnAds(
    private val api: AdsApi,
    private val host: AdsHost,
    private val hidden: HiddenAds,
    private val now: () -> Instant = Instant::now,
    /** Milliseconds since any fixed moment, also while the device sleeps (`SystemClock.elapsedRealtime`). */
    private val clock: () -> Long,
    private val random: () -> Double = Random::nextDouble
) {
    private class Answer(val viewer: AdViewer, val ads: List<AdItem>, val askedAtMs: Long)

    private val answers = mutableMapOf<Pair<AdSurface, AdLanguage>, Answer>()

    /** The last answer about whether someone gets ads: who that was, and when. */
    private class Known(val viewer: AdViewer, val isOn: Boolean, val atMs: Long)

    private var known: Known? = null

    /** Goes up whenever answers stop counting: a request sent before that is not kept when it comes back. */
    private var era = 0

    val viewer: AdViewer get() = host.viewer

    /** This person gets ads, as far as this visit knows. Asks nobody. */
    val isKnownOn: Boolean
        get() = host.isOnline && synchronized(answers) { known?.let { it.isOn && it.viewer == host.viewer } == true }

    /** An ad from an answer of the last minutes, for a page that is only now being drawn. Asks nobody. */
    fun fromMemory(surface: AdSurface, language: AdLanguage): AdPick? = freshAnswer(surface, language)?.let(::pick)?.takeIf(::mayShow)

    /** The server said within the last minutes that there is nothing for this place. Asks nobody. */
    fun isKnownEmpty(surface: AdSurface, language: AdLanguage): Boolean =
        freshAnswer(surface, language)?.let { fromMemory(surface, language) == null } == true

    private fun freshAnswer(surface: AdSurface, language: AdLanguage): Answer? {
        val answer = synchronized(answers) { answers[surface to language] } ?: return null
        val isFresh = clock() - answer.askedAtMs < FRESH_MS
        return answer.takeIf { isFresh && isKnownOn && it.viewer == host.viewer }
    }

    /** Asks whether this person gets ads and, only then, for the ads of this place. */
    suspend fun ask(surface: AdSurface, language: AdLanguage): AdPick? {
        val viewer = host.viewer
        if (!isOn()) return null
        val asked = synchronized(answers) { era }
        val askedAt = clock()
        val answer = Answer(viewer, api.ads(surface, language), askedAt)
        // Someone signed in or out meanwhile: this answer was for the one before
        if (host.viewer != viewer) return null
        val isKept = synchronized(answers) { (era == asked).also { if (it) answers[surface to language] = answer } }
        return if (isKept) pick(answer) else null
    }

    /**
     * Whether this person gets ads now. A "no" of the last minutes is not asked about again; a "yes" always is. An account
     * without a token is not asked about as if nobody were signed in. Anything but a "yes" ends what was answered before.
     */
    suspend fun isOn(): Boolean {
        val viewer = host.viewer
        val asked = synchronized(answers) { era }
        val saidNo = synchronized(answers) { known }?.let { !it.isOn && it.viewer == viewer && clock() - it.atMs < FRESH_MS } == true
        if (saidNo) return false
        val answer = if (viewer == AdViewer.Unknown || !host.isOnline) null else feature(viewer)
        return synchronized(answers) {
            val counts = era == asked && host.viewer == viewer
            if (counts) known = answer?.let { Known(viewer, it, clock()) }
            if (answer != true) dropAnswers()
            counts && answer == true
        }
    }

    private suspend fun feature(viewer: AdViewer): Boolean? {
        val token = if (viewer is AdViewer.Account) token() ?: return null else null
        return host.adsFeature(token)
    }

    private fun dropAnswers() {
        era++
        answers.clear()
    }

    private suspend fun token(): String? = try {
        host.accessToken()?.ifBlank { null }
    } catch (e: CoreError) {
        AunLog.w("ads", "no token", "type" to e.javaClass.simpleName)
        null
    }

    private fun pick(answer: Answer): AdPick? = pickAd(answer.ads, hidden.ids, now(), random)?.let { AdPick(it, answer.askedAtMs) }

    /** False once the answer is older than five minutes, or the ad has ended or was hidden: ask again, or show none. */
    fun mayShow(pick: AdPick): Boolean = isFresh(pick) && pick.ad.isOn(now()) && pick.ad.id !in hidden.ids

    /** How long [mayShow] can stay true from now on. */
    fun goodForMs(pick: AdPick): Long {
        val untilOld = FRESH_MS - (clock() - pick.askedAtMs)
        return minOf(untilOld, Duration.between(now(), pick.ad.endsAt).toMillis()).coerceAtLeast(0)
    }

    fun isFresh(pick: AdPick): Boolean = clock() - pick.askedAtMs < FRESH_MS

    /** What was answered no longer counts: the app was left, or someone signed in or out. They may be a member now. */
    fun forget() = synchronized(answers) {
        known = null
        dropAnswers()
    }

    fun hide(id: String) = hidden.hide(id)

    suspend fun count(ad: AdItem, surface: AdSurface, language: AdLanguage, event: AdCountEvent) {
        if (host.isOnline) api.count(ad.id, surface, language, event)
    }

    companion object {
        const val FRESH_MS = 5 * 60_000L
    }
}
