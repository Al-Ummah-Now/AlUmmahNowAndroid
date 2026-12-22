package net.alummahnow.feature.studio.live

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveBroadcastServiceTest {
    private fun localizedContext(language: String): Context {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val config = Configuration(base.resources.configuration).apply {
            setLocale(Locale.forLanguageTag(language))
        }
        return base.createConfigurationContext(config)
    }

    @Test
    fun `notification carries localized End stream action in English and Arabic`() {
        val enCtx = localizedContext("en")
        val en = LiveBroadcastNotifications.buildNotification(enCtx, "Evening adhkar", LiveBroadcasterState.Live)
        assertEquals("Evening adhkar", en.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        assertEquals("On air", en.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
        assertTrue((en.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertEquals(1, en.actions.size)
        assertEquals("End stream", en.actions[0].title.toString())

        val arCtx = localizedContext("ar")
        val ar = LiveBroadcastNotifications.buildNotification(arCtx, "", LiveBroadcasterState.Live)
        assertEquals("بث مباشر", ar.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        assertEquals("على الهواء الآن", ar.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
        assertEquals(1, ar.actions.size)
        assertEquals("إنهاء البث", ar.actions[0].title.toString())

        val ending = LiveBroadcastNotifications.buildNotification(enCtx, "Evening adhkar", LiveBroadcasterState.Ending)
        assertEquals("Ending stream…", ending.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
        assertTrue(ending.actions.isNullOrEmpty())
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
