package net.alummahnow.push

import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class AppPushNotificationsTest {
    private val host = "videos.qa.alummahnow.net"

    @Test fun `a push opens only site-relative paths on the app's own host`() {
        assertEquals("https://$host/en/video/v_1", AppPushNotifications.openUri(host, "/en/video/v_1").toString())
        assertNull(AppPushNotifications.openUri(host, "//evil.example/x"))
        assertNull(AppPushNotifications.openUri(host, "https://evil.example/x"))
        assertNull(AppPushNotifications.openUri(host, "/\\evil.example"))
        assertNull(AppPushNotifications.openUri(host, null))
    }

    @Test fun `a tapped background push carries its path as an extra`() {
        val tapped = Intent(Intent.ACTION_MAIN).putExtra("notificationId", "n_00000001").putExtra("url", "/en/live/s_1")
        assertEquals("https://$host/en/live/s_1", AppPushNotifications.launchUri(host, tapped).toString())
        // A url extra without a push id is not from FCM: ignored.
        assertNull(AppPushNotifications.launchUri(host, Intent(Intent.ACTION_MAIN).putExtra("url", "/en/live/s_1")))
        val link = Intent(Intent.ACTION_VIEW, Uri.parse("https://$host/en/video/v_2"))
        assertEquals("https://$host/en/video/v_2", AppPushNotifications.launchUri(host, link).toString())
    }
}
