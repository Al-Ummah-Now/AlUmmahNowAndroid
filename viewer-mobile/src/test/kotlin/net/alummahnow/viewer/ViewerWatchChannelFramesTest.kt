package net.alummahnow.viewer

import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import java.time.Instant
import java.util.TimeZone
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.DiscoveryEntity
import net.alummahnow.core.bridge.catalog.PublicChannel
import net.alummahnow.core.bridge.catalog.PublicChannelPage
import net.alummahnow.core.bridge.catalog.PublicChannelSection
import net.alummahnow.core.bridge.catalog.PublicChannelSectionContent
import net.alummahnow.core.bridge.catalog.PublicChannelTab
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.model.Chapter
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.design.format.LocalNowMs
import net.alummahnow.design.theme.AunTheme
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The watch page's channel row, action row, description and Up next as on the website (#164): a channel with an Arabic
 * name, a logo and the verified badge, the name shown in the app's language; tapping it opens the channel. Roborazzi
 * goldens (recorded on Linux): en and ar, dark and light, phone and tablet. One activity per frame.
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerWatchChannelFramesTest(private val look: ViewerEngagementFramesTest.Look, private val tablet: Boolean) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val suffix get() = "${look.file}_${if (tablet) "tablet" else "phone"}"
    private val zone = TimeZone.getDefault()

    @Before
    fun qualifiers() {
        val device = if (tablet) "w1024dp-h640dp-land-xhdpi" else "w411dp-h891dp-port-xxhdpi"
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-$device")
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        // The exact date in the description is in the device's zone: pinned, so the frame is the same on every runner.
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Riyadh"))
    }

    @After
    fun restoreZone() = TimeZone.setDefault(zone)

    private fun show() {
        compose.setContent {
            AunTheme(mode = look.mode) {
                CompositionLocalProvider(LocalNowMs provides { NOW }) {
                    DiscoveryFrameShell(WatchChannelCatalog, Routes.watch(WatchChannelCatalog.MAIN_ID), look.ar)
                }
            }
        }
        waitForTag("watch-channel")
        waitForTag("watch-subscriber-count")
    }

    private fun waitForTag(tag: String) =
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }

    private fun capture(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("src/test/screenshots/${name}_$suffix.png")
    }

    @Test
    fun top() {
        show()
        capture("watch_channel_top")
    }

    @Test
    fun descriptionExpanded() {
        show()
        // Trigger the click without a touch ripple that can persist into the screenshot.
        compose.onNodeWithTag("watch-description").performSemanticsAction(SemanticsActions.OnClick)
        waitForTag("watch-published")
        capture("watch_channel_description")
    }

    @Test
    fun upNext() {
        show()
        // The third card at the bottom of the screen: the Up next heading and the cards above it are in the frame.
        val third = if (look.ar) "بناء مسجد في بلدة صغيرة" else "Building a masjid in a small town"
        val list = if (tablet) "watch-related-list" else "watch-list"
        compose.onNodeWithTag(list).performScrollToNode(hasText(third, substring = true))
        listOf("No views", "لا توجد مشاهدات").forEach {
            compose.onAllNodes(hasText(it, substring = true), useUnmergedTree = true).assertCountEquals(0)
        }
        capture("watch_channel_upnext")
    }

    @Test
    fun openChannel() {
        show()
        compose.onNodeWithTag("watch-channel-link").performClick()
        val home = if (look.ar) "الرئيسية" else "Home"
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodes(hasTestTag("watch-channel"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty() &&
                compose.onAllNodes(hasText(home)).fetchSemanticsNodes().isNotEmpty()
        }
        capture("watch_channel_opened")
    }

    companion object {
        private const val TIMEOUT_MS = 10_000L
        private val NOW = Instant.parse("2026-12-18T12:00:00Z").toEpochMilli()

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_tablet={1}")
        fun params(): List<Array<Any>> =
            ViewerEngagementFramesTest.Look.entries.flatMap { look -> listOf(false, true).map { arrayOf<Any>(look, it) } }
    }
}

/**
 * One channel with an Arabic name («مجالس النور», "Majalis An-Nur") as the API sends it: the default name plus
 * `channelNameLocalized`, its logo and the verified flag. Up next mixes channels with and without Arabic names and
 * logos, and a video nobody has watched yet (its date alone).
 */
internal object WatchChannelCatalog : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
    const val MAIN_ID = "kahf"
    private const val NUR_ID = "c-nur"
    private const val AVATAR = "fixture:avatars/nur.png"

    private fun video(
        thumb: String,
        en: String,
        ar: String,
        channel: Triple<String, String, String?>,
        views: Long,
        seconds: Long,
        publishedAt: String,
        avatar: String? = null,
        verified: Boolean = false
    ) = VideoSummary(
        id = thumb,
        title = LocalizedText(en, mapOf("ar" to ar)),
        thumbnailUrl = "${FIXTURE_THUMBS}$thumb.jpg",
        durationSeconds = seconds,
        views = views,
        channelId = channel.first,
        channelName = channel.second,
        publishedAt = publishedAt,
        category = null,
        localizedChannelName = LocalizedText(channel.second, channel.third?.let { mapOf("ar" to it) }.orEmpty()),
        channelAvatarUrl = avatar,
        channelVerified = verified
    )

    private val nur = Triple(NUR_ID, "Majalis An-Nur", "مجالس النور")
    private val bayan = Triple("c-bayan", "Bayan", "بيان")
    private val rihla = Triple("c-rihla", "Rihla Travels", null)

    private val main = video(
        MAIN_ID,
        "Surat Al-Kahf, full recitation",
        "سورة الكهف كاملة",
        nur,
        48_200,
        2_710,
        "2026-12-15T17:32:00Z",
        AVATAR,
        verified = true
    )

    private val related = listOf(
        video("juzamma", "Juz Amma, calm recitation", "جزء عمّ بتلاوة هادئة", nur, 154_000, 3_420, "2026-11-20T08:00:00Z", AVATAR, true),
        video("asr", "Reflections on Surat Al-Asr", "تأملات في سورة العصر", bayan, 0, 960, "2026-12-18T09:00:00Z"),
        video("townmasjid", "Building a masjid in a small town", "بناء مسجد في بلدة صغيرة", rihla, 18_900, 1_320, "2026-10-02T12:00:00Z"),
        video("hijrah", "The story of the Hijrah", "قصة الهجرة", nur, 31_500, 2_220, "2025-12-01T12:00:00Z", AVATAR, true)
    )

    override suspend fun video(id: String) = VideoDetail(
        summary = if (id == MAIN_ID) main else related.first { it.id == id },
        description = LocalizedText(
            "The whole of Surat Al-Kahf in one sitting, recited for Friday. Chapters mark each story.",
            mapOf("ar" to "سورة الكهف كاملة في جلسة واحدة، تلاوة ليوم الجمعة. الفصول تحدد كل قصة.")
        ),
        playUrl = "https://cdn.example/kahf/playlist.m3u8",
        availableResolutions = listOf("360p", "720p"),
        chapters = listOf(
            Chapter("c0", 0.0, 214.0, LocalizedText("Opening verses", mapOf("ar" to "الآيات الأولى"))),
            Chapter("c1", 214.0, 905.0, LocalizedText("The people of the cave", mapOf("ar" to "أصحاب الكهف")))
        ),
        subtitles = emptyList(),
        likes = 3_120,
        // The shared fake thread holds four comments: the pill and the comments card agree.
        commentsCount = 4,
        tags = emptyList(),
        isLive = false,
        isReady = true,
        ownerUserId = "u-nur-owner"
    )

    override suspend fun related(video: VideoDetail, limit: Int) = related

    private val channelEntity = DiscoveryEntity(
        NUR_ID,
        name = nur.second,
        nameLocalized = mapOf("ar" to nur.third!!),
        handle = "majalis-nur",
        avatarUrl = AVATAR,
        subscribersCount = 1_200,
        coverUrl = "${FIXTURE_THUMBS}kahf-frame.jpg",
        description = "Recitations and gatherings of remembrance.",
        descriptionLocalized = mapOf("ar" to "تلاوات ومجالس ذكر.")
    )

    private val channelVideos = (listOf(main) + related.filter { it.channelId == NUR_ID }).map {
        DiscoveryEntity(
            id = it.id,
            title = it.title.fallback,
            titleLocalized = it.title.translations,
            duration = it.durationSeconds?.toDouble(),
            thumbnailUrl = it.thumbnailUrl,
            views = it.views,
            dateCreated = it.publishedAt,
            channelAvatarUrl = AVATAR,
            channelId = NUR_ID,
            channelName = nur.second,
            channelNameLocalized = mapOf("ar" to nur.third!!)
        )
    }

    override suspend fun publicChannel(id: String, byHandle: Boolean) = PublicChannel(
        channel = channelEntity,
        tabs = listOf(
            PublicChannelTab("home", "Home", mapOf("ar" to "الرئيسية")),
            PublicChannelTab("videos", "Videos", mapOf("ar" to "مرئيات")),
            PublicChannelTab("about", "About", mapOf("ar" to "عن القناة"))
        ),
        defaultTab = "home",
        sections = listOf(
            PublicChannelSection("uploads", "recent_uploads", populatedContent = PublicChannelSectionContent(videos = channelVideos))
        )
    )

    override suspend fun publicChannelContent(channelId: String, tab: String, cursor: String?) = PublicChannelPage(channelVideos)
}
