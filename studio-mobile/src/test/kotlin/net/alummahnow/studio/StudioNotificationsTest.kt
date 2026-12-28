package net.alummahnow.studio

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.test.runTest
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.links.AppLink
import net.alummahnow.core.bridge.links.AppLinkParser
import net.alummahnow.core.bridge.links.StudioSection
import net.alummahnow.core.bridge.notifications.NotificationBadge
import net.alummahnow.core.bridge.notifications.NotificationEntry
import net.alummahnow.core.bridge.notifications.NotificationMenuOpenMode
import net.alummahnow.core.bridge.notifications.NotificationQuietHours
import net.alummahnow.core.bridge.notifications.NotificationsPage
import net.alummahnow.core.bridge.notifications.NotificationsRepository
import net.alummahnow.core.bridge.notifications.QuietHoursPatch
import net.alummahnow.design.theme.AunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class StudioNotificationsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun badgeFollowsMenuModeAndHidesWhenUnavailable() = runTest {
        val inbox = StudioInboxState()
        val repo = FakeStudioNotifications()
        inbox.refreshBadge(repo)
        assertEquals(2, inbox.badgeCount)
        repo.count = repo.count.copy(menuOpen = NotificationMenuOpenMode.READ)
        inbox.refreshBadge(repo)
        assertEquals(5, inbox.badgeCount)
        repo.failure = CoreError.Http(503)
        inbox.refreshBadge(repo)
        assertNull(inbox.badgeCount)
    }

    @Test
    @Config(qualifiers = "ar-ldrtl")
    fun arabicBadgeAndBellAction() {
        var opened = false
        compose.setContent {
            AunTheme {
                StudioTopBar(
                    title = "المحتوى",
                    identity = null,
                    railAligned = false,
                    onAccount = {},
                    notificationBadgeCount = 2,
                    onNotifications = { opened = true }
                )
            }
        }
        compose.onNodeWithTag("studio-notifications-badge", useUnmergedTree = true).assertTextEquals("٢")
        compose.onNodeWithTag("studio-notifications").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(true, opened) }
    }

    @Test
    fun unavailableBellIsAbsentAndZeroCountHasNoBadge() {
        val inbox = StudioInboxState()
        compose.setContent {
            AunTheme {
                StudioTopBar("Content", null, true, {}, inbox.badgeCount)
            }
        }
        compose.onNodeWithTag("studio-notifications").assertDoesNotExist()
        compose.runOnIdle { inbox.badgeCount = 0 }
        compose.onNodeWithTag("studio-notifications").assertIsDisplayed()
        compose.onNodeWithTag("studio-notifications-badge", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun studioPagesWithoutAnAndroidScreenKeepTheirWebDestination() {
        assertEquals(true, hasNativeStudioDestination("/ar/studio/channel/content/videos/vid/edit"))
        assertEquals(true, hasNativeStudioDestination("/app/studio/channel/analytics"))
        assertEquals(true, hasNativeStudioDestination("/ar/studio/channel/content/live/stream"))
        assertEquals(false, hasNativeStudioDestination("/ar/studio/channel/content/live"))
        assertEquals(false, hasNativeStudioDestination("/en/studio/channel/content/youtube"))
        assertEquals(true, hasNativeStudioDestination("/en/studio/channel/settings/permissions"))
        assertEquals(false, hasNativeStudioDestination("/en/studio/channel/settings/customization"))
    }

    /** What the server sends for every notification Studio can get, and whether Studio has the screen or the website does. */
    @Test
    fun everyNotificationHasAScreenOrAPageInEnglishAndArabic() {
        val web = listOf(
            "newVideo" to "/video/v1", "liveStarted" to "/live/s1", "liveSoon" to "/live/s1",
            "premiereCancelled" to "/studio/ca/content/live", "newPost" to "/post/p1", "commentReply" to "/post/p1",
            "newComment" to "/video/v1", "newSubscriber" to "/channels/c2", "accountWarning" to "/community-guidelines",
            "reviewRejected" to "/studio/ca/content/posts", "reviewNeeded" to "/moderation/review/r1",
            "youtubeImportFinished" to "/studio/ca/content/youtube?import=i1", "channelMemberRemoved" to "/channels/ca",
            "tierRequestApproved" to "/upgrade", "tierRequestDeclined" to "/upgrade", "tierRequestReceived" to "/upgrade",
            "tierChanged" to "/upgrade", "channelMovedIn" to "/channels/ca", "channelMovedOutByTeam" to "/channels/ca",
            "channelMovedOutByTeamWithReason" to "/channels/ca", "channelHandleChangedByTeam" to "/channels/ca",
            "channelDesignResetByTeam" to "/studio/ca/customisation/design", "channelMoveOffered" to "/channel-moves/m1",
            "channelMoveAccepted" to "/channel-moves/m1", "channelMoveDeclined" to "/channel-moves/m1",
            "channelMoveCancelled" to "/channel-moves/m1", "channelMoveStopped" to "/channel-moves/m1"
        )
        val studio = listOf(
            Triple("uploadReady", "/video/v1", AppLink.Studio(videoId = "v1")),
            Triple("uploadFailed", "/video/v1/edit", AppLink.Studio(videoId = "v1")),
            Triple("reviewApproved", "/studio/video/v1/edit", AppLink.Studio(videoId = "v1")),
            Triple("reviewApproved", "/studio/ca/content/live/s1", AppLink.Studio("ca", StudioSection.LIVE, streamId = "s1")),
            Triple("reviewRejected", "/studio", AppLink.Studio()),
            Triple("postCommentHeld", "/studio/ca/comments?tab=held", AppLink.Studio("ca", StudioSection.DASHBOARD)),
            Triple("videoCommentHeld", "/studio/ca/comments?tab=held", AppLink.Studio("ca", StudioSection.DASHBOARD)),
            Triple("commentEditHeld", "/studio/ca/comments?tab=held", AppLink.Studio("ca", StudioSection.DASHBOARD)),
            Triple("channelRoleChanged", "/studio/ca", AppLink.Studio("ca", StudioSection.DASHBOARD))
        )
        for (language in listOf("en", "ar")) {
            fun opened(key: String, path: String) = localizeStudioNotificationPath(studioNotificationTarget(path, key), language)
            for ((key, path) in web) {
                val target = opened(key, path)
                assertEquals(key, "/$language$path", target)
                val parsed = AppLinkParser.parse("https://${BuildConfig.WEB_HOST}$target", BuildConfig.WEB_HOST)
                assertEquals(key, false, parsed is AppLink.Studio && hasNativeStudioDestination(target.substringBefore('?')))
                assertEquals(key, null, teamDestination(target))
            }
            for ((key, path, link) in studio) {
                val target = opened(key, path)
                assertEquals(key, true, hasNativeStudioDestination(target))
                val parsed = AppLinkParser.parse("https://${BuildConfig.WEB_HOST}$target", BuildConfig.WEB_HOST)
                assertEquals(key, link.copy(lang = language), parsed)
            }
            assertEquals(TeamDestination.Invitations, teamDestination(opened("channelInviteReceived", "/settings/channel-invites")))
            for (key in listOf("channelInviteAccepted", "channelMemberLeft", "channelRoleChanged")) {
                val team = teamDestination(opened(key, "/settings/channel/ca/team"))
                assertEquals(key, "ca", (team as TeamDestination.Permissions).link.channelId)
            }
        }
    }

    @Test
    fun onlyAnUploadsOwnNotificationOpensTheEditor() {
        val site = "https://${BuildConfig.WEB_HOST}"
        assertEquals("$site/ar/studio/video/v1/edit", studioNotificationTarget("$site/ar/video/v1", "uploadReady"))
        assertEquals("$site/ar/video/v1", studioNotificationTarget("$site/ar/video/v1", "newComment"))
        assertEquals("$site/ar/video/v1", studioNotificationTarget("$site/ar/video/v1", null))
        assertEquals("/upgrade", studioNotificationTarget("/upgrade", "uploadReady"))
    }

    @Test
    fun sameSiteRoutingKeepsLocaleAndRejectsOtherHosts() {
        assertEquals("/ar/video/abc?t=30", localizeStudioNotificationPath("/video/abc?t=30", "ar"))
        assertEquals("/en/studio/video/abc/edit", localizeStudioNotificationPath("/en/studio/video/abc/edit", "ar"))
        assertEquals(false, isStudioWebTarget("https://${BuildConfig.WEB_HOST}.example.org/video/abc"))
    }
}

internal class FakeStudioNotifications : NotificationsRepository {
    var count = NotificationBadge(unreadCount = 5, unseenCount = 2)
    var failure: CoreError? = null
    var items = listOf(
        NotificationEntry("notice", "viewer", "new", "newVideo", true, 0, actionUrl = "/video/target")
    )
    val seen = mutableListOf<List<String>>()

    override suspend fun badge(): NotificationBadge {
        failure?.let { throw it }
        return count
    }

    override suspend fun list(limit: Int, cursor: String?) = NotificationsPage(items, badge())

    override suspend fun markSeen(ids: List<String>): NotificationBadge {
        seen += ids
        count = count.copy(unseenCount = 0)
        return count
    }

    override suspend fun markAllRead(): NotificationBadge = NotificationBadge()

    override suspend fun quietHours() = NotificationQuietHours()

    override suspend fun updateQuietHours(patch: QuietHoursPatch) = NotificationQuietHours(enabled = patch.enabled == true)
}
