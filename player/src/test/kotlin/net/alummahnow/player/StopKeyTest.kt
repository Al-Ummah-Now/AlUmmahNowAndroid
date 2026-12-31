package net.alummahnow.player

import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.net.InetAddress
import java.net.ServerSocket
import net.alummahnow.core.bridge.catalog.CatalogRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

class PlayerTestApp :
    Application(),
    PlayerDependencies {
    override val catalog: CatalogRepository = FakeCatalog()
    override val sessionActivityClass: Class<*> = android.app.Activity::class.java
    override val castEnabled = false
}

/** The Stop key of a headset, a car kit or a keyboard, as Android brings it to the real playback service. */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = PlayerTestApp::class)
class StopKeyTest {
    private val context = ApplicationProvider.getApplicationContext<PlayerTestApp>()
    private val service = Robolectric.buildService(AunPlaybackService::class.java)

    /** Takes the call and never answers: the video keeps loading. */
    private val silent = ServerSocket(0, 8, InetAddress.getLoopbackAddress())
    private lateinit var session: MediaSession

    @Before
    fun setUp() {
        service.create()
        val anyone = MediaSession.ControllerInfo.createTestOnlyControllerInfo(context.packageName, 1, 1, 1, 1, true, Bundle.EMPTY, true)
        session = checkNotNull(service.get().onGetSession(anyone))
        service.get().addSession(session)
        session.player.setMediaItem(MediaItem.fromUri("http://127.0.0.1:${silent.localPort}/v.mp4"))
        session.player.prepare()
        session.player.play()
        for (i in 1..100) {
            settle()
            if (session.mediaNotificationControllerInfo != null) break
            Thread.sleep(20)
        }
        assertNotNull("the media notification is not connected", session.mediaNotificationControllerInfo)
        assertEquals(Player.STATE_BUFFERING, session.player.playbackState)
    }

    @After
    fun tearDown() {
        service.destroy()
        silent.close()
    }

    private fun settle() = shadowOf(Looper.getMainLooper()).idle()

    private fun press(isDismissal: Boolean = false) {
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            val intent = Intent(Intent.ACTION_MEDIA_BUTTON).setClass(context, AunPlaybackService::class.java)
                .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(action, KeyEvent.KEYCODE_MEDIA_STOP))
            if (isDismissal) intent.putExtra(MediaNotification.NOTIFICATION_DISMISSED_EVENT_KEY, true)
            service.get().onStartCommand(intent, 0, 1)
        }
        settle()
        assertNull(session.player.playerError)
    }

    @Test
    fun itStopsWhatPlays() {
        press()
        assertEquals(Player.STATE_IDLE, session.player.playbackState)
    }

    /** The notification of the last video, gone late. */
    @Test
    fun aDismissedNotificationDoesNot() {
        press(isDismissal = true)
        assertEquals(Player.STATE_BUFFERING, session.player.playbackState)
    }
}
