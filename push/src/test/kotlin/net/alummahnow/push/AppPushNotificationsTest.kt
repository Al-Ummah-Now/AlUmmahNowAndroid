package net.alummahnow.push

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class AppPushNotificationsTest {
    private val host = "videos.qa.alummahnow.net"

    @Test fun `registers five channels with localized names and descriptions in English and Arabic`() {
        val expected = mapOf(
            "general" to NotificationManager.IMPORTANCE_DEFAULT,
            "live" to NotificationManager.IMPORTANCE_HIGH,
            "new_videos" to NotificationManager.IMPORTANCE_DEFAULT,
            "comments" to NotificationManager.IMPORTANCE_DEFAULT,
            "account" to NotificationManager.IMPORTANCE_HIGH
        )
        val context = RuntimeEnvironment.getApplication()
        val manager = context.getSystemService(NotificationManager::class.java)
        for ((locale, alphabet) in listOf("en" to Regex("[A-Za-z]"), "ar" to Regex("[أ-ي]"))) {
            RuntimeEnvironment.setQualifiers(locale)
            AppPushNotifications.ensureChannels(context)
            val channels = manager.notificationChannels
            assertEquals(expected, channels.associate { it.id to it.importance })
            for (channel in channels) {
                assertTrue("$locale name for ${channel.id}", alphabet.containsMatchIn(channel.name))
                assertTrue("$locale description for ${channel.id}", alphabet.containsMatchIn(channel.description.orEmpty()))
            }
        }
    }

    @Test fun `foreground notifications use the requested channel or general for missing and unknown IDs`() {
        val context = RuntimeEnvironment.getApplication()
        val manager = context.getSystemService(NotificationManager::class.java)
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val payload = mapOf("notificationId" to "n_00000001", "key" to "newVideo")
        for (id in listOf("live", "new_videos", "comments", "account", "general", "future_channel", null)) {
            AppPushNotifications.show(context, payload, Activity::class.java, host, id)
            val posted = manager.activeNotifications.single().notification
            assertEquals(if (id == null || id == "future_channel") "general" else id, posted.channelId)
            assertEquals("newVideo", shadowOf(posted.contentIntent).savedIntent.getStringExtra("key"))
        }
    }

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
