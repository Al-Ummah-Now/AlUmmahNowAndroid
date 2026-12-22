package net.alummahnow.viewer

import android.app.Application
import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Looper
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.VideoSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/** The small window over a real activity: entering, its play/pause, going back to the page, closing, and refusals. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class, qualifiers = "en-ldltr")
class ViewerPictureInPictureTest {
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java)
    private val activity get() = controller.get()
    private val sent = mutableListOf<PictureInPictureParams>()
    private val entered = mutableListOf<PictureInPictureParams>()
    private var answer: () -> Boolean = { true }

    @Before
    fun feature() = support(true)

    private fun support(on: Boolean) =
        shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE, on)

    private fun window(): ViewerPictureInPicture {
        controller.setup()
        return ViewerPictureInPicture(
            activity,
            enterMode = {
                entered += it
                answer()
            },
            applyParams = { sent += it }
        )
    }

    private fun mode(active: Boolean) {
        activity.onPictureInPictureModeChanged(active, Configuration(activity.resources.configuration))
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun press(params: PictureInPictureParams) {
        params.actions.single().actionIntent.send()
        idle()
    }

    @Test
    fun `an upright video opens an upright window out of its picture`() {
        val page = window().pageFor(ClipPlayer(VideoSize(1080, 1920))).apply { attach() }
        page.controls.onPlayerBounds(Rect(0, 0, 1600, 900))
        page.controls.onEnter()
        val params = entered.single()
        assertEquals(Rational(9, 16), params.aspectRatio)
        assertEquals(Rect(547, 0, 1053, 900), params.sourceRectHint)
        assertNull(ShadowToast.getLatestToast())
    }

    @Test
    fun `leaving the app opens the window by itself only while a picture plays`() {
        val player = ClipPlayer()
        val page = window().pageFor(player).apply { attach() }
        assertTrue(sent.last().isAutoEnterEnabled)
        player.pause()
        idle()
        assertFalse(sent.last().isAutoEnterEnabled)
        player.play()
        idle()
        assertTrue(sent.last().isAutoEnterEnabled)
        page.detach()
        assertFalse(sent.last().isAutoEnterEnabled)
    }

    @Test
    fun `before a picture there is no window`() {
        val pip = window()
        pip.pageFor(ClipPlayer(VideoSize.UNKNOWN)).attach()
        pip.onUserLeaveHint()
        assertTrue(sent.none { it.isAutoEnterEnabled })
        assertTrue(entered.isEmpty())
    }

    @Test
    fun `the page that leaves does not turn the window off for the one that arrived`() {
        val pip = window()
        val old = pip.pageFor(ClipPlayer()).apply { attach() }
        pip.pageFor(ClipPlayer()).attach()
        old.detach()
        assertTrue(sent.last().isAutoEnterEnabled)
    }

    @Test
    fun `the window's button pauses and plays and shows which it does`() {
        val pip = window()
        val player = ClipPlayer()
        pip.pageFor(player).attach()
        mode(true)
        assertTrue(pip.isActive)
        assertEquals("Pause", sent.last().actions.single().title)
        press(sent.last())
        assertFalse(player.playWhenReady)
        assertEquals("Play", sent.last().actions.single().title)
        press(sent.last())
        assertTrue(player.playWhenReady)
        assertEquals("Pause", sent.last().actions.single().title)
    }

    @Test
    fun `the place on the page is kept while the player fills the small window`() {
        val page = window().pageFor(ClipPlayer()).apply { attach() }
        page.controls.onPlayerBounds(Rect(0, 0, 1600, 900))
        @Suppress("DEPRECATION")
        activity.enterPictureInPictureMode()
        page.controls.onPlayerBounds(Rect(0, 0, 160, 90))
        assertEquals(Rect(0, 0, 1600, 900), sent.last().sourceRectHint)
    }

    @Test
    fun `expanding goes on playing`() {
        val pip = window()
        val player = ClipPlayer()
        pip.pageFor(player).attach()
        controller.pause()
        mode(true)
        mode(false)
        controller.resume()
        // A later trip to the background is not a closed window.
        controller.pause().stop()
        assertFalse(pip.isActive)
        assertTrue(player.playWhenReady)
    }

    @Test
    fun `closing stops playback when the activity stops first`() {
        val player = ClipPlayer()
        window().pageFor(player).attach()
        controller.pause()
        mode(true)
        controller.stop()
        assertTrue("a locked screen stops the activity too, with the window still there", player.playWhenReady)
        mode(false)
        assertFalse(player.playWhenReady)
    }

    @Test
    fun `closing stops playback when the activity stops after`() {
        val player = ClipPlayer()
        window().pageFor(player).attach()
        controller.pause()
        mode(true)
        mode(false)
        controller.stop()
        assertFalse(player.playWhenReady)
    }

    @Test
    fun `closing the window together with the activity stops playback`() {
        val player = ClipPlayer()
        window().pageFor(player).attach()
        controller.pause()
        mode(true)
        controller.stop().destroy()
        assertFalse(player.playWhenReady)
    }

    @Test
    fun `a refusal is told in English`() = refused("Picture-in-picture isn't available right now.") { false }

    @Test
    @Config(qualifiers = "ar-ldrtl")
    fun `a refusal is told in Arabic`() = refused("ميزة «صورة داخل صورة» غير متاحة الآن.") { false }

    @Test
    fun `a refusal by exception does not crash`() =
        refused("Picture-in-picture isn't available right now.") { throw IllegalStateException("not now") }

    @Test
    fun `turned off in the system settings says where to turn it on`() {
        val pip = window()
        val ops = activity.getSystemService(android.app.AppOpsManager::class.java)
        shadowOf(ops).setMode(
            android.app.AppOpsManager.OPSTR_PICTURE_IN_PICTURE,
            activity.applicationInfo.uid,
            activity.packageName,
            android.app.AppOpsManager.MODE_IGNORED
        )
        answer = { false }
        pip.pageFor(ClipPlayer()).apply { attach() }.controls.onEnter()
        assertEquals(
            "Picture-in-picture is turned off for this app. You can turn it on in your device settings.",
            ShadowToast.getTextOfLatestToast()
        )
    }

    private fun refused(message: String, system: () -> Boolean) {
        answer = system
        window().pageFor(ClipPlayer()).apply { attach() }.controls.onEnter()
        assertEquals(message, ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `not offered without the device feature or on a TV`() {
        support(false)
        assertFalse(window().isSupported)
        support(true)
        assertTrue(ViewerPictureInPicture(activity).isSupported)
        RuntimeEnvironment.setQualifiers("+television")
        assertFalse(ViewerPictureInPicture(Robolectric.buildActivity(ComponentActivity::class.java).setup().get()).isSupported)
    }

    /** Android 8 to 11 have no auto-enter: the app asks when the person leaves. */
    @Test
    @Config(sdk = [26, 30])
    fun `older versions enter when the person leaves while it plays`() {
        val pip = window()
        val player = ClipPlayer()
        pip.pageFor(player).attach()
        pip.onUserLeaveHint()
        assertEquals(1, entered.size)
        player.pause()
        idle()
        pip.onUserLeaveHint()
        assertEquals(1, entered.size)
        answer = { throw IllegalStateException("refused") }
        player.play()
        idle()
        pip.onUserLeaveHint()
        assertNull("leaving the app is not a press: nothing to tell", ShadowToast.getLatestToast())
    }

    /** A clip that plays from the start and does what it is told. */
    private class ClipPlayer(private val size: VideoSize = VideoSize(1280, 720)) : SimpleBasePlayer(Looper.getMainLooper()) {
        private var wanted = true

        override fun getState(): State = State.Builder()
            .setAvailableCommands(Player.Commands.Builder().addAll(COMMAND_PLAY_PAUSE, COMMAND_GET_TIMELINE, COMMAND_GET_TRACKS).build())
            .setPlaylist(listOf(MediaItemData.Builder("clip").setMediaItem(MediaItem.EMPTY).build()))
            .setPlaybackState(STATE_READY)
            .setPlayWhenReady(wanted, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setVideoSize(size)
            .build()

        override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
            wanted = playWhenReady
            return Futures.immediateVoidFuture()
        }
    }
}
