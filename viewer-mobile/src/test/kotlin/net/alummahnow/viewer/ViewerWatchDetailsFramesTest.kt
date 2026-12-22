package net.alummahnow.viewer

import android.content.Context
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import java.time.Instant
import java.util.TimeZone
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flowOf
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.DiscoveryEntity
import net.alummahnow.core.bridge.catalog.PublicPlaylist
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.notifications.CalendarEvent
import net.alummahnow.core.bridge.notifications.EventsFilter
import net.alummahnow.core.bridge.notifications.EventsRepository
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.core.bridge.viewer.CommentAuthor
import net.alummahnow.core.bridge.viewer.CommentSort
import net.alummahnow.core.bridge.viewer.CommentsPage
import net.alummahnow.core.bridge.viewer.ViewerComment
import net.alummahnow.core.bridge.viewer.ViewerCreatorNavigation
import net.alummahnow.core.bridge.viewer.ViewerRejected
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.design.format.LocalNowMs
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.fixtures.FakeViewerRepository
import net.alummahnow.fixtures.PausedPlayer
import net.alummahnow.player.WatchedThisSession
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
 * The rest of the watch page as on the website (#165): the action row (comment count, Share, Watch later, Save,
 * Download, ⋯ or Edit video), the share sheet, Report in the app, the description with times that seek and links,
 * comments with how long ago, times and the owner's Approve, the playlist pane, and the related list's loading and
 * failure states. A channel with an Arabic name («مجالس النور»). Roborazzi goldens (recorded on Linux): en and ar,
 * dark and light, phone and tablet. One activity per frame.
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerWatchDetailsFramesTest(private val look: ViewerEngagementFramesTest.Look, private val tablet: Boolean) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val suffix get() = "${look.file}_${if (tablet) "tablet" else "phone"}"
    private val zone = TimeZone.getDefault()

    @Before
    fun qualifiers() {
        val device = if (tablet) "w1024dp-h640dp-land-xhdpi" else "w411dp-h891dp-port-xxhdpi"
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-$device")
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Riyadh"))
        WatchedThisSession.clear()
    }

    @After
    fun restore() {
        TimeZone.setDefault(zone)
        WatchedThisSession.clear()
    }

    /** How the page is set up for one frame. */
    private data class Setup(
        val owner: Boolean = false,
        val related: RelatedMode = RelatedMode.LOADED,
        val playlist: Boolean = false,
        val downloadFails: Boolean = false
    )

    private enum class RelatedMode { LOADED, LOADING, FAILED }

    private fun show(setup: Setup = Setup()) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val session = FakeAccountSession()
        session.sign(if (look.ar) FakeAccountSession.SALMA.copy(displayName = "سلمى حداد") else FakeAccountSession.SALMA)
        val base = SignInContainer(context, session, arabic = look.ar)
        val viewer = DetailsViewer(look.ar, setup.downloadFails, setup.owner)
        val catalog = DetailsCatalog(look.ar, setup)
        val container = object : ViewerContainer by base {
            override val catalog: CatalogRepository = catalog
            override val viewer: ViewerRepository = viewer

            // The app asks for the repository of the identity it acts as: answer with this frame's viewer
            override fun viewerFor(userId: String?, channelId: String?) = this.viewer
            override val events = object : EventsRepository {
                // The account's `offlineDownloads` switch is on: the Download pill shows.
                override suspend fun viewerFeatures() = UserFeatures(setOf(UserFeatures.OFFLINE_DOWNLOADS))
                override suspend fun upcomingEvents(filter: EventsFilter, limit: Int) = emptyList<CalendarEvent>()
            }
        }
        val route = Routes.watch(WatchChannelCatalog.MAIN_ID, list = if (setup.playlist) PLAYLIST_ID else null)
        // Paused at 3:34, where the story of the cave begins: Share offers "Start at 3:34".
        val player = PausedPlayer(WatchChannelCatalog.MAIN_ID, DURATION_MS, POSITION_MS, bufferedMs = POSITION_MS + 60_000)
        compose.setContent {
            AunTheme(mode = look.mode) {
                CompositionLocalProvider(LocalNowMs provides { NOW }) {
                    WithFixtureImages {
                        ViewerNavHost(container, false, flowOf(route), {}, { false }, rememberPlayer = { player })
                    }
                }
            }
        }
        waitForTag("watch-channel")
        waitForTag("watch-download-button")
    }

    private fun waitForTag(tag: String) =
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }

    private fun capture(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("src/test/screenshots/${name}_$suffix.png")
    }

    private val list get() = if (tablet) "watch-related-list" else "watch-list"

    @Test
    fun actions() {
        show()
        waitForTag("watch-related-title")
        capture("watch_details_actions")
        // The website's ladder at these widths: the tablet's details column (as wide as the website's at 1024px)
        // keeps every label; the phone's drops the labels of Share, Watch later, Save and Download to icons.
        val labelled = SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)
        for (tag in listOf("share-button", "watch-download-button")) {
            compose.onNodeWithTag(tag).assert(if (tablet) labelled else !labelled)
        }
    }

    /** The end of the action row: Download and the ⋯ menu with Report and Block channel. */
    @Test
    fun moreMenu() {
        show()
        compose.onNodeWithTag("watch-more-actions").performScrollTo().performClick()
        waitForTag("watch-more-report")
        capture("watch_details_more")
    }

    @Test
    fun report() {
        show()
        compose.onNodeWithTag("watch-more-actions").performScrollTo().performClick()
        waitForTag("watch-more-report")
        compose.onNodeWithTag("watch-more-report").performClick()
        waitForTag("report-dialog")
        compose.onNodeWithTag("report-spam").performClick()
        capture("watch_details_report")
    }

    @Test
    fun share() {
        show()
        compose.onNodeWithTag("share-button").performScrollTo().performClick()
        waitForTag("share-dialog")
        compose.onNodeWithTag("share-at-time").performClick()
        capture("watch_details_share")
    }

    @Test
    fun description() {
        show()
        compose.onNodeWithTag("watch-description").performClick()
        waitForTag("watch-description-text")
        compose.onNodeWithTag("watch-list").performScrollToNode(hasTestTag("watch-description"))
        capture("watch_details_description")
    }

    @Test
    fun comments() {
        show()
        compose.onNodeWithTag("video-comments-count").performScrollTo().performClick()
        waitForTag("comments-list")
        waitForTag("comment-text-k1")
        capture("watch_details_comments")
    }

    /** The video's owner: Edit video instead of ⋯, and Approve on the comment held for review. */
    @Test
    fun owner() {
        show(Setup(owner = true))
        waitForTag("video-owner-edit-link")
        compose.onNodeWithTag("video-owner-edit-link").performScrollTo()
        capture("watch_details_owner")
    }

    @Test
    fun ownerComments() {
        show(Setup(owner = true))
        compose.onNodeWithTag("video-comments-count").performScrollTo().performClick()
        waitForTag("comment-approve-k2")
        capture("watch_details_owner_comments")
    }

    @Test
    fun playlist() {
        show(Setup(playlist = true))
        waitForTag("playlist-pane-list")
        if (!tablet) compose.onNodeWithTag("watch-list").performScrollToNode(hasTestTag("playlist-pane"))
        capture("watch_details_playlist")
    }

    @Test
    fun relatedLoading() {
        show(Setup(related = RelatedMode.LOADING))
        waitForTag("watch-related-loading")
        if (!tablet) compose.onNodeWithTag(list).performScrollToNode(hasTestTag("watch-related-loading"))
        capture("watch_details_related_loading")
    }

    @Test
    fun relatedFailed() {
        show(Setup(related = RelatedMode.FAILED))
        waitForTag("watch-related-failed")
        if (!tablet) compose.onNodeWithTag(list).performScrollToNode(hasTestTag("watch-related-retry"))
        capture("watch_details_related_failed")
    }

    @Test
    fun downloadFailed() {
        show(Setup(downloadFails = true))
        compose.onNodeWithTag("watch-download-button").performScrollTo().performClick()
        waitForTag("watch-download-error")
        capture("watch_details_download_failed")
    }

    /** The watch page's video with a description that names times and a page, downloadable, and a playlist it is in. */
    private class DetailsCatalog(private val arabic: Boolean, private val setup: Setup) : CatalogRepository by WatchChannelCatalog {
        override suspend fun video(id: String): VideoDetail = WatchChannelCatalog.video(id).let { v ->
            v.copy(
                description = LocalizedText(
                    "The whole of Surat Al-Kahf in one sitting, recited for Friday.\n\n" +
                        "3:34 The people of the cave\n21:05 Musa and al-Khidr\n35:40 Dhul-Qarnayn\n\n" +
                        "Read along: https://quran.com/18",
                    mapOf(
                        "ar" to "سورة الكهف كاملة في جلسة واحدة، تلاوة ليوم الجمعة.\n\n" +
                            "3:34 أصحاب الكهف\n21:05 موسى والخضر\n35:40 ذو القرنين\n\n" +
                            "النص للمتابعة: https://quran.com/18"
                    )
                ),
                commentsCount = 3,
                downloadable = true,
                ownerUserId = if (setup.owner) FakeAccountSession.SALMA.userId else v.ownerUserId
            )
        }

        override suspend fun related(video: VideoDetail, limit: Int) = when (setup.related) {
            RelatedMode.LOADED -> WatchChannelCatalog.related(video, limit)
            RelatedMode.LOADING -> awaitCancellation()
            RelatedMode.FAILED -> throw CoreError.Network(java.io.IOException("offline"))
        }

        override suspend fun publicPlaylist(id: String): PublicPlaylist {
            val main = WatchChannelCatalog.video(WatchChannelCatalog.MAIN_ID).summary
            val others = WatchChannelCatalog.related(WatchChannelCatalog.video(WatchChannelCatalog.MAIN_ID), 12)
            return PublicPlaylist(
                DiscoveryEntity(
                    id = PLAYLIST_ID,
                    title = "Friday recitations",
                    titleLocalized = mapOf("ar" to "تلاوات الجمعة"),
                    channelName = "Majalis An-Nur",
                    channelNameLocalized = mapOf("ar" to "مجالس النور"),
                    videosCount = 5
                ),
                // Al-Kahf is the second of five.
                listOf(others[0], main) + others.drop(1)
            )
        }
    }

    /** Salma's account, with the video's comments (times in them, one held for review) and Download's answer. */
    private class DetailsViewer(private val arabic: Boolean, private val downloadFails: Boolean, private val owner: Boolean) :
        ViewerRepository by FakeViewerRepository(arabic) {
        override suspend fun creatorNavigation() = ViewerCreatorNavigation(channelIds = if (owner) setOf("c-nur") else emptySet())

        private fun at(iso: String) = Instant.parse(iso).toEpochMilli()

        private val yusuf = CommentAuthor("u-yusuf", null, if (arabic) "يوسف الأحمد" else "Yusuf Al-Ahmad", null, null)
        private val maryam = CommentAuthor("u-maryam", null, if (arabic) "مريم سعيد" else "Maryam Saeed", null, null)
        private val nur = CommentAuthor("u-nur-owner", "c-nur", if (arabic) "مجالس النور" else "Majalis An-Nur", null, null)

        override suspend fun comments(videoId: String, sort: CommentSort, cursor: String?) = CommentsPage(
            listOf(
                ViewerComment(
                    "k1",
                    if (arabic) "قصة أصحاب الكهف تبدأ عند 3:34، ما شاء الله." else "The people of the cave start at 3:34. Beautiful.",
                    yusuf,
                    at("2026-12-18T10:00:00Z"),
                    12,
                    0,
                    isLiked = false,
                    isEdited = false,
                    isPinned = false,
                    isHeld = false
                ),
                ViewerComment(
                    "k2",
                    if (arabic) "موسى والخضر من 21:05 أحب جزء إليّ." else "Musa and al-Khidr from 21:05 is my favourite part.",
                    maryam,
                    at("2026-12-15T09:00:00Z"),
                    0,
                    0,
                    isLiked = false,
                    isEdited = false,
                    isPinned = false,
                    isHeld = true
                ),
                ViewerComment(
                    "k3",
                    if (arabic) "الحلقة التالية يوم الجمعة بإذن الله." else "The next recitation is on Friday.",
                    nur,
                    at("2026-12-11T12:00:00Z"),
                    48,
                    0,
                    isLiked = false,
                    isEdited = true,
                    isPinned = true,
                    isHeld = false
                )
            ),
            null,
            total = 3
        )

        override suspend fun videoDownload(videoId: String) = if (downloadFails) {
            throw ViewerRejected("download_rate_limited", 429)
        } else {
            net.alummahnow.core.bridge.viewer.VideoDownloadLink("https://cdn.example/dl/kahf/r1/surat-al-kahf.mp4", 120_000_000)
        }
    }

    companion object {
        private const val TIMEOUT_MS = 10_000L
        private const val PLAYLIST_ID = "pl-friday"
        private const val DURATION_MS = 2_710_000L
        private const val POSITION_MS = 214_000L
        private val NOW = Instant.parse("2026-12-18T12:00:00Z").toEpochMilli()

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_tablet={1}")
        fun params(): List<Array<Any>> =
            ViewerEngagementFramesTest.Look.entries.flatMap { look -> listOf(false, true).map { arrayOf<Any>(look, it) } }
    }
}
