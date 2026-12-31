package net.alummahnow.viewer

import java.time.temporal.ChronoUnit
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.DiscoveryEntity
import net.alummahnow.core.bridge.catalog.PublicChannel
import net.alummahnow.core.bridge.catalog.PublicChannelPage
import net.alummahnow.core.bridge.catalog.PublicChannelSection
import net.alummahnow.core.bridge.catalog.PublicChannelSectionContent
import net.alummahnow.core.bridge.catalog.PublicChannelTab
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.live.LiveStatus
import net.alummahnow.core.bridge.live.LiveStream
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.core.bridge.model.Rail
import net.alummahnow.core.bridge.model.RailKind
import net.alummahnow.core.bridge.model.VideoCollaborator
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.viewer.SubscriptionState
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.fixtures.BrandChannel
import net.alummahnow.fixtures.FakeViewerRepository

/** Videos of one, two and more channels: with and without a picture, an Arabic name, or room for the names. */
internal object CreditFixture {
    val nur = channel("c-nur", "Majalis An-Nur", "مجالس النور", "fixture:avatars/nur.png", verified = true)
    val bayan = channel("c-bayan", "Bayan", "بيان")
    val seerah = channel("c-seerah", "Seerah lessons", "دروس السيرة", "https://fixture.invalid/channel.png")
    val rihla = channel("c-rihla", "Rihla Travels", null, "https://fixture.invalid/channel2.png")
    val circle = channel(
        "c-circle",
        "The weekly circle of tafsir and hadith for students of knowledge",
        "الحلقة الأسبوعية للتفسير والحديث لطلاب العلم"
    )
    private val subscribers = mapOf(nur.id to 48_200L, bayan.id to 1_830L, seerah.id to 312L, rihla.id to 2_690L, circle.id to 1L)

    val two = video(BrandChannel.kahf, nur, listOf(bayan))
    val four = video(BrandChannel.tafsir, nur, listOf(seerah, bayan, rihla))
    val long = video(BrandChannel.khutbah, circle, listOf(nur))
    val plain = video(BrandChannel.fiqh, rihla, emptyList())
    val latin = video(BrandChannel.patience, bayan, listOf(rihla))
    val kids = video(BrandChannel.ramadan, nur, listOf(bayan)).copy(madeForKids = true)
    val all = listOf(two, four, long, plain, latin)

    private fun channel(id: String, en: String, ar: String?, avatar: String? = null, verified: Boolean = false) =
        VideoCollaborator(id, en, listOfNotNull("en" to en, ar?.let { "ar" to it }).toMap(), id.removePrefix("c-"), avatar, verified)

    private fun video(of: BrandChannel.ChannelVideo, owner: VideoCollaborator, others: List<VideoCollaborator>) = VideoSummary(
        id = of.id,
        title = LocalizedText(of.en, mapOf("ar" to of.ar)),
        thumbnailUrl = of.thumbnailUrl,
        durationSeconds = of.seconds,
        views = of.views,
        channelId = owner.id,
        channelName = owner.name,
        publishedAt = of.createdAt,
        category = null,
        localizedChannelName = LocalizedText(owner.name, owner.nameLocalized),
        channelAvatarUrl = owner.avatarUrl,
        channelVerified = owner.isVerified,
        collaborators = others
    )

    fun subscribersOf(channelId: String): Long = subscribers[channelId] ?: 0

    fun entity(video: VideoSummary) = DiscoveryEntity(
        id = video.id,
        title = video.title.fallback,
        titleLocalized = video.title.translations,
        duration = video.durationSeconds?.toDouble(),
        thumbnailUrl = video.thumbnailUrl,
        views = video.views,
        dateCreated = video.publishedAt,
        channelAvatarUrl = video.channelAvatarUrl,
        channelId = video.channelId,
        channelName = video.channelName,
        channelNameLocalized = video.localizedChannelName?.translations.orEmpty(),
        collaborators = video.collaborators
    )

    /** A live stream of another channel, over and recorded, with [bayan] named on it. */
    fun recording(arabic: Boolean) = LiveStream(
        id = "live-evening",
        title = if (arabic) "نظرة عامة على السيرة" else "Seerah overview",
        status = LiveStatus.ENDED,
        channelId = nur.id,
        channelName = if (arabic) nur.nameLocalized["ar"] else nur.name,
        thumbnailUrl = BrandChannel.draft.thumbnailUrl,
        startedAt = FIXTURE_NOW.minus(2, ChronoUnit.DAYS),
        endedAt = FIXTURE_NOW.minus(2, ChronoUnit.DAYS),
        hasRecording = true,
        collaborators = listOf(bayan),
        channelAvatarUrl = nur.avatarUrl
    )
}

/** [CreditFixture]'s videos on Home, on the watch page of [main] and on the page of a channel named on them. */
internal class CreditCatalog(private val main: VideoSummary = CreditFixture.two, private val arabic: Boolean = false) :
    CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
    override suspend fun homeRails() = listOf(Rail(RailKind.RECENT, CreditFixture.all))
    override suspend fun rankedHomeRails(language: String) =
        listOf(Rail(RailKind.TRENDING, CreditFixture.all, rankingLabel = "new_this_week"))

    override suspend fun newestVideos(cursor: String?) = VideoFeedPage(CreditFixture.all)
    override suspend fun publicShorts(after: String?) = VideoFeedPage(emptyList())

    override suspend fun video(id: String): VideoDetail {
        val summary = (listOf(main) + CreditFixture.all).first { it.id == id }
        return VideoDetail(
            // One video says how many subscribers each channel has, a list does not
            summary = summary.copy(
                collaborators = summary.collaborators.map { it.copy(subscriberCount = CreditFixture.subscribersOf(it.id)) }
            ),
            description = LocalizedText("Recited for Friday.", mapOf("ar" to "تلاوة ليوم الجمعة.")),
            playUrl = "https://cdn.example/v/playlist.m3u8",
            availableResolutions = listOf("720p"),
            chapters = emptyList(),
            subtitles = emptyList(),
            likes = 3_120,
            // The shared fake thread holds four comments: the pill and the comments card agree.
            commentsCount = 4,
            tags = emptyList(),
            isLive = false,
            isReady = true,
            ownerUserId = "u-nur-owner"
        )
    }

    override suspend fun related(video: VideoDetail, limit: Int) = CreditFixture.all.filter { it.id != video.id }

    /** [CreditFixture.bayan]: one video of its own, and the videos of others that name it. */
    override suspend fun publicChannel(id: String, byHandle: Boolean): PublicChannel {
        val own = PublicChannelSectionContent(videos = listOf(CreditFixture.entity(CreditFixture.latin)))
        val named = PublicChannelSectionContent(
            videos = listOf(CreditFixture.four, CreditFixture.two).map(CreditFixture::entity),
            streams = listOf(CreditFixture.recording(arabic))
        )
        return PublicChannel(
            channel = DiscoveryEntity(
                CreditFixture.bayan.id,
                name = CreditFixture.bayan.name,
                nameLocalized = CreditFixture.bayan.nameLocalized,
                handle = "bayan",
                subscribersCount = 1_830,
                description = "Short lessons on the Quran.",
                descriptionLocalized = mapOf("ar" to "دروس قصيرة في القرآن.")
            ),
            tabs = listOf(
                PublicChannelTab("home", "Home", mapOf("ar" to "الرئيسية")),
                PublicChannelTab("videos", "Videos", mapOf("ar" to "مرئيات"))
            ),
            defaultTab = "home",
            sections = listOf(
                PublicChannelSection("uploads", "recent_uploads", populatedContent = own),
                PublicChannelSection("collaborations", "collaborations", populatedContent = named)
            )
        )
    }

    override suspend fun publicChannelContent(channelId: String, tab: String, cursor: String?) =
        PublicChannelPage(CreditFixture.all.map(CreditFixture::entity))
}

/** An account subscribed to [subscribedTo], over [account] for everything else. */
internal class CreditViewer(val account: FakeViewerRepository, vararg subscribedTo: String) : ViewerRepository by account {
    val channels = subscribedTo.toMutableSet()

    override suspend fun subscription(channelId: String) =
        SubscriptionState(channelId, channelId in channels, CreditFixture.subscribersOf(channelId) + if (channelId in channels) 1 else 0)

    override suspend fun setSubscribed(channelId: String, subscribed: Boolean): SubscriptionState {
        account.setSubscribed(channelId, subscribed)
        if (subscribed) channels += channelId else channels -= channelId
        return subscription(channelId)
    }
}
