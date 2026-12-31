package net.alummahnow.player

import android.app.Application
import android.os.Bundle
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.fixtures.SetPlayer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What the playback service does by itself, also with no app open. */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class PlaybackGuardsTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val player = SetPlayer()
    private val session = MediaSession.Builder(context, player).build()
    private var hasEnded = false

    init {
        player.addListener(BackToLive(player))
        player.addListener(CastEndsUnseen(session, context.packageName) { hasEnded = true })
    }

    @After
    fun tearDown() {
        session.release()
        player.release()
    }

    private fun settle() = shadowOf(Looper.getMainLooper()).idle()

    private fun connect(isNotification: Boolean) {
        val hints = Bundle().apply { putBoolean(MediaController.KEY_MEDIA_NOTIFICATION_CONTROLLER_FLAG, isNotification) }
        val future = MediaController.Builder(context, session.token).setConnectionHints(hints).buildAsync()
        for (i in 1..100) {
            settle()
            if (future.isDone) break
            Thread.sleep(20)
        }
        assertTrue(future.get().isConnected)
    }

    private fun castThenEnd() {
        player.set(isCasting = true)
        settle()
        player.set(isCasting = false)
        settle()
    }

    @Test
    fun theCastEndsWithNoAppOpenAndThePhoneStaysSilent() {
        connect(isNotification = true)
        castThenEnd()
        assertFalse(player.playWhenReady)
        assertNull("the media notification still names it", player.currentMediaItem)
        assertTrue("the service stays", hasEnded)
    }

    @Test
    fun anOpenAppDecidesItself() {
        connect(isNotification = false)
        castThenEnd()
        assertTrue(player.playWhenReady)
        assertFalse(hasEnded)
    }

    @Test
    fun aPlaceGoneFromTheStreamGoesOnLive() {
        player.set(state = Player.STATE_IDLE, errorCode = PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW)
        settle()
        assertTrue(player.atLiveEdge)
        assertEquals(Player.STATE_BUFFERING, player.playbackState)
        assertNull(player.playerError)
    }

    @Test
    fun anotherErrorKeepsThePlace() {
        player.set(state = Player.STATE_IDLE, errorCode = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        settle()
        assertFalse(player.atLiveEdge)
        assertEquals(Player.STATE_IDLE, player.playbackState)
    }
}
