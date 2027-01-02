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

    /** The last answer about whether someone gets ads, and who that was. */
    @Volatile
    private var lastOn: Pair<AdViewer, Boolean>? = null

    val viewer: AdViewer get() = host.viewer

    /** This person gets ads, as far as this visit knows. Asks nobody. */
    val isKnownOn: Boolean get() = lastOn == (host.viewer to true) && host.isOnline

    /** An ad from an answer of the last minutes, for a page that is only now being drawn. Asks nobody. */
    fun fromMemory(surface: AdSurface, language: AdLanguage): AdPick? {
        val answer = synchronized(answers) { answers[surface to language] } ?: return null
        if (answer.viewer != host.viewer || !host.isOnline) return null
        return pick(answer)?.takeIf(::mayShow)
    }

    /** Asks whether this person gets ads and, only then, for the ads of this place. */
    suspend fun ask(surface: AdSurface, language: AdLanguage): AdPick? = ask(surface, language, host.viewer, isOn())

    /** [ask], when [isOn] was just answered for [viewer]. */
    suspend fun ask(surface: AdSurface, language: AdLanguage, viewer: AdViewer, isOn: Boolean): AdPick? {
        if (!isOn || viewer != host.viewer) {
            forget()
            return null
        }
        val askedAt = clock()
        val answer = Answer(viewer, api.ads(surface, language), askedAt)
        // Someone signed in or out meanwhile: this answer was for the one before
        if (host.viewer != viewer) return null
        synchronized(answers) { answers[surface to language] = answer }
        return pick(answer)
    }

    /** Whether this person gets ads now. An account without a token is not asked about as if nobody were signed in. */
    suspend fun isOn(): Boolean {
        val viewer = host.viewer
        if (viewer == AdViewer.Unknown || !host.isOnline) return false
        val token = if (viewer is AdViewer.Account) token() ?: return false else null
        val isOn = host.adsFeature(token) == true && host.viewer == viewer
        lastOn = viewer to isOn
        return isOn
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

    /** What was answered no longer counts: the app was left, and the person may have become a member since. */
    fun forget() {
        lastOn = null
        synchronized(answers) { answers.clear() }
    }

    fun hide(id: String) = hidden.hide(id)

    suspend fun count(ad: AdItem, surface: AdSurface, language: AdLanguage, event: AdCountEvent) {
        if (host.isOnline) api.count(ad.id, surface, language, event)
    }

    companion object {
        const val FRESH_MS = 5 * 60_000L
    }
}
