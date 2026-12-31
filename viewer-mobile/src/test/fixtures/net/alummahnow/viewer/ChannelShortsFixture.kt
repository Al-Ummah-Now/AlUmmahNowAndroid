package net.alummahnow.viewer

import java.time.temporal.ChronoUnit
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.DiscoveryEntity
import net.alummahnow.core.bridge.catalog.PublicChannelPage
import net.alummahnow.core.bridge.catalog.PublicChannelSection
import net.alummahnow.core.bridge.catalog.PublicChannelSectionContent
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.fixtures.BrandChannel

/**
 * A new channel with Shorts: tall 9:16 pictures of a speaker whose head is near the top, titles in one language only
 * (as most creators write them), a Short nobody watched yet, and no subscribers.
 */
internal object ChannelShortsFixture : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
    private const val TALL_PICTURES = 3
    private val titles = listOf(
        "ضيف الحلقة: كيف نتحدث مع أبنائنا عن الأخبار الصعبة كل يوم",
        "Three questions before you share a story",
        "نصيحة قصيرة",
        "A minute on patience",
        "كيف تبدأ يومك؟",
        "What the guest said about work, study and finding time for family",
        "سؤال من المتابعين",
        "One habit for the new year"
    )

    val shorts = titles.mapIndexed { index, title ->
        DiscoveryEntity(
            id = "short-$index",
            title = title,
            duration = 42.0 + index,
            thumbnailUrl = "fixture:thumbs/speaker-tall-${index % TALL_PICTURES + 1}.jpg",
            views = if (index == 0) 0 else 1_240L * index,
            dateCreated = FIXTURE_NOW.minus(15L + 60L * 26 * index, ChronoUnit.MINUTES).toString(),
            channelAvatarUrl = DiscoveryFixture.AVATAR,
            channelId = BrandChannel.CHANNEL_ID,
            channelName = BrandChannel.NAME_EN,
            channelNameLocalized = mapOf("ar" to BrandChannel.NAME_AR),
            isShort = true
        )
    }

    /** The same Shorts as the list of everyone's Shorts gives them: without a date. */
    val summaries = shorts.map { it.summary().copy(publishedAt = null) }

    private fun DiscoveryEntity.summary() = VideoSummary(
        id = id,
        title = LocalizedText.of(title.orEmpty()),
        thumbnailUrl = thumbnailUrl,
        durationSeconds = 42,
        views = views ?: 0,
        channelId = channelId,
        channelName = channelName,
        publishedAt = dateCreated,
        category = null,
        isShortFormat = true
    )

    /** A tall video among the wide ones, as in a list that mixes the two. */
    val mixed = listOf(shorts[0].copy(id = "tall-video", isShort = false)) + DiscoveryFixture.videos

    /** The Short as its player reads it: captions of its own, and what the creator wrote about it. */
    override suspend fun video(id: String): VideoDetail {
        val short = shorts.first { it.id == id }
        return VideoDetail(
            summary = short.summary(),
            description = LocalizedText.of(""),
            playUrl = "https://example.test/$id.m3u8",
            availableResolutions = emptyList(),
            chapters = emptyList(),
            subtitles = emptyList(),
            likes = 12,
            tags = emptyList(),
            isLive = false,
            isReady = true,
            isShort = true
        )
    }

    override suspend fun publicChannel(id: String, byHandle: Boolean) = DiscoveryFixture.channel(id).let { page ->
        page.copy(
            channel = page.channel.copy(subscribersCount = 0),
            sections = listOf(
                PublicChannelSection("shorts", "shorts", populatedContent = PublicChannelSectionContent(videos = shorts)),
                PublicChannelSection("uploads", "recent_uploads", populatedContent = PublicChannelSectionContent(videos = mixed))
            )
        )
    }

    override suspend fun publicChannelContent(channelId: String, tab: String, cursor: String?) =
        PublicChannelPage(if (tab == "shorts") shorts else mixed)
}
