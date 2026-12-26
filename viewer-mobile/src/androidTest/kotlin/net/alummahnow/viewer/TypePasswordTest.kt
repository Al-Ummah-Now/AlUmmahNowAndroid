package net.alummahnow.viewer

import android.util.Log
import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import net.alummahnow.testing.typePassword
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The sign-in form of the QA tests, on a page of our own: the password is typed, and logcat does not have it. */
@RunWith(AndroidJUnit4::class)
class TypePasswordTest {
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Test
    fun thePasswordIsTypedAndNotLogged() {
        val madeUp = "made-up-${System.nanoTime()}"
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var page: WebView
            scenario.onActivity {
                page = WebView(it)
                page.settings.javaScriptEnabled = true
                it.setContentView(page)
                page.loadDataWithBaseURL(null, FORM, "text/html", "utf-8", null)
            }
            assertNotNull(device.wait(Until.findObject(By.clazz("android.widget.EditText")), WAIT_MS))
            val deadline = System.currentTimeMillis() + WAIT_MS
            while (!typePassword(madeUp) && System.currentTimeMillis() < deadline) Thread.sleep(POLL_MS)

            assertEquals("\"$madeUp\"", valueOf(scenario, page, "password"))
            assertEquals("\"\"", valueOf(scenario, page, "email"))
        }
        Log.i(TAG, MARK)
        val log = ProcessBuilder("logcat", "-d").redirectErrorStream(true).start().inputStream.bufferedReader().readText()
        assertTrue("logcat could not be read", MARK in log)
        assertFalse("the password is in logcat", madeUp in log)
    }

    private fun valueOf(scenario: ActivityScenario<MainActivity>, page: WebView, id: String): String? {
        val answered = CountDownLatch(1)
        var value: String? = null
        scenario.onActivity {
            page.evaluateJavascript("document.getElementById('$id').value") {
                value = it
                answered.countDown()
            }
        }
        answered.await(WAIT_MS, TimeUnit.MILLISECONDS)
        return value
    }

    private companion object {
        const val WAIT_MS = 30_000L
        const val POLL_MS = 500L
        const val TAG = "TypePasswordTest"
        const val MARK = "typed, now read the log"
        const val FORM = "<input id='email' type='email'><br><input id='password' type='password'>"
    }
}
