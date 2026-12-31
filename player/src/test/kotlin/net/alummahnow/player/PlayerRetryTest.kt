package net.alummahnow.player

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.fixtures.PausedPlayer
import net.alummahnow.player.ui.AunVideoPlayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Try again on the error screen. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-ldltr")
class PlayerRetryTest {
    @get:Rule val compose = createComposeRule()

    private fun retry(live: Boolean, code: Int = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED): PausedPlayer {
        val player = PausedPlayer("video", durationMs = 100_000, positionMs = 50_000, failed = true, live = live, errorCode = code)
        compose.setContent { AunTheme { AunVideoPlayer(player, false, {}, showCast = false) } }
        compose.onNodeWithTag("player-retry").performClick()
        compose.waitForIdle()
        return player
    }

    /** The place it stopped at is gone from the stream: the same error would come again. */
    @Test
    fun aStreamThatWentOnGoesToItsNewestMoment() =
        assertEquals(C.TIME_UNSET, retry(live = true, PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW).lastSeekMs)

    /** Someone watches from twenty minutes back and the network fails. */
    @Test
    fun aStreamKeepsItsPlaceAfterAnotherError() = assertNull(retry(live = true).lastSeekMs)

    @Test
    fun aVideoGoesOnFromItsPlace() = assertNull(retry(live = false).lastSeekMs)
}
