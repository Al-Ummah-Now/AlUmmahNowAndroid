package net.alummahnow.feature.studio.live

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveBroadcastServiceTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun Notification.text(key: String) = extras.getCharSequence(key)?.toString()

    @Test
    @Config(sdk = [32], qualifiers = "en-rUS")
    fun `notification carries the End stream action, and none while it ends`() {
        val live = LiveBroadcastNotifications.buildNotification(context, "Evening adhkar", LiveBroadcasterState.Live)
        assertEquals("Evening adhkar", live.text(Notification.EXTRA_TITLE))
        assertEquals("On air", live.text(Notification.EXTRA_TEXT))
        assertTrue((live.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertEquals(listOf("End stream"), live.actions.map { it.title.toString() })

        val ending = LiveBroadcastNotifications.buildNotification(context, "Evening adhkar", LiveBroadcasterState.Ending)
        assertEquals("Ending stream…", ending.text(Notification.EXTRA_TEXT))
        assertTrue(ending.actions.isNullOrEmpty())
    }

    @Test
    @Config(sdk = [32], qualifiers = "ar-rEG")
    fun `notification is in Arabic on an Arabic phone`() {
        val live = LiveBroadcastNotifications.buildNotification(context, "", LiveBroadcasterState.Live)
        assertEquals("بث مباشر", live.text(Notification.EXTRA_TITLE))
        assertEquals("على الهواء الآن", live.text(Notification.EXTRA_TEXT))
        assertEquals(listOf("إنهاء البث"), live.actions.map { it.title.toString() })
    }

    @Test
    @Config(sdk = [32], qualifiers = "en-rUS")
    fun `notification follows the app language, not the language Android matched, and the channel is renamed`() {
        val arabic = context.createConfigurationContext(Configuration().apply { setLocale(Locale.forLanguageTag("ar")) })
        val live = LiveBroadcastNotifications.buildNotification(arabic, "", LiveBroadcasterState.Live)
        assertEquals("Live stream", live.text(Notification.EXTRA_TITLE))

        val manager = context.getSystemService(NotificationManager::class.java)
        fun channelName(): String {
            LiveBroadcastNotifications.ensureChannel(context)
            return manager.getNotificationChannel(LiveBroadcastNotifications.CHANNEL_ID).name.toString()
        }
        assertEquals("Live broadcast", channelName())
        RuntimeEnvironment.setQualifiers("ar-rEG")
        assertNotEquals("Live broadcast", channelName())
    }

    @Test
    fun `foreground service starts in foreground and triggers end on End stream action`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val service = FakeLiveBroadcastService()
        val edge = FakeEdge()
        var encoder: FakeEncoder? = null
        val broadcaster = LiveBroadcaster(
            source = FakeFrameSource(),
            service = service,
            edge = edge,
            numbers = MemoryLiveNumbers(),
            foreground = NoOpLiveForegroundController,
            report = {},
            pauseSeconds = { delay(1) },
            makeEncoder = { _, out -> FakeEncoder(out).also { encoder = it } },
            dispatcher = Dispatchers.Default
        )
        broadcaster.goLive("s1", title = "Evening adhkar")
        val enc = requireNotNull(encoder)
        enc.emitInit(0)
        enc.emitSegment(0)
        val deadline = System.currentTimeMillis() + 3_000L
        while (broadcaster.state.value != LiveBroadcasterState.Live && System.currentTimeMillis() < deadline) delay(5)
        assertEquals(LiveBroadcasterState.Live, broadcaster.state.value)

        LiveBroadcastRegistry.attach(broadcaster)
        val controller = Robolectric.buildService(LiveBroadcastService::class.java).create()
        val svc = controller.get()
        svc.onStartCommand(
            Intent(app, LiveBroadcastService::class.java).apply {
                action = LiveBroadcastService.ACTION_START
                putExtra(LiveBroadcastService.EXTRA_TITLE, "Evening adhkar")
            },
            0,
            1
        )
        val shadow = shadowOf(svc)
        assertNotNull(shadow.lastForegroundNotification)
        assertEquals(LiveBroadcastNotifications.NOTIFICATION_ID, shadow.lastForegroundNotificationId)

        svc.onStartCommand(
            Intent(app, LiveBroadcastService::class.java).apply {
                action = LiveBroadcastService.ACTION_END_STREAM
            },
            0,
            2
        )
        val endDeadline = System.currentTimeMillis() + 3_000L
        while (broadcaster.state.value != LiveBroadcasterState.Ended(byCreator = true) && System.currentTimeMillis() < endDeadline) {
            delay(5)
        }
        assertEquals(LiveBroadcasterState.Ended(byCreator = true), broadcaster.state.value)
        assertEquals(1, service.ended.get())

        svc.onStartCommand(
            Intent(app, LiveBroadcastService::class.java).apply { action = LiveBroadcastService.ACTION_STOP },
            0,
            3
        )
        assertTrue(shadow.isStoppedBySelf)
        LiveBroadcastRegistry.detach(broadcaster)
    }
}
