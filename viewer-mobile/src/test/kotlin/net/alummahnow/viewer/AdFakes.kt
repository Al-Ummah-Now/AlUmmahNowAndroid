package net.alummahnow.viewer

import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import net.alummahnow.core.bridge.ads.AdCountEvent
import net.alummahnow.core.bridge.ads.AdItem
import net.alummahnow.core.bridge.ads.AdLanguage
import net.alummahnow.core.bridge.ads.AdSponsor
import net.alummahnow.core.bridge.ads.AdSurface
import net.alummahnow.core.bridge.ads.AdViewer
import net.alummahnow.core.bridge.ads.AdsApi
import net.alummahnow.core.bridge.ads.AdsHost
import net.alummahnow.core.bridge.ads.HiddenAds
import net.alummahnow.core.bridge.ads.OwnAds
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.core.bridge.model.Rail
import net.alummahnow.core.bridge.model.RailKind
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.fixtures.BrandChannel

/** The ad of the design, by an invented sponsor. */
internal fun sampleAd(
    arabic: Boolean = false,
    id: String = "adc_0f3c5a7e9b1d4f6082a4c6e8f0b2d4f6",
    headline: String = if (arabic) "ماء نظيف لاثنتي عشرة قرية هذا الشتاء" else "Clean water for 12 villages this winter"
) = AdItem(
    id = id,
    sponsor = AdSponsor(if (arabic) "أمانة دلو للمياه" else "Dalw Water Trust", isOwn = false),
    paidBy = null,
    headline = headline,
    body = if (arabic) {
        "تحفر أمانة دلو الآبار وتصلحها، وتنشر كلفة كل بئر."
    } else {
        "Dalw drills and repairs wells, and publishes what each one cost."
    },
    imageUrl = "https://fixture.invalid/ad-well.png",
    imageAlt = if (arabic) "بئر حجرية تحت سقف خشبي" else "A stone well under a wooden roof",
    linkUrl = "https://dalw.example/wells?from=alummahnow",
    linkDomain = "dalw.example",
    weight = 1,
    startsAt = Instant.parse("2027-01-05T05:00:00Z"),
    endsAt = Instant.parse("2027-02-05T05:00:00Z")
)

/** The server and the app around [OwnAds], in memory. Time stands still until [clock] is moved. */
internal class FakeAds(var list: List<AdItem>) :
    AdsApi,
    AdsHost {
    val asked = mutableListOf<String>()
    val counted = mutableListOf<String>()
    val askedWithToken = mutableListOf<String?>()
    var clock = 0L

    /** The server's answer waits for it. */
    var gate: CompletableDeferred<Unit>? = null
    var feature: Boolean? = true

    /** The answer about the person waits for it. */
    var featureGate: CompletableDeferred<Unit>? = null
    var token: String? = "token-1"
    override var viewer: AdViewer = AdViewer.Guest
    override var isOnline = true
    var now: Instant = Instant.parse("2027-01-10T12:00:00Z")
    val hidden = HiddenAds()
    val own = OwnAds(this, this, hidden, now = { now }, clock = { clock }, random = { 0.0 })

    override suspend fun ads(surface: AdSurface, language: AdLanguage): List<AdItem> {
        asked += "${surface.key} ${language.key}"
        gate?.await()
        return list
    }

    override suspend fun count(creative: String, surface: AdSurface, language: AdLanguage, event: AdCountEvent) {
        counted += "${surface.key} ${language.key} ${event.key}"
    }

    override suspend fun accessToken() = token

    override suspend fun adsFeature(token: String?): Boolean? {
        askedWithToken += token
        featureGate?.await()
        return feature
    }
}

/** [base] with ads; every video but the recitation may have one beside it unless [videosAllow] is false. */
internal class AdsContainer(private val base: ViewerContainer, fake: FakeAds, videosAllow: Boolean = true) : ViewerContainer by base {
    override val ads: OwnAds = fake.own
    override val appScope = CoroutineScope(Dispatchers.Unconfined)
    override val catalog: CatalogRepository = object : CatalogRepository by base.catalog {
        // More than one screen of rows, as the real Home has: the ad's place can be scrolled out of view
        override suspend fun homeRails(): List<Rail> {
            val rails = base.catalog.homeRails().map { it.copy(videos = it.videos.filter { video -> video.id != BrandChannel.kahf.id }) }
            val topics = listOf("Reminders" to "تذكير", "Fiqh" to "فقه", "Family" to "الأسرة", "Seerah" to "السيرة")
            return rails + topics.map { (en, ar) ->
                Rail(RailKind.CATEGORY, rails.first().videos, key = en, categoryLabel = LocalizedText(en, mapOf("ar" to ar)))
            }
        }

        override suspend fun rankedHomeRails(language: String) = homeRails()

        override suspend fun related(video: VideoDetail, limit: Int) =
            base.catalog.related(video, limit).filter { it.id != BrandChannel.kahf.id }

        override suspend fun video(id: String): VideoDetail = base.catalog.video(id).copy(
            adsAllowed =
            videosAllow && id != BrandChannel.kahf.id
        )
    }
}
