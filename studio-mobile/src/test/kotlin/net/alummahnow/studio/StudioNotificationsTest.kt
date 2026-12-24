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
        assertEquals(false, hasNativeStudioDestination("/ar/studio/channel/content/live/stream"))
        assertEquals(false, hasNativeStudioDestination("/en/studio/channel/content/youtube"))
        assertEquals(true, hasNativeStudioDestination("/en/studio/channel/settings/permissions"))
        assertEquals(false, hasNativeStudioDestination("/en/studio/channel/settings/customization"))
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
