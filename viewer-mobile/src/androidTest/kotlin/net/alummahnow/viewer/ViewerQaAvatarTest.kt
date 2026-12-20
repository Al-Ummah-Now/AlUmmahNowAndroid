package net.alummahnow.viewer

import android.util.Log
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import coil3.SingletonImageLoader
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import java.io.File
import kotlinx.coroutines.runBlocking
import net.alummahnow.core.bridge.auth.AuthState
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The header's profile photo in the real viewer against QA: signed in as the QA creator (who has a profile photo),
 * the account control shows the photo, also after the app is opened again. Release gate only (qa-deployed-tests.sh).
 */
@RunWith(AndroidJUnit4::class)
class ViewerQaAvatarTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val args = InstrumentationRegistry.getArguments()
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val app get() = compose.activity.application as AunViewerApp
    private val notes = StringBuilder()

    private fun note(line: String) {
        Log.i("AvatarProbe", line)
        notes.appendLine(line)
    }

    @Test
    fun headerShowsTheProfilePhoto() {
        val email = args.getString("qaEmail")
        val password = args.getString("qaPassword")
        assumeTrue("QA password not provided", !password.isNullOrBlank())
        try {
            signIn(email!!, password!!)
            probe("signed-in")
            compose.activityRule.scenario.recreate()
            probe("reopened")
        } finally {
            val dir = args.getString("additionalTestOutputDir")
            if (dir != null) File(dir, "avatar-probe.txt").writeText(notes.toString())
        }
    }

    private fun probe(stage: String) {
        val state = app.container.authState.value as? AuthState.SignedIn
        note("[$stage] session avatar=${state?.avatarUrl} active=${app.container.session?.active?.value?.activeChannelId}")
        val profile = runCatching { runBlocking { app.container.viewerFor(state?.accountId, null)?.profile() } }
        note("[$stage] profile avatar=${profile.getOrNull()?.avatarUrl} error=${profile.exceptionOrNull()}")
        profile.getOrNull()?.avatarUrl?.let { url ->
            val result = runBlocking { SingletonImageLoader.get(app).execute(ImageRequest.Builder(app).data(url).build()) }
            note("[$stage] image load=${result::class.simpleName} ${(result as? ErrorResult)?.throwable}")
            note("[$stage] image size=${(result as? SuccessResult)?.image?.let { "${it.width}x${it.height}" }}")
        }
        val photo = runCatching {
            compose.waitUntil(TIMEOUT_MS) { has("account-avatar-photo") }
        }.isSuccess
        note("[$stage] header photo node=$photo initial node=${has("account-avatar-initial")}")
        val dir = args.getString("additionalTestOutputDir")
        if (dir != null) device.takeScreenshot(File(dir, "avatar-$stage.png"))
        check(photo) { "[$stage] the header shows no profile photo" }
    }

    private fun signIn(email: String, password: String) {
        compose.waitUntil(TIMEOUT_MS) { has("signin-button") || has("account-button") }
        if (has("account-button")) return
        compose.onNodeWithTag("signin-button").performClick()
        val deadline = System.currentTimeMillis() + SIGN_IN_TIMEOUT_MS
        var submitted = false
        while (System.currentTimeMillis() < deadline && !has("account-button")) {
            val prompt = CHROME_PROMPTS.firstNotNullOfOrNull { device.findObject(By.text(it)) }
            if (prompt != null) {
                prompt.click()
            } else if (!submitted) {
                val fields = device.findObjects(By.clazz("android.widget.EditText"))
                if (fields.size >= 2) {
                    fields.first().text = email
                    fields.last().text = password
                    device.findObject(By.text("Continue"))?.click() ?: device.pressEnter()
                    submitted = true
                }
            }
            device.waitForIdle(POLL_MS)
            Thread.sleep(POLL_MS)
        }
        compose.waitUntil(TIMEOUT_MS) { has("account-button") }
    }

    private fun has(tag: String): Boolean =
        runCatching { compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)

    private companion object {
        const val TIMEOUT_MS = 30_000L
        const val SIGN_IN_TIMEOUT_MS = 90_000L
        const val POLL_MS = 1_000L
        val CHROME_PROMPTS =
            listOf("Wait", "Accept & continue", "Use without an account", "No thanks", "No, thanks", "Got it", "Continue as guest")
    }
}
