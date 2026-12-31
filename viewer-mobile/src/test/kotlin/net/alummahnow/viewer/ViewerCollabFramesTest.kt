package net.alummahnow.viewer

import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import java.util.TimeZone
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.notifications.NotificationBadge
import net.alummahnow.core.bridge.notifications.NotificationEntry
import net.alummahnow.core.bridge.notifications.NotificationQuietHours
import net.alummahnow.core.bridge.notifications.NotificationSettings
import net.alummahnow.core.bridge.notifications.NotificationsPage
import net.alummahnow.core.bridge.notifications.NotificationsRepository
import net.alummahnow.core.bridge.notifications.QuietHoursPatch
import net.alummahnow.core.bridge.safety.ViewerBlockStore
import net.alummahnow.core.bridge.viewer.CommentAuthor
import net.alummahnow.core.bridge.viewer.CommentAuthorRole
import net.alummahnow.design.format.LocalNowMs
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.feature.viewer.notifications.NotificationsSheet
import net.alummahnow.feature.viewer.shorts.ShortsStart
import net.alummahnow.feature.viewer.terms.ViewerTermsStore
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

/** Every place that names the channels of one video, in the app's shell: goldens recorded on Linux. */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerCollabFramesTest(private val look: ViewerEngagementFramesTest.Look, private val tablet: Boolean) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val account = FakeViewerRepository(look.ar)
    private val zone = TimeZone.getDefault()

    @Before
    fun qualifiers() {
        val device = if (tablet) "w1024dp-h640dp-land-xhdpi" else "w360dp-h800dp-port-xhdpi"
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-$device")
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Riyadh"))
        WatchedThisSession.clear()
    }

    @After
    fun restore() {
        TimeZone.setDefault(zone)
        // It outlives a test, and orders "Up next" of the tests after this one
        WatchedThisSession.clear()
    }

    private fun show(content: @Composable () -> Unit) = compose.setContent {
        AunTheme(mode = look.mode) {
            CompositionLocalProvider(LocalNowMs provides { FIXTURE_NOW.toEpochMilli() }) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { WithFixtureImages(content) }
            }
        }
    }

    private fun open(route: String, main: VideoSummary = CreditFixture.two, vararg subscribedTo: String) = show {
        DiscoveryFrameShell(CreditCatalog(main, look.ar), route, look.ar, CreditViewer(account, *subscribedTo))
    }

    private fun wait(tag: String) = compose.waitUntil(TIMEOUT_MS) {
        compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitText(text: String) = compose.waitUntil(TIMEOUT_MS) {
        compose.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun swipeUp() = compose.onRoot().performTouchInput {
        swipeUp(startY = bottom * 0.8f, endY = bottom * 0.3f, durationMillis = 1_000)
    }

    /** The sheet opens at half height; its handle takes it to the whole screen. */
    private fun expandSheet() = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Expand))
        .performSemanticsAction(SemanticsActions.Expand)

    private fun capture(name: String) {
        compose.waitForIdle()
        val size = if (tablet) "tablet" else "phone"
        captureScreenRoboImage("src/test/screenshots/viewer_collab_${name}_${look.file}_$size.png")
    }

    @Test
    fun cards() {
        open(Routes.HOME)
        wait("card-credit")
        // The names of the first card are under a picture as high as the tablet's screen
        if (tablet) swipeUp()
        capture("cards")
    }

    @Test
    fun watch() {
        open(Routes.watch(CreditFixture.two.id))
        wait("watch-credit")
        capture("watch")
    }

    @Test
    fun watchSubscribedToAll() {
        open(Routes.watch(CreditFixture.four.id), CreditFixture.four, *CreditFixture.four.channelIds())
        wait("watch-credit")
        waitText(if (look.ar) "مشترك" else "Subscribed")
        capture("watch_all")
    }

    @Test
    fun sheet() {
        open(Routes.watch(CreditFixture.four.id), CreditFixture.four, CreditFixture.nur.id, CreditFixture.rihla.id)
        wait("watch-credit-subscribe")
        compose.onNodeWithTag("watch-credit-subscribe").performClick()
        wait("credit-sheet")
        capture("sheet")
    }

    @Test
    fun sheetMadeForKids() {
        open(Routes.watch(CreditFixture.kids.id), CreditFixture.kids)
        wait("watch-credit-names")
        compose.onNodeWithTag("watch-credit-names").performClick()
        wait("credit-sheet")
        capture("sheet_kids")
    }

    @Test
    fun comments() {
        val owner = CommentAuthor("u-nur", CreditFixture.nur.id, CreditFixture.nur.label(look.language), CreditFixture.nur.avatarUrl, null)
        val guest = CommentAuthor("u-bayan", CreditFixture.bayan.id, CreditFixture.bayan.label(look.language), null, null)
        account.commentsList[0] = account.commentsList[0].copy(author = owner, authorRole = CommentAuthorRole.CREATOR)
        account.commentsList[1] = account.commentsList[1].copy(author = guest, authorRole = CommentAuthorRole.COLLABORATOR)
        open(Routes.watch(CreditFixture.two.id))
        wait("comments-entry")
        compose.onNodeWithTag("comments-entry").performScrollTo().performClick()
        wait("comment-role-collaborator")
        capture("comments")
    }

    @Test
    fun channelHome() {
        open(Routes.channel(CreditFixture.bayan.id))
        val title = if (look.ar) "التعاونات" else "Collaborations"
        waitText(title)
        capture("channel_home")
        swipeUp()
        capture("channel_collaborations")
    }

    @Test
    fun shorts() {
        val base = CreditCatalog(CreditFixture.four, look.ar)
        val catalog = object : CatalogRepository by base {
            override suspend fun publicShorts(after: String?) = VideoFeedPage(emptyList())
            override suspend fun video(id: String) = base.video(id).let {
                it.copy(
                    summary = it.summary.copy(
                        thumbnailUrl = "${FIXTURE_THUMBS}kahf-portrait.jpg",
                        title = LocalizedText("Reflection", mapOf("ar" to "تأمل قصير"))
                    ),
                    isShort = true,
                    sharesCount = 24
                )
            }
        }
        show {
            ShortsReel(
                catalog,
                ShortsStart(CreditFixture.four.id),
                PausedPlayer(CreditFixture.four.id, 20_000),
                {},
                {},
                blocked = { _, _ -> false },
                viewer = CreditViewer(account),
                community = CommunityHooks(ViewerTermsStore(), ViewerBlockStore()) {}
            )
        }
        wait("watch-credit")
        capture("shorts")
    }

    private fun inbox(entries: List<NotificationEntry>) = show {
        NotificationsSheet(
            CollabNotifications(entries),
            quietHoursEnabled = true,
            onBadgeChange = {},
            onOpenAction = { _, _ -> },
            onDismiss = {}
        )
    }

    @Test
    fun notices() {
        inbox(NOTICES)
        wait("notification-n-Invited")
        expandSheet()
        capture("notices")
    }

    /** The end of the inbox: the last notices, and the setting under them. */
    @Test
    fun noticesSetting() {
        inbox(NOTICES.takeLast(4))
        wait("notifications-collaborations")
        expandSheet()
        compose.onNodeWithTag("quiet-hours-switch").performScrollTo()
        capture("notices_setting")
    }

    companion object {
        private const val TIMEOUT_MS = 10_000L

        /** Dark in both languages on both sizes, and the light theme on a phone. */
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_tablet={1}")
        fun params(): List<Array<Any>> = listOf(
            arrayOf(ViewerEngagementFramesTest.Look.EN_DARK, false),
            arrayOf(ViewerEngagementFramesTest.Look.AR_DARK, false),
            arrayOf(ViewerEngagementFramesTest.Look.EN_DARK, true),
            arrayOf(ViewerEngagementFramesTest.Look.AR_DARK, true),
            arrayOf(ViewerEngagementFramesTest.Look.AR_LIGHT, false)
        )
    }
}

private val ViewerEngagementFramesTest.Look.language get() = if (ar) "ar" else "en"

private fun VideoSummary.channelIds() = (listOfNotNull(channelId) + collaborators.map { it.id }).toTypedArray()

/** One notice of each kind, as the server stores them: names and titles in both languages. */
internal val NOTICES = listOf(
    "Invited",
    "Accepted",
    "Declined",
    "Withdrawn",
    "Removed",
    "RemovedByTeam",
    "CancelledByTeam",
    "FileReplaced",
    "AudienceChanged",
    "TakenDown"
).mapIndexed { index, kind ->
    NotificationEntry(
        id = "n-$kind",
        category = "collaborations",
        notificationType = "info",
        notificationKey = "collaboration$kind",
        isUnread = index < 2,
        createdAtMs = FIXTURE_NOW.minusSeconds(86_400L * index).toEpochMilli(),
        params = mapOf(
            "ownerChannel" to "Majalis An-Nur",
            "ownerChannel_ar" to "مجالس النور",
            "channel" to "Bayan",
            "channel_ar" to "بيان",
            "videoTitle" to "Surat Al-Kahf, full recitation",
            "videoTitle_ar" to "سورة الكهف كاملة",
            "reason" to "The channel did not take part in this video.",
            "reason_ar" to "لم تشارك القناة في هذا المرئي."
        ),
        actionUrl = "/en/studio/content/invitations"
    )
}

/** The inbox and the settings of a server with collaborations on, or off with [offered] false. */
internal class CollabNotifications(
    private val entries: List<NotificationEntry> = NOTICES,
    private val offered: Boolean = true,
    var isSaveRefused: Boolean = false
) : NotificationsRepository {
    var saved = NotificationSettings(emptyMap(), listOfNotNull("comments", "collaborations".takeIf { offered }))
    override suspend fun badge() = NotificationBadge()
    override suspend fun list(limit: Int, cursor: String?) = NotificationsPage(entries, NotificationBadge())
    override suspend fun markSeen(ids: List<String>) = NotificationBadge()
    override suspend fun markAllRead() = NotificationBadge()
    override suspend fun quietHours() = NotificationQuietHours()
    override suspend fun updateQuietHours(patch: QuietHoursPatch) = NotificationQuietHours()
    override suspend fun settings() = saved
    override suspend fun setCategory(category: String, on: Boolean): NotificationSettings {
        if (isSaveRefused) error("server said no")
        saved = saved.copy(settings = saved.settings + (category to on))
        return saved
    }
}
