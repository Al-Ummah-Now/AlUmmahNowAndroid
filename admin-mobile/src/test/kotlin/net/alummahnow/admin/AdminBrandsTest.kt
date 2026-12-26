package net.alummahnow.admin

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import net.alummahnow.admin.push.AdminNotifications
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** One Admin app, several brands: each has its own sign-in, settings and alerts, and Al Ummah Now's stay where they were. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AdminBrandsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val ours = AdminBrand.parse(BuildConfig.BRANDS).single { it.isDefault }
    private val second = AdminBrand(
        id = "second",
        name = mapOf("en" to "Second", "ar" to "الثانية"),
        nameFor = mapOf("en" to "Second", "ar" to "للثانية"),
        apiBaseUrl = "https://videos.api.second.example",
        adminApiBaseUrl = "https://admin.api.second.example",
        authIssuer = "https://auth.second.example",
        authClientId = "second-admin",
        siteTheme = "zujaj",
        site = "https://second.example"
    )
    private val brands = AdminBrands(context, listOf(ours, second))

    @Test fun `the build's list has Al Ummah Now first, on this build's hosts`() {
        assertEquals(ours, AdminBrands(context).all.first())
        assertEquals(BuildConfig.API_BASE_URL, ours.apiBaseUrl)
        assertEquals(BuildConfig.ADMIN_API_BASE_URL, ours.adminApiBaseUrl)
        assertEquals(BuildConfig.AUTH_ISSUER, ours.authIssuer)
        assertEquals(BuildConfig.AUTH_CLIENT_ID, ours.authClientId)
        assertTrue("pages open on this build's website: ${ours.site}", ours.site.startsWith("https://") && "api" !in ours.site)
        assertTrue("its own pictures", ours.hosts.any { it.startsWith("images.") })
        assertEquals("للأمة الآن", ours.text("ar").nameFor)
    }

    @Test fun `Al Ummah Now keeps its storage names and another brand gets its own`() {
        assertEquals("aun_admin_prefs", ours.storageName("aun_admin_prefs"))
        assertEquals("aun_admin_prefs_second", second.storageName("aun_admin_prefs"))
    }

    @Test fun `settings of one brand never reach another`() {
        val before = AdminPrefs(context)
        before.language = "ar"
        before.telemetryEnabled = true
        assertEquals("the settings from before brands are Al Ummah Now's", "ar", AdminPrefs(context, ours).language)
        val other = AdminPrefs(context, second)
        assertNull("nothing picked: it matches the device", other.language)
        assertFalse(other.telemetryEnabled)
        assertNotEquals(before.installId, other.installId)
    }

    @Test fun `the open brand is remembered, and an unknown one changes nothing`() {
        assertEquals(ours, brands.open)
        assertTrue(brands.select("second"))
        assertEquals(second, AdminBrands(context, listOf(ours, second)).open)
        assertFalse(brands.select("nobody"))
        assertEquals(second, brands.open)
        assertEquals("a brand that left the app gives way to the first", ours, AdminBrands(context, listOf(ours)).open)
    }

    @Test fun `alerts of two brands with one review id stay apart`() {
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val manager = shadowOf(context.getSystemService(NotificationManager::class.java))
        val alert = mapOf("kind" to "review_alert", "reviewId" to "r-1")
        AdminNotifications.handle(context, alert, brands)
        AdminNotifications.handle(context, alert + ("tenant" to "second"), brands)
        AdminNotifications.handle(context, alert + ("tenant" to "nobody"), brands)
        assertEquals(2, manager.size())
        assertEquals("second", opens(manager.getNotification("second:r-1", 0)))
        assertEquals("default", opens(manager.getNotification("r-1", 0)))
        AdminNotifications.handle(context, mapOf("kind" to "review_clear", "reviewId" to "r-1", "tenant" to "second"), brands)
        assertNull(manager.getNotification("second:r-1", 0))
        assertEquals(1, manager.size())
    }

    private fun opens(notification: android.app.Notification): String? =
        shadowOf(notification.contentIntent).savedIntent.getStringExtra(AdminNotifications.EXTRA_BRAND)
}
