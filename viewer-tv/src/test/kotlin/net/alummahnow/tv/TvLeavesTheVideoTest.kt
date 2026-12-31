package net.alummahnow.tv

import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.lifecycle.Lifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.model.Rail
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.design.theme.AunTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Each video on TV has its own player: it goes with the video's page, and is silent outside the app. */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class TvLeavesTheVideoTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private var watching by mutableStateOf<String?>("v-1")

    /** The details never arrive: the player is there all the same. */
    private object Slow : CatalogRepository {
        override suspend fun homeRails() = emptyList<Rail>()
        override suspend fun video(id: String): VideoDetail = kotlinx.coroutines.awaitCancellation()
        override suspend fun related(video: VideoDetail, limit: Int) = emptyList<VideoSummary>()
        override suspend fun search(query: String, limit: Int): List<VideoSummary> = throw CoreError.NotFound(query)
    }

    private fun show() = compose.setContent { AunTheme { watching?.let { TvSearchPlayback(Slow, it) } } }

    private fun player(): ExoPlayer = compose.runOnIdle {
        checkNotNull(find(compose.activity.window.decorView)).player as ExoPlayer
    }

    private fun find(view: View): PlayerView? = view as? PlayerView
        ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }

    @Test
    fun homeOnTheRemoteSilencesIt() {
        show()
        val player = player()
        compose.runOnUiThread { player.play() }
        assertTrue(player.playWhenReady)
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        assertFalse(player.playWhenReady)
    }

    @Test
    fun leavingAPlayingVideoEndsItsPlayer() {
        show()
        val first = player()
        compose.runOnUiThread { first.play() }
        watching = null
        compose.waitForIdle()
        assertTrue(first.isReleased)
        watching = "v-2"
        assertFalse(player().isReleased)
    }

    @Test
    fun theCaptionsButtonIsTheVideoInPlaces() {
        show()
        player()
        watching = "v-2"
        compose.waitForIdle()
        compose.runOnUiThread {
            val view = checkNotNull(find(compose.activity.window.decorView))
            view.findViewById<View>(androidx.media3.ui.R.id.exo_subtitle).performClick()
        }
        compose.onNodeWithTag("player-caption-settings").assertExists()
    }

    @Test
    fun anotherVideoInItsPlaceGetsItsOwnPlayer() {
        show()
        val first = player()
        watching = "v-2"
        compose.waitForIdle()
        assertTrue(first.isReleased)
        assertFalse("the page still shows the first video's player", player() === first)
    }
}
