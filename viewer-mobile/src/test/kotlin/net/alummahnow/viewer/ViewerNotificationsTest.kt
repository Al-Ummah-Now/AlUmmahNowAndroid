package net.alummahnow.viewer

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.notifications.CalendarEvent
import net.alummahnow.core.bridge.notifications.EventsFilter
import net.alummahnow.core.bridge.notifications.EventsRepository
import net.alummahnow.core.bridge.notifications.NotificationBadge
import net.alummahnow.core.bridge.notifications.NotificationEntry
import net.alummahnow.core.bridge.notifications.NotificationQuietHours
import net.alummahnow.core.bridge.notifications.NotificationsPage
import net.alummahnow.core.bridge.notifications.NotificationsRepository
import net.alummahnow.core.bridge.notifications.QuietHoursPatch
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.viewer.notifications.EventsCalendarSheet
import net.alummahnow.feature.viewer.notifications.NotificationsSheet
import net.alummahnow.feature.viewer.notifications.quietHoursToggle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The bell's inbox, quiet hours and the events calendar over fakes (`E22`). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerNotificationsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun entry(id: String, key: String = "newVideo", params: Map<String, String> = emptyMap(), actionUrl: String? = null) =
        NotificationEntry(
            id = id,
            category = "content",
            notificationType = "info",
            notificationKey = key,
            isUnread = true,
            createdAtMs = 1_767_000_000_000L,
            params = params,
            actionUrl = actionUrl
        )

    private class FakeNotifications(
        val pages: Map<String?, NotificationsPage>,
        var failList: Int = 0,
        var failQuietWrite: Boolean = false
    ) : NotificationsRepository {
        var quiet = NotificationQuietHours()
        val patches = mutableListOf<QuietHoursPatch>()
        override suspend fun badge() = NotificationBadge(unreadCount = 1)
        override suspend fun list(limit: Int, cursor: String?): NotificationsPage {
            if (failList > 0) {
                failList -= 1
                throw CoreError.Network(java.io.IOException("offline"))
            }
            return pages.getValue(cursor)
        }
        override suspend fun markSeen(ids: List<String>) = NotificationBadge()
        override suspend fun markAllRead() = NotificationBadge()
        override suspend fun quietHours() = quiet
        override suspend fun updateQuietHours(patch: QuietHoursPatch): NotificationQuietHours {
            patches += patch
            if (failQuietWrite) error("server said no")
            quiet = quiet.copy(enabled = patch.enabled ?: quiet.enabled, timezone = patch.timezone ?: quiet.timezone)
            return quiet
        }
    }

    private fun waitForTag(tag: String) =
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    private fun waitForText(text: String) =
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun aFailedLoadOffersRetryThenShowsTheInboxWithMore() {
        val repo = FakeNotifications(
            pages = mapOf(
                null to NotificationsPage(
                    listOf(entry("n-00000001", params = mapOf("channelName" to "Example Channel", "videoTitle" to "Tafsir"))),
                    NotificationBadge(),
                    nextCursor = "c2"
                ),
                "c2" to NotificationsPage(listOf(entry("n-00000002", key = "accountWarning")), NotificationBadge())
            ),
            failList = 1
        )
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                NotificationsSheet(repo, quietHoursEnabled = false, onBadgeChange = {}, onOpenAction = { _, _ -> }, onDismiss = {})
            }
        }
        waitForTag("sheet-error")
        compose.onNodeWithText("Try again").performClick()
        waitForTag("notification-n-00000001")
        compose.onNodeWithText("Load more").performClick()
        waitForTag("notification-n-00000002")
    }

    @Test
    fun tappingANotificationOpensItsLink() {
        val opened = mutableListOf<String>()
        val repo = FakeNotifications(
            pages = mapOf(null to NotificationsPage(listOf(entry("n-00000001", actionUrl = "/en/video/v-1")), NotificationBadge()))
        )
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                NotificationsSheet(
                    repo,
                    quietHoursEnabled = false,
                    onBadgeChange = {},
                    onOpenAction = { path, _ -> opened += path },
                    onDismiss = {}
                )
            }
        }
        waitForTag("notification-n-00000001")
        compose.onNodeWithTag("notification-n-00000001").performClick()
        assertEquals(listOf("/en/video/v-1"), opened)
    }

    @Test
    fun aFailedQuietHoursSaveRevertsTheSwitchAndSaysSo() {
        val repo = FakeNotifications(
            pages = mapOf(null to NotificationsPage(emptyList(), NotificationBadge())),
            failQuietWrite = true
        )
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                NotificationsSheet(repo, quietHoursEnabled = true, onBadgeChange = {}, onOpenAction = { _, _ -> }, onDismiss = {})
            }
        }
        waitForTag("quiet-hours-switch")
        compose.onNodeWithTag("quiet-hours-switch").performClick()
        waitForText("Couldn't save")
        assertEquals(true, repo.patches.single().enabled)
        // The prayer switch needs this device's own prayer windows; there are none yet.
        assertTrue(compose.onAllNodes(hasText("Pause during prayer times")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun turningQuietHoursOnStoresTheDeviceZoneOnlyWhenItDiffers() {
        val (next, patch) = quietHoursToggle(NotificationQuietHours(timezone = "UTC"), enabled = true, deviceZone = "Asia/Amman")
        assertEquals("Asia/Amman", next.timezone)
        assertEquals(QuietHoursPatch(enabled = true, timezone = "Asia/Amman"), patch)
        val (_, off) = quietHoursToggle(next, enabled = false, deviceZone = "Asia/Amman")
        assertEquals(QuietHoursPatch(enabled = false), off)
        assertNull(off.timezone)
    }

    @Test
    fun eventsFilterAsksTheServerForThatKind() {
        val asked = mutableListOf<EventsFilter>()
        val repo = object : EventsRepository {
            override suspend fun viewerFeatures() = UserFeatures(emptySet())
            override suspend fun upcomingEvents(filter: EventsFilter, limit: Int): List<CalendarEvent> {
                asked += filter
                return listOf(
                    CalendarEvent(
                        streamId = "s-${filter.name}",
                        channelId = "ch-1",
                        channelName = "Example Channel",
                        title = "Halqa ${filter.name}",
                        kind = "live",
                        status = "live",
                        watchPath = "/en/live/s-1"
                    )
                )
            }
        }
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) { EventsCalendarSheet(repo, onOpenEvent = {}, onDismiss = {}) }
        }
        waitForText("Halqa ALL")
        waitForText("Live now")
        compose.onNodeWithText("Halqas").performClick()
        waitForText("Halqa HALQA")
        assertEquals(listOf(EventsFilter.ALL, EventsFilter.HALQA), asked)
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
