package net.alummahnow.design

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Duration
import net.alummahnow.design.components.rememberKept
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock

/** What a page keeps while another covers it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class KeptTest {
    @get:Rule val compose = createComposeRule()

    private var isShown by mutableStateOf(true)
    private var tab by mutableStateOf("videos")
    private var made = 0
    private var seen = 0

    private fun show() = compose.setContent {
        if (isShown) seen = rememberKept("list", tab) { ++made }
    }

    private fun leave(away: Duration) {
        compose.runOnIdle { isShown = false }
        compose.runOnIdle { ShadowSystemClock.advanceBy(away) }
        compose.runOnIdle { isShown = true }
        compose.waitForIdle()
    }

    @Test
    fun `it is the same after coming back, and another for another key`() {
        show()
        leave(Duration.ofMinutes(5))
        assertEquals(1, seen)
        compose.runOnIdle { tab = "shorts" }
        compose.runOnIdle { assertEquals(2, seen) }
        compose.runOnIdle { tab = "videos" }
        compose.runOnIdle { assertEquals(1, seen) }
    }

    @Test
    fun `after half an hour away it is made anew`() {
        show()
        leave(Duration.ofMinutes(31))
        assertEquals(2, seen)
    }
}
