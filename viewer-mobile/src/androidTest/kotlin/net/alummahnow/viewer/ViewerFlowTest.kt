package net.alummahnow.viewer

import android.content.ComponentName
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performClick
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.design.components.VIDEO_CARD_TAG
import net.alummahnow.player.AunPlaybackService
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * End-to-end against the public QA API (release gate only, scripts/qa-deployed-tests.sh): Home shows videos,
 * the first one opens, and the HLS stream reaches READY
 * in the background playback service.
 */
@RunWith(AndroidJUnit4::class)
class ViewerFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun homeLoadsAndVideoPlays() {
        // Home is the website's: a featured video, then the rails and the timeline, in one lazy list. A rail
        // below the fold is not composed, so the test waits for any video card, found by tag (Arabic or English).
        val cards = compose.onAllNodesWithTag(VIDEO_CARD_TAG)
        try {
            compose.waitUntil(30_000) { cards.fetchSemanticsNodes().isNotEmpty() }
        } catch (e: ComposeTimeoutException) {
            // Is it the app or the server: ask again for what Home shows.
            val rails = runCatching { runBlocking { TemporaryCatalogRepository(BuildConfig.API_BASE_URL).homeRails() } }
                .fold({ rails -> rails.joinToString(prefix = "rails: [", postfix = "]") { "${it.kind} ${it.videos.size}" } }, { "$it" })
            throw AssertionError("Home shows no video; the server says: $rails", e)
        }
        cards[0].performClick()

        val controller = connect()
        // Poll through the compose rule: it only advances frames (and so runs the watch page's effects)
        // while the test synchronises with it. The controller itself must be read on the main thread.
        compose.waitUntil(45_000) { compose.runOnUiThread { controller.playbackState } == Player.STATE_READY }
        compose.runOnUiThread {
            assertEquals(Player.STATE_READY, controller.playbackState)
            controller.release()
        }
    }

    private fun connect(): MediaController {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        return runBlocking {
            withContext(Dispatchers.Main) {
                MediaController.Builder(context, SessionToken(context, ComponentName(context, AunPlaybackService::class.java)))
                    .buildAsync()
                    .await()
            }
        }
    }

    /** Manual Play declaration only. The release gate still runs the short smoke test above. */
    @Test
    fun recordPlayback() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("playFgsDemo") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        check(context.packageName.endsWith(".qa"))
        val device = UiDevice.getInstance(instrumentation)
        val launch = checkNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
        val cards = compose.onAllNodesWithTag(VIDEO_CARD_TAG)
        compose.waitUntil(30_000) { cards.fetchSemanticsNodes().isNotEmpty() }
        val activity = compose.activity
        device.pressHome()
        Thread.sleep(2_000)
        val shell = instrumentation.uiAutomation
        val recording = shell.executeShellCommand("sh /data/local/tmp/record-viewer.sh")
        try {
            Thread.sleep(1_500)
            context.startActivity(launch)
            compose.waitUntil(10_000) { cards.fetchSemanticsNodes().isNotEmpty() }
            Thread.sleep(1_500)
            cards[0].performClick()
            val controller = connect()
            try {
                compose.waitUntil(20_000) { compose.runOnUiThread { controller.isPlaying && controller.videoSize.width > 0 } }
                // Compose test time is frozen during sleep. Let the player controls fade before Home.
                compose.mainClock.advanceTimeBy(4_000)
                advance(controller, 4_000)
                device.pressHome()
                compose.waitUntil(6_000) { compose.runOnUiThread { activity.isInPictureInPictureMode } }
                advance(controller, 9_000)
                check(compose.runOnUiThread { activity.isInPictureInPictureMode }) { "Picture-in-picture disappeared" }

                // Restore the task, then leave the watch page so Home no longer requests PiP.
                context.startActivity(launch)
                compose.waitUntil(6_000) { compose.runOnUiThread { !activity.isInPictureInPictureMode } }
                Thread.sleep(1_000)
                device.pressBack()
                compose.waitUntil(6_000) { cards.fetchSemanticsNodes().isNotEmpty() }
                Thread.sleep(1_500)
                device.pressHome()
                Thread.sleep(1_500)
                check(compose.runOnUiThread { !activity.isInPictureInPictureMode }) { "Still in PiP" }
                device.openNotification()
                check(device.wait(Until.hasObject(By.descContains("Pause")), 5_000)) { "No media pause control" }
                advance(controller, 6_000)
                device.pressBack()
                context.startActivity(launch)
                compose.waitUntil(6_000) { cards.fetchSemanticsNodes().isNotEmpty() }
                advance(controller, 2_000)
            } finally {
                compose.runOnUiThread { controller.release() }
            }
        } catch (failure: Throwable) {
            device.takeScreenshot(File("/sdcard/Download/playback-failure.png"))
            throw failure
        } finally {
            shell.executeShellCommand("sh /data/local/tmp/stop-viewer.sh").close()
            ParcelFileDescriptor.AutoCloseInputStream(recording).use { it.readBytes() }
        }
    }

    private fun advance(controller: MediaController, ms: Long) {
        val start = compose.runOnUiThread { controller.currentPosition }
        compose.mainClock.advanceTimeBy(500)
        Thread.sleep(ms)
        compose.runOnUiThread {
            check(controller.isPlaying && controller.currentPosition - start >= ms / 2) {
                "Playback stalled at ${controller.currentPosition} ms (started at $start)"
            }
        }
    }
}
