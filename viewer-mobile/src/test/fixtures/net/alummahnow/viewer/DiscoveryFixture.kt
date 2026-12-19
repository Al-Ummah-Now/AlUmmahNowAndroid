package net.alummahnow.viewer

import java.time.Instant
import java.time.temporal.ChronoUnit
import net.alummahnow.core.bridge.catalog.DiscoveryCategory
import net.alummahnow.core.bridge.catalog.DiscoveryEntity
import net.alummahnow.core.bridge.catalog.PublicChannel
import net.alummahnow.core.bridge.catalog.PublicChannelSection
import net.alummahnow.core.bridge.catalog.PublicChannelSectionContent
import net.alummahnow.core.bridge.catalog.PublicChannelTab
import net.alummahnow.fixtures.BrandChannel

internal object DiscoveryFixture {
    const val AVATAR = "fixture:brand/logo-96.webp"
    private val art = BrandChannel.published + listOf(BrandChannel.draft, BrandChannel.scheduled)
    val videos = art.mapIndexed { index, video ->
        DiscoveryEntity(
            id = video.id,
            title = video.en,
            titleLocalized = mapOf("ar" to video.ar),
            duration = video.seconds.toDouble(),
            thumbnailUrl = video.thumbnailUrl,
            views = video.views,
            dateCreated = Instant.now().minus(34L + 9L * index, ChronoUnit.DAYS).toString(),
            channelAvatarUrl = AVATAR,
            channelId = BrandChannel.CHANNEL_ID,
            channelName = BrandChannel.NAME_EN,
            channelNameLocalized = mapOf("ar" to BrandChannel.NAME_AR),
            isShort = video == BrandChannel.ramadan
        )
    }
    val channels = listOf(
        "Quran channel" to "قناة القرآن",
        "Islamic history" to "التاريخ الإسلامي",
        "Friday reminders" to "تذكيرات الجمعة",
        BrandChannel.NAME_EN to BrandChannel.NAME_AR
    ).mapIndexed { index, (en, ar) ->
        DiscoveryEntity(
            "channel-$index",
            name = en,
            nameLocalized = mapOf("ar" to ar),
            subscribersCount = 1830L + 430 * index,
            avatarUrl = AVATAR
        )
    }

    /**
     * The videos in each public playlist, the one source of its size and cover: the channel's Playlists tab, Search
     * and the playlist page all read it, so a playlist never shows two counts.
     */
    val playlistVideos: Map<String, List<BrandChannel.ChannelVideo>> = mapOf(
        "playlist-0" to BrandChannel.published,
        "playlist-1" to listOf(BrandChannel.khutbah, BrandChannel.patience, BrandChannel.tafsir),
        "playlist-2" to listOf(BrandChannel.fiqh, BrandChannel.ramadan),
        "playlist-3" to listOf(BrandChannel.khutbah)
    )
    val playlists = listOf(
        "Quran recitations" to "تلاوات القرآن",
        "Stories from the Seerah" to "قصص من السيرة",
        "Learning to pray" to "تعلم الصلاة",
        "Friday sermons" to "خطب الجمعة"
    ).mapIndexed { index, (en, ar) ->
        val members = playlistVideos.getValue("playlist-$index")
        DiscoveryEntity(
            "playlist-$index",
            name = en,
            nameLocalized = mapOf("ar" to ar),
            thumbnailUrl = members.first().thumbnailUrl,
            videosCount = members.size.toLong()
        )
    }

    val categories = listOf(
        category("quran_recitation", "Quran recitation", "تلاوة القرآن", 2100),
        category("islamic_history", "Islamic history", "التاريخ الإسلامي", 176),
        category("fiqh", "Fiqh", "الفقه", 583),
        category("khutbah", "Friday sermons", "خطب الجمعة", 290),
        category("ramadan", "Ramadan", "رمضان", 1540),
        category("islamic_lifestyle", "Islamic lifestyle", "الحياة الإسلامية", 425)
    )

    private fun category(id: String, en: String, ar: String, count: Long) =
        DiscoveryCategory(id, mapOf("en" to en, "ar" to ar), count = count)

    fun channel(id: String) = PublicChannel(
        channel = channels.first().copy(
            id = id,
            handle = "quran",
            coverUrl = videos.first().thumbnailUrl,
            description = "Recitations and reflections from the Quran.",
            descriptionLocalized = mapOf("ar" to "تلاوات وتأملات من القرآن الكريم.")
        ),
        tabs = listOf(
            PublicChannelTab("home", "Home", mapOf("ar" to "الرئيسية")),
            PublicChannelTab("videos", "Videos", mapOf("ar" to "مرئيات")),
            PublicChannelTab("shorts", "Shorts", mapOf("ar" to "المقاطع القصيرة")),
            PublicChannelTab("playlists", "Playlists", mapOf("ar" to "قوائم التشغيل")),
            PublicChannelTab("about", "About", mapOf("ar" to "عن القناة"))
        ),
        defaultTab = "home",
        sections = listOf(
            PublicChannelSection("uploads", "recent_uploads", populatedContent = PublicChannelSectionContent(videos = videos)),
            PublicChannelSection("playlists", "multiple_playlists", populatedContent = PublicChannelSectionContent(playlists = playlists))
        )
    )
}
