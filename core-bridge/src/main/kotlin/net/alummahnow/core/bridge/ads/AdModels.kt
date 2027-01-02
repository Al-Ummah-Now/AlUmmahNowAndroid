package net.alummahnow.core.bridge.ads

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException
import kotlin.random.Random
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import net.alummahnow.core.bridge.SafeInput
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** The two places an ad can be (AlUmmahNow `docs/features/ads.md`). One ad per page. */
enum class AdSurface(val key: String) { HOME("home"), WATCH("watch") }

/** The languages ads are written in: the language of the interface, not of the video. */
enum class AdLanguage(val key: String) {
    ENGLISH("en"),
    ARABIC("ar");

    companion object {
        fun of(language: String): AdLanguage = if (language == ARABIC.key) ARABIC else ENGLISH
    }
}

/** `shown`: half of the card visible for a second. `opened`: the sponsor's link was pressed. Each once per page opening. */
enum class AdCountEvent(val key: String) { SHOWN("shown"), OPENED("opened") }

/** [isOwn]: one of our own apps or pages. It carries the same "Ad" label. */
data class AdSponsor(val name: String, val isOwn: Boolean)

/** One ad of `GET /api/ads`. [id] is one language of one approved version: hide, count and report use it. */
data class AdItem(
    val id: String,
    val sponsor: AdSponsor,
    /** Who paid, only when that is someone other than the sponsor. */
    val paidBy: String?,
    val headline: String,
    val body: String?,
    /** 16:9, on our own domain. */
    val imageUrl: String,
    val imageAlt: String,
    /** Opened exactly as it came. */
    val linkUrl: String,
    val linkDomain: String,
    val weight: Int,
    val startsAt: Instant,
    /** The first moment it no longer shows. */
    val endsAt: Instant
) {
    fun isOn(now: Instant): Boolean = !now.isBefore(startsAt) && now.isBefore(endsAt)

    /** The first and last day it shows, as the admin chose them: whole days in US Eastern. */
    val days: Pair<LocalDate, LocalDate>
        get() = startsAt.atZone(ZONE).toLocalDate() to endsAt.minusMillis(1).atZone(ZONE).toLocalDate()

    private companion object {
        val ZONE: ZoneId = ZoneId.of("America/New_York")
    }
}

/** Reads an answer of `GET /api/ads` as `readAds` of shared-types does: anything unexpected means fewer ads. */
object AdReader {
    private const val VERSION = 1
    private const val MOST = 10
    private val WEIGHTS = 1..3
    private val ITEM = setOf("id", "sponsor", "paidBy", "headline", "body", "image", "link", "weight", "startsAt", "endsAt")
    private val SPONSOR = setOf("name", "kind")
    private val IMAGE = setOf("url", "alt")
    private val LINK = setOf("url", "domain")

    /** Stops the reading of one ad. */
    private class NotUnderstood : Exception() {
        override fun fillInStackTrace(): Throwable = this
    }

    fun read(body: String): List<AdItem> {
        val root = try {
            Json.parseToJsonElement(body) as? JsonObject
        } catch (_: SerializationException) {
            null
        }
        val success = root?.get("success") as? JsonPrimitive
        val isOurs = success != null && !success.isString && success.booleanOrNull == true && number(root["version"]) == VERSION
        val ads = root?.get("ads") as? JsonArray
        return if (isOurs && ads != null) ads.take(MOST).mapNotNull(::readAd) else emptyList()
    }

    /** Null for an ad with a field this build doesn't know: the server adds one only when such a build must not show the ad. */
    private fun readAd(element: JsonElement): AdItem? = try {
        val ad = element.fields(ITEM)
        val sponsor = ad["sponsor"].fields(SPONSOR)
        val image = ad["image"].fields(IMAGE)
        val link = ad["link"].fields(LINK)
        val target = link.text("url")
        val domain = link.text("domain")
        need(SafeInput.isSafeBrowserUrl(target) && domain == domainOf(target))
        AdItem(
            id = ad.text("id"),
            sponsor = AdSponsor(
                sponsor.text("name"),
                isOwn = when (sponsor.text("kind")) {
                    "own" -> true
                    "sponsor" -> false
                    else -> throw NotUnderstood()
                }
            ),
            paidBy = ad.textOrNull("paidBy"),
            headline = ad.text("headline"),
            body = ad.textOrNull("body"),
            imageUrl = image.text("url").also { need(domainOf(it) != null) },
            imageAlt = image.text("alt"),
            linkUrl = target,
            linkDomain = domain,
            weight = number(ad["weight"])?.takeIf { it in WEIGHTS } ?: throw NotUnderstood(),
            startsAt = Instant.parse(ad.text("startsAt")),
            endsAt = Instant.parse(ad.text("endsAt"))
        )
    } catch (_: NotUnderstood) {
        null
    } catch (_: DateTimeParseException) {
        null
    }

    private fun need(isTrue: Boolean) {
        if (!isTrue) throw NotUnderstood()
    }

    private fun JsonElement?.fields(known: Set<String>): JsonObject =
        (this as? JsonObject)?.takeIf { known.containsAll(it.keys) } ?: throw NotUnderstood()

    private fun JsonObject.text(key: String): String =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString && it.content.isNotBlank() }?.content ?: throw NotUnderstood()

    /** `null` is "there is none"; a missing field is not. */
    private fun JsonObject.textOrNull(key: String): String? = if (this[key] === JsonNull) null else text(key)

    private fun number(element: JsonElement?): Int? = (element as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull

    /** The domain a card shows for an https address: without "www.". */
    private fun domainOf(url: String): String? = url.toHttpUrlOrNull()?.takeIf { it.isHttps }?.host?.removePrefix("www.")
}

/**
 * The ad for one page opening: one at random by weight, without those [hidden] on this device and those outside their
 * dates. The choice is made here, so the server never learns who got which ad. [random] is in 0 until 1.
 */
fun pickAd(ads: List<AdItem>, hidden: Set<String>, now: Instant, random: () -> Double = Random::nextDouble): AdItem? {
    val open = ads.filter { it.id !in hidden && it.isOn(now) }
    if (open.isEmpty()) return null
    var at = random() * open.sumOf { it.weight }
    for (ad in open) {
        at -= ad.weight
        if (at < 0) return ad
    }
    return open.last()
}
