package net.alummahnow.viewer

import java.time.Duration
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.DiscoveryEntity
import net.alummahnow.core.bridge.catalog.PublicChannelPage
import net.alummahnow.core.bridge.catalog.PublicChannelSection
import net.alummahnow.core.bridge.catalog.PublicChannelSectionContent
import net.alummahnow.core.bridge.catalog.PublicChannelTab
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.live.LiveChatPage
import net.alummahnow.core.bridge.live.LiveEventType
import net.alummahnow.core.bridge.live.LiveFeatures
import net.alummahnow.core.bridge.live.LiveKind
import net.alummahnow.core.bridge.live.LiveRepository
import net.alummahnow.core.bridge.live.LiveState
import net.alummahnow.core.bridge.live.LiveStatus
import net.alummahnow.core.bridge.live.LiveStream
import net.alummahnow.core.bridge.live.LiveStreamPage
import net.alummahnow.core.bridge.studio.ChannelRole
import net.alummahnow.core.bridge.studio.StudioChannel

/** A channel's page in each state of its live streams; the channel and its videos are [DiscoveryFixture]'s. */
internal class ChannelLiveFixture(private val arabic: Boolean, val scene: Scene) {
    enum class Scene(val tab: String) { LIVE("videos"), LIVE_TAB("live"), UPCOMING("live"), NO_LIVE("videos"), HOME("home") }

    private fun text(en: String, ar: String) = if (arabic) ar else en
    private fun picture(index: Int) = DiscoveryFixture.videos[index].thumbnailUrl

    val onAir = LiveStream(
        "on-air",
        text("Questions after Maghrib", "أسئلة بعد المغرب"),
        LiveStatus.LIVE,
        eventType = LiveEventType.HALQA,
        thumbnailUrl = picture(0),
        viewers = 1_240
    )
    private val coming = listOf(
        LiveStream(
            "friday",
            text("Friday sermon", "خطبة الجمعة"),
            LiveStatus.SCHEDULED,
            eventType = LiveEventType.JUMUAH,
            thumbnailUrl = picture(1),
            scheduledStart = FIXTURE_NOW + Duration.ofHours(26)
        ),
        LiveStream(
            "premiere",
            text("The story of the Hijrah, part 2", "قصة الهجرة، الجزء الثاني"),
            LiveStatus.SCHEDULED,
            kind = LiveKind.PREMIERE,
            thumbnailUrl = picture(2),
            scheduledStart = FIXTURE_NOW + Duration.ofDays(4)
        )
    )
    private val past = listOf(
        LiveStream(
            "past",
            text("Questions after Maghrib, last week", "أسئلة بعد المغرب، الأسبوع الماضي"),
            LiveStatus.ENDED,
            thumbnailUrl = picture(3),
            endedAt = FIXTURE_NOW - Duration.ofDays(7),
            hasRecording = true
        )
    )
    private val streams = when (scene) {
        Scene.UPCOMING -> coming
        Scene.NO_LIVE -> emptyList()
        else -> listOf(onAir) + coming + past
    }

    val live = object : LiveRepository {
        override suspend fun features() = LiveFeatures()
        override suspend fun streams(status: LiveStatus, event: LiveEventType?) = emptyList<LiveStream>()
        override suspend fun channelStreams(channelId: String, status: LiveStatus, cursor: String?) =
            LiveStreamPage(streams.filter { it.status == status })

        override suspend fun stream(id: String) = streams.firstOrNull { it.id == id } ?: throw CoreError.NotFound(id)
        override suspend fun state(id: String) = LiveState(stream(id).status)
        override suspend fun chat(id: String) = LiveChatPage(emptyList())
        override suspend fun chatReplay(id: String, fromMs: Long, toMs: Long) = LiveChatPage(emptyList())
        override suspend fun beat(id: String, viewerId: String, leaving: Boolean): Long? = null
    }

    private val posts = listOf(
        DiscoveryEntity(
            "post",
            content = text("Part two starts after Isha on Friday.", "يبدأ الجزء الثاني بعد العشاء يوم الجمعة."),
            createdAt = (FIXTURE_NOW - Duration.ofDays(1)).toString()
        )
    )

    val catalog = object : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
        override suspend fun publicChannel(id: String, byHandle: Boolean) = DiscoveryFixture.channel(id).let { channel ->
            val tabs = channel.tabs.toMutableList().apply { add(3, PublicChannelTab("live", "Live", mapOf("ar" to "البث المباشر"))) }
            val sections = listOf(
                PublicChannelSection(
                    "live",
                    "live_streams",
                    liveFilter = "live_and_upcoming",
                    populatedContent = PublicChannelSectionContent(streams = listOf(onAir) + coming)
                ),
                PublicChannelSection("posts", "community_posts", populatedContent = PublicChannelSectionContent(posts = posts)),
                PublicChannelSection(
                    "past",
                    "live_streams",
                    liveFilter = "past",
                    populatedContent = PublicChannelSectionContent(streams = past)
                )
            )
            channel.copy(
                tabs = tabs,
                defaultTab = scene.tab,
                sections = if (scene ==
                    Scene.HOME
                ) {
                    sections + channel.sections
                } else {
                    channel.sections
                }
            )
        }

        override suspend fun publicChannelContent(channelId: String, tab: String, cursor: String?) = PublicChannelPage(
            DiscoveryFixture.videos
        )
    }

    companion object {
        /** A person's own channel and two they help run. */
        fun channels(arabic: Boolean) = listOf(
            StudioChannel("ch-noor", if (arabic) "نور للتلاوة" else "Noor Recitations", avatarUrl = DiscoveryFixture.AVATAR, isMain = true),
            StudioChannel("ch-bayan", if (arabic) "البيان" else "Al-Bayan Media", role = ChannelRole.EDITOR),
            StudioChannel("ch-huda", if (arabic) "مسجد الهدى" else "Masjid Al-Huda", role = ChannelRole.ADMIN)
        )
    }
}
