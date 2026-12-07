package net.alummahnow.core.bridge.notifications

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationsAndEventsTest {
    @Test fun `quiet hours evaluate overnight and prayer windows cleanly`() {
        val qh = NotificationQuietHours(
            enabled = true,
            timezone = "Asia/Riyadh",
            startMinute = 1320,
            endMinute = 360,
            prayerQuietEnabled = true,
            prayerWindows = listOf(PrayerQuietWindow(startMinute = 735, endMinute = 760))
        )
        assertTrue(qh.containsMinute(1380))
        assertTrue(qh.containsMinute(120))
        assertFalse(qh.containsMinute(600))
        assertTrue(qh.containsMinute(745))
    }

    @Test fun `badge visibleCount respects seen vs read mode`() {
        val seenMode = NotificationBadge(unreadCount = 5, unseenCount = 2, menuOpen = NotificationMenuOpenMode.SEEN)
        val readMode = NotificationBadge(unreadCount = 5, unseenCount = 2, menuOpen = NotificationMenuOpenMode.READ)
        assertEquals(2, seenMode.visibleCount)
        assertEquals(5, readMode.visibleCount)
    }

    @Test fun `http notifications, events, features and push registrar talk to api-videos`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setBody(
                    """{"result":{"unreadCount":4,"unseenCount":2,"menuOpen":"seen"}}"""
                )
            )
            server.enqueue(
                MockResponse().setBody(
                    "{\"result\":{\"enabled\":true,\"timezone\":\"Asia/Amman\"," +
                        "\"startMinute\":1320,\"endMinute\":360,\"prayerQuietEnabled\":false,\"prayerWindows\":[]}}"
                )
            )
            server.enqueue(
                MockResponse().setBody(
                    """{"version":1,"features":{"eventCalendar":true,"upload":false}}"""
                )
            )
            server.enqueue(
                MockResponse().setBody(
                    "{\"result\":{\"items\":[{\"streamId\":\"str_1\",\"channelId\":\"ch_1\"," +
                        "\"channelName\":\"Al-Manar\",\"channelNameAr\":\"المنار\",\"title\":\"Weekly Halqa\"," +
                        "\"kind\":\"live\",\"eventType\":\"halqa\",\"status\":\"scheduled\"," +
                        "\"scheduledStartAt\":\"2026-11-28T19:00:00Z\",\"watchPath\":\"/live/str_1\"}," +
                        "{\"streamId\":\"str_2\",\"channelId\":\"ch_1\",\"channelName\":\"x\",\"title\":\"Off-site\"," +
                        "\"kind\":\"live\",\"status\":\"scheduled\",\"watchPath\":\"//evil.example/x\"}]}}"
                )
            )
            server.enqueue(MockResponse().setBody("""{"success":true}"""))

            val baseUrl = server.url("/").toString()
            val notifs = HttpNotificationsRepository(baseUrl, accessToken = { "tok_test" })
            val events = HttpEventsRepository(baseUrl, accessToken = { "tok_test" })
            val push = HttpAppPushRegistrar(baseUrl, accessToken = { "tok_test" })

            val badge = notifs.badge()
            assertEquals(2, badge.visibleCount)

            val saved = notifs.updateQuietHours(QuietHoursPatch(enabled = true, timezone = "Asia/Amman"))
            assertTrue(saved.enabled)
            assertEquals("Asia/Amman", saved.timezone)

            val features = events.viewerFeatures()
            assertTrue(features.eventCalendar)
            assertFalse(features.upload)

            val list = events.upcomingEvents(EventsFilter.HALQA)
            // The off-site watch path is dropped.
            assertEquals(1, list.size)
            assertEquals("المنار", list[0].localizedChannelName("ar"))

            push.register("viewer", "inst_12345678", "fcm_tok", "ar", "0.1.0")
            val req1 = server.takeRequest()
            assertEquals("/api/notifications/unread-count", req1.path)
            val req2 = server.takeRequest()
            assertEquals("PUT", req2.method)
            assertEquals("/api/notifications/quiet-hours", req2.path)
            // A partial body: only what changed, so the server keeps the rest.
            assertEquals("{\"enabled\":true,\"timezone\":\"Asia/Amman\"}", req2.body.readUtf8())
            val req3 = server.takeRequest()
            assertEquals("/api/me/features", req3.path)
            val req4 = server.takeRequest()
            assertEquals("/api/events?limit=24&eventType=halqa", req4.path)
            val req5 = server.takeRequest()
            assertEquals("PUT", req5.method)
            assertEquals("/api/devices/inst_12345678", req5.path)
        }
    }

    @Test fun `inbox pages read isRead, ISO times, site-relative links and the next cursor`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setBody(
                    "{\"result\":{\"items\":[" +
                        "{\"id\":\"n_00000001\",\"category\":\"content\",\"notificationType\":\"info\"," +
                        "\"notificationKey\":\"newVideo\",\"isRead\":false,\"createdAt\":\"2026-11-28T19:00:00Z\"," +
                        "\"actionUrl\":\"/en/video/v_1\",\"params\":{\"videoTitle\":\"Tafsir\",\"videoTitle_ar\":\"تفسير\"}}," +
                        "{\"id\":\"n_00000002\",\"category\":\"content\",\"notificationType\":\"info\"," +
                        "\"notificationKey\":\"newVideo\",\"isRead\":true,\"actionUrl\":\"https://evil.example/\"}]," +
                        "\"unreadCount\":1,\"nextCursor\":\"c_2\"}}"
                )
            )
            val notifs = HttpNotificationsRepository(server.url("/").toString(), accessToken = { "tok_test" })
            val page = notifs.list(limit = 20, cursor = "c_1")
            assertEquals("/api/notifications?limit=20&cursor=c_1", server.takeRequest().path)
            assertEquals("c_2", page.nextCursor)
            val (first, second) = page.items
            assertTrue(first.isUnread)
            assertEquals(java.time.Instant.parse("2026-11-28T19:00:00Z").toEpochMilli(), first.createdAtMs)
            assertEquals("/en/video/v_1", first.actionUrl)
            assertEquals("تفسير", first.param("videoTitle", "ar"))
            assertEquals("Tafsir", first.param("videoTitle", "en"))
            assertFalse(second.isUnread)
            assertEquals(null, second.actionUrl)
        }
    }
}
