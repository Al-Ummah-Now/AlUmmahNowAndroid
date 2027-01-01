package net.alummahnow.design

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Duration
import net.alummahnow.design.components.KeptAnswer
import net.alummahnow.design.components.rememberForget
import net.alummahnow.design.components.rememberKept
import net.alummahnow.design.components.rememberKeptAnswer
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

    private val answers = ArrayDeque<Result<Int>>()
    private var freshMs = Duration.ofMinutes(30).toMillis()
    private var reads = 0
    private var answer: KeptAnswer<Int>? = null

    private fun showAnswer() = compose.setContent {
        if (isShown) {
            answer = rememberKeptAnswer("answer", freshMs = freshMs) {
                reads++
                answers.removeFirst()
            }
        }
    }

    private fun shown() = compose.runOnIdle { answer?.result?.getOrNull() }

    @Test
    fun `its age counts from the reading, however often it was left since`() {
        answers += listOf(Result.success(1), Result.success(2))
        showAnswer()
        assertEquals(1, shown())
        repeat(3) { leave(Duration.ofMinutes(9)) }
        assertEquals(1, shown())
        leave(Duration.ofMinutes(9))
        assertEquals(2, shown())
    }

    @Test
    fun `a failure is not kept, and the answer after Try again is`() {
        val away = Result.failure<Int>(IllegalStateException("away"))
        answers += listOf(away, away, Result.success(3))
        showAnswer()
        compose.waitForIdle()
        leave(Duration.ofMinutes(1))
        assertEquals("read again by itself", 2, reads)
        compose.runOnIdle { answer?.retry() }
        assertEquals(3, shown())
        leave(Duration.ofMinutes(1))
        assertEquals(3, shown())
        assertEquals(3, reads)
    }

    @Test
    fun `a stale answer stands until the new one, also when that fails`() {
        freshMs = Duration.ofMinutes(1).toMillis()
        answers += listOf(Result.success(1), Result.failure(IllegalStateException("away")), Result.success(2))
        showAnswer()
        compose.waitForIdle()
        leave(Duration.ofMinutes(2))
        assertEquals(1, shown())
        assertEquals(2, reads)
        leave(Duration.ofSeconds(1))
        assertEquals(2, shown())
    }

    @Test
    fun `what is forgotten is made anew, on screen and off it`() {
        var forget: (String) -> Unit = {}
        compose.setContent {
            forget = rememberForget()
            seen = rememberKept("list", tab) { ++made }
        }
        compose.runOnIdle { tab = "shorts" }
        compose.runOnIdle { assertEquals(2, seen) }
        compose.runOnIdle { forget("list") }
        compose.runOnIdle { assertEquals(3, seen) }
        compose.runOnIdle { tab = "videos" }
        compose.runOnIdle { assertEquals(4, seen) }
    }
}
