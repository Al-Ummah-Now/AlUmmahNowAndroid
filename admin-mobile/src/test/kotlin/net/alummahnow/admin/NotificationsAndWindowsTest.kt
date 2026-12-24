package net.alummahnow.admin

import android.app.NotificationManager
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import net.alummahnow.admin.push.AdminNotifications
import net.alummahnow.admin.security.SecureWindows
import net.alummahnow.admin.ui.OpenTarget
import net.alummahnow.admin.widgets.AdminPagePath
import net.alummahnow.admin.widgets.AdminTap
import net.alummahnow.core.bridge.admin.AdminFigure
import net.alummahnow.core.bridge.admin.AdminWaitingKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NotificationsAndWindowsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val brands = AdminBrands(context)
    private val nm = context.getSystemService(NotificationManager::class.java)

    @Test fun `review alerts use the high-importance review_queue channel, Open and Claim, no image`() {
        shadowOf(context as android.app.Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        AdminNotifications.handle(
            context,
            mapOf(
                "kind" to "review_alert",
                "reviewId" to "r-1",
                "body" to "Video held for review · NSFW · 4 min left"
            ),
            brands
        )
        val channel = nm.getNotificationChannel(AdminNotifications.CHANNEL_ID)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
        val posted = shadowOf(nm).allNotifications.single()
        assertEquals(AdminNotifications.CHANNEL_ID, posted.channelId)
        assertEquals(2, posted.actions.size)
        assertNull("no large icon", posted.getLargeIcon())
        assertNull("no picture", posted.extras.get(android.app.Notification.EXTRA_PICTURE))
    }

    @Test fun `a review_clear data message removes the alert, unknown ids are ignored`() {
        shadowOf(context as android.app.Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        AdminNotifications.handle(context, mapOf("kind" to "review_alert", "reviewId" to "r-2"), brands)
        AdminNotifications.handle(context, mapOf("kind" to "review_alert", "reviewId" to "../evil"), brands)
        assertEquals(1, shadowOf(nm).allNotifications.size)
        AdminNotifications.handle(context, mapOf("kind" to "review_clear", "reviewId" to "r-2"), brands)
        assertTrue(shadowOf(nm).allNotifications.isEmpty())
    }

    @Test fun `a staff alert is one per kind on its own channel and opens its page`() {
        shadowOf(context as android.app.Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val message = mapOf("kind" to "staff_alert", "alert" to "costs", "url" to "/costs")
        repeat(2) { AdminNotifications.handle(context, message, brands, "Costs", "This month is heading over budget.") }
        val posted = shadowOf(nm).allNotifications.single()
        assertEquals(AdminNotifications.STAFF_CHANNEL_ID, posted.channelId)
        assertEquals("staff-costs", nm.activeNotifications.single().tag)
        val tap = shadowOf(posted.contentIntent).savedIntent
        assertEquals(OpenTarget.Page(AdminTap(AdminPagePath.Figures(AdminFigure.COSTS))), AdminNotifications.pageOf(tap::getStringExtra))
        AdminNotifications.handle(context, message + ("alert" to "later"), brands, "Later", null)
        assertEquals("a kind this app does not know is not shown", 1, shadowOf(nm).allNotifications.size)
    }

    /** The data the server sends (AlUmmahNow apps/processor/src/push/senders/fcm.ts), also what the system starts the app with. */
    @Test fun `every kind opens its page`() {
        fun page(
            alert: String,
            url: String
        ) = AdminNotifications.pageOf(mapOf("kind" to "staff_alert", "alert" to alert, "url" to url)::get)
        fun waiting(kind: AdminWaitingKind) = OpenTarget.Page(AdminTap(AdminPagePath.Waiting(kind)))
        assertEquals(waiting(AdminWaitingKind.REPORTS), page("overdue_reports", "/moderation"))
        assertEquals(waiting(AdminWaitingKind.APPROVALS), page("approvals", "/approvals"))
        assertEquals(OpenTarget.Page(AdminTap(AdminPagePath.Site)), page("site_down", "/status"))
        assertEquals(OpenTarget.Review("r-1", claim = false), page("review_decided", "/moderation/review/r-1"))
        assertNull(page("review_decided", "/moderation/review/?x=1"))
        assertNull(AdminNotifications.pageOf(mapOf("alert" to "costs")::get))
    }

    @Test fun `every activity window of the app gets FLAG_SECURE`() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        assertTrue(SecureWindows.isSecure(activity.window))
    }
}
