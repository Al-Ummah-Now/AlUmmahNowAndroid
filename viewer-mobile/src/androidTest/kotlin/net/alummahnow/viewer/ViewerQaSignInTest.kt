package net.alummahnow.viewer

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import java.io.File
import kotlinx.coroutines.runBlocking
import net.alummahnow.core.bridge.auth.AuthState
import net.alummahnow.testing.typePassword
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith

/**
 * The real viewer against QA (auth.qa / videos.api.qa): browser sign-in with PKCE in a Custom Tab as the "Viewer
 * (iOS / Android)" client, a signed-in call (`/api/me/features`), the account sheet, then sign-out. Runs only in the
 * release gate (scripts/qa-deployed-tests.sh), never on PRs or main; skipped without the QA seed password.
 */
@RunWith(AndroidJUnit4::class)
class ViewerQaSignInTest {
    @get:Rule(order = 0)
    val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule(order = 1)
    val screenshotOnFailure = object : TestWatcher() {
        override fun failed(e: Throwable?, description: Description) {
            val dir = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
            runCatching { device.takeScreenshot(File(dir, "${description.methodName}-failure.png")) }
        }
    }

    private val args = InstrumentationRegistry.getArguments()
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val app get() = compose.activity.application as AunViewerApp

    @Test
    fun signInUseTheAccountSignOut() {
        val email = args.getString("qaEmail")
        val password = args.getString("qaPassword")
        assumeTrue("QA password not provided", !password.isNullOrBlank())

        signIn(email!!, password!!)
        val state = app.container.authState.value as AuthState.SignedIn
        // A signed-in call with the token from aun-auth: the server answers for this account.
        assertNotNull(runBlocking { app.container.catalog.viewerFeatures(app.container.auth.accessToken()!!) })

        compose.onNodeWithTag("account-button").performClick()
        compose.waitUntil(TIMEOUT_MS) { has("account-sheet") }
        compose.onNodeWithTag("account-sign-out").performClick()
        compose.onNodeWithTag("confirm-ok").performClick()
        compose.waitUntil(TIMEOUT_MS) { app.container.session.accounts.value.none { it.userId == state.accountId } }
        // authState is derived from the session's accounts on another coroutine: it follows a moment later
        compose.waitUntil(TIMEOUT_MS) { app.container.authState.value == AuthState.SignedOut }
        assertEquals(AuthState.SignedOut, app.container.authState.value)
        device.pressBack() // the logout page in the browser
    }

    private fun signIn(email: String, password: String) {
        // Home replaces the loading header with a new header in its lazy list. A tap on the
        // loading button can be cancelled mid-gesture when the feed arrives.
        val signInButton = hasTestTag("signin-button") and hasAnyAncestor(hasScrollAction())
        compose.waitUntil(TIMEOUT_MS) { has("account-button") || compose.onAllNodes(signInButton).fetchSemanticsNodes().isNotEmpty() }
        if (has("account-button")) return
        compose.onNode(signInButton).assertIsDisplayed().assertIsEnabled().performClick()
        // The auth form in a Chrome Custom Tab. A fresh emulator's Chrome may first ask about terms, sign-in or
        // notifications; the browser may also already be signed in (then it returns at once).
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
                    submitted = typePassword(password)
                    if (submitted) device.findObject(By.text("Continue"))?.click() ?: device.pressEnter()
                }
            }
            device.waitForIdle(POLL_MS)
            Thread.sleep(POLL_MS)
        }
        compose.waitUntil(TIMEOUT_MS) { has("account-button") }
    }

    /** While the browser covers the app there is no Compose hierarchy: "not there yet". */
    private fun has(tag: String): Boolean =
        runCatching { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)

    private companion object {
        const val TIMEOUT_MS = 30_000L
        const val SIGN_IN_TIMEOUT_MS = 90_000L
        const val POLL_MS = 1_000L
        val CHROME_PROMPTS =
            listOf("Wait", "Accept & continue", "Use without an account", "No thanks", "No, thanks", "Got it", "Continue as guest")
    }
}
