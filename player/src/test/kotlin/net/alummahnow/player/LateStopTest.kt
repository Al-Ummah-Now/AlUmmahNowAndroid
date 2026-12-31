package net.alummahnow.player

import android.app.Application
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionResult
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.MainScope
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** System UI stops the session when it handles the last video's notification late: the next one plays by then. */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class LateStopTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val player = ExoPlayer.Builder(context).build()
    private val session = MediaSession.Builder(context, player).build()
    private val callback = LibraryCallback(context, FakeCatalog(), MainScope())

    @After
    fun tearDown() {
        session.release()
        player.release()
    }

    private fun ask(from: MediaSession.ControllerInfo, playing: Boolean, command: Int = Player.COMMAND_STOP): Int {
        player.playWhenReady = playing
        return callback.onPlayerCommandRequest(session, from, command)
    }

    /** As Media3 hands System UI over while the media notification is up: by the app's own name, with a mark. */
    private val mediaCard = controller(context.packageName, isNotification = true)

    @Test
    fun whatPlaysIsNotStoppedByTheMediaCard() {
        assertNotEquals(SessionResult.RESULT_SUCCESS, ask(mediaCard, playing = true))
        assertNotEquals(SessionResult.RESULT_SUCCESS, ask(controller("com.android.systemui"), playing = true))
    }

    @Test
    fun everythingElseIsDone() {
        assertEquals("a paused card dismissed", SessionResult.RESULT_SUCCESS, ask(mediaCard, playing = false))
        assertEquals("its pause button", SessionResult.RESULT_SUCCESS, ask(mediaCard, true, Player.COMMAND_PLAY_PAUSE))
        assertEquals("the app itself", SessionResult.RESULT_SUCCESS, ask(controller(context.packageName), playing = true))
        assertEquals("a headset", SessionResult.RESULT_SUCCESS, ask(controller("com.google.android.bluetooth"), playing = true))
    }

    private fun controller(name: String, isNotification: Boolean = false) = MediaSession.ControllerInfo.createTestOnlyControllerInfo(
        name,
        1,
        1,
        1,
        1,
        true,
        Bundle().apply { putBoolean(MediaController.KEY_MEDIA_NOTIFICATION_CONTROLLER_FLAG, isNotification) },
        true
    )
}
