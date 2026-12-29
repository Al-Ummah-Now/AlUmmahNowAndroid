package net.alummahnow.viewer

import android.content.Context
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import java.io.IOException
import kotlinx.coroutines.flow.MutableSharedFlow
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.StudioAccount
import net.alummahnow.core.bridge.viewer.ProfileSetup
import net.alummahnow.core.bridge.viewer.ViewerProfile
import net.alummahnow.core.bridge.viewer.ViewerRejected
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.DisplayPrefsStore
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.account.profile.ProfilePrompt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Viewer sign-in in the app's own shell ([ViewerNavHost]) over an in-memory session: entry, redirect, sheet, sign-out. */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerSignInTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val session = FakeAccountSession()
    private val opened = mutableListOf<String>()
    private val redirects = MutableSharedFlow<String>(extraBufferCapacity = 4)

    private fun show(container: ViewerContainer = SignInContainer(context, session), mode: ThemeMode = ThemeMode.DARK) {
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        compose.setContent {
            AunTheme(mode = mode) {
                WithFixtureImages {
                    ViewerNavHost(
                        container,
                        inPip = false,
                        links = MutableSharedFlow(),
                        onFullscreen = {},
                        openInBrowser = { true },
                        rememberPlayer = { null },
                        redirects = redirects,
                        openSignIn = {
                            opened += it
                            true
                        }
                    )
                }
            }
        }
    }

    private fun waitForTag(tag: String) =
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    private fun waitForText(text: String) =
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun guestsExistingAndUnavailableProfilesStayOutOfOnboarding() {
        val user = FakeAccountSession.SALMA
        val active = mutableStateOf<StudioAccount?>(null)
        var checks = 0
        var failure: Exception? = null
        val setup = object : ProfileSetup {
            override suspend fun profile(): ViewerProfile {
                checks++
                failure?.let { throw it }
                return ViewerProfile(user.userId, "Salma", null, null, null, null, null, null)
            }

            override suspend fun createProfile(displayName: String) = error("unexpected creation")
        }
        compose.setContent {
            AunTheme {
                Surface(Modifier.fillMaxSize()) { ProfilePrompt(active.value, setup) }
            }
        }
        compose.runOnIdle { assertEquals(0, checks) }
        active.value = user.copy(needsReauth = true)
        compose.runOnIdle { assertEquals(0, checks) }
        active.value = user
        compose.runOnIdle { assertEquals(1, checks) }
        compose.onNodeWithText("Create your profile").assertDoesNotExist()
        val errors = listOf(
            ViewerRejected("videos_banned", 403),
            ViewerRejected("videos_account_pending_deletion", 403),
            CoreError.NotSignedIn(),
            CoreError.Network(IOException()),
            CoreError.Http(503)
        )
        errors.forEachIndexed { index, error ->
            failure = error
            active.value = user.copy(userId = "other-$index")
            compose.runOnIdle { assertEquals(index + 2, checks) }
            compose.onNodeWithText("Create your profile").assertDoesNotExist()
        }
        active.value = user
        compose.runOnIdle { assertEquals(errors.size + 1, checks) }
        compose.onNodeWithText("Create your profile").assertDoesNotExist()
    }

    @Test
    fun aGuestSignsInInTheBrowserAndComesBackSignedIn() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port")
        show()
        waitForTag("signin-button")
        compose.onNodeWithTag("signin-button").performClick()
        assertEquals(listOf(FakeAccountSession.AUTHORIZE_URL), opened)

        redirects.tryEmit(FakeAccountSession.REDIRECT)
        waitForTag("account-button")
        assertEquals(listOf(FakeAccountSession.REDIRECT), session.completed)
    }

    @Test
    fun theAccountSheetOpensThemeAndLanguage() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port")
        show()
        waitForTag("signin-button")
        redirects.tryEmit(FakeAccountSession.REDIRECT)
        waitForTag("account-button")
        compose.onNodeWithTag("account-button").performClick()
        waitForText("Match device (English)")
        compose.onNodeWithTag("account-theme-language").performClick()
        waitForTag("theme-language-sheet")
    }

    @Test
    fun signingInAsSomeoneElseReplacesThePreviousAccount() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port")
        session.sign(FakeAccountSession.OMAR)
        val container = SignInContainer(context, session)
        show(container)
        waitForTag("account-button")
        session.next = FakeAccountSession.SALMA
        redirects.tryEmit(FakeAccountSession.REDIRECT)
        compose.waitUntil(TIMEOUT_MS) { session.accounts.value.map { it.userId } == listOf("u-salma") }
        assertEquals(listOf("u-omar"), session.signedOut)
        assertEquals(listOf("u-omar"), container.forgotten)
    }

    @Test
    fun theSheetSignsOutHereAndInTheBrowser() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port")
        session.sign(FakeAccountSession.SALMA)
        show()
        waitForTag("account-button")
        compose.onNodeWithTag("account-button").performClick()
        waitForTag("account-sheet")
        compose.onNodeWithText("salma@example.com").assertDoesNotExist()
        compose.onNodeWithTag("account-sign-out").performClick()
        waitForTag("confirm-ok")
        compose.onNodeWithTag("confirm-ok").performClick()
        waitForTag("signin-button")
        assertEquals(listOf("u-salma"), session.signedOut)
        assertTrue(FakeAccountSession.LOGOUT_URL in opened)
    }

    @Test
    fun aCancelledSignInStaysAGuest() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port")
        show()
        waitForTag("signin-button")
        compose.onNodeWithTag("signin-button").performClick()
        redirects.tryEmit("alummahnow://auth/callback?error=access_denied&state=s1")
        compose.waitUntil(TIMEOUT_MS) { session.completed.isNotEmpty() }
        waitForTag("signin-button")
        assertTrue(session.active.value == null)
    }

    @Test
    fun withoutASessionTheAppStaysGuestOnly() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port")
        val guest = object : ViewerContainer {
            override val catalog = BrandCatalog()
            override val live = NoLive()
            override val displayPrefs = DisplayPrefsStore(context)
            override val blockStore = net.alummahnow.core.bridge.safety.ViewerBlockStore()
        }
        show(guest)
        waitForText("Surat Al-Kahf")
        assertTrue(compose.onAllNodes(hasTestTag("signin-button")).fetchSemanticsNodes().isEmpty())
    }

    // --- Frames: Roborazzi goldens (recorded on Linux), dark and light, en and ar, phone and tablet. ---

    private enum class Look(val ar: Boolean, val mode: ThemeMode, val file: String) {
        EN_DARK(false, ThemeMode.DARK, "en_dark"),
        EN_LIGHT(false, ThemeMode.LIGHT, "en_light"),
        AR_DARK(true, ThemeMode.DARK, "ar_dark"),
        AR_LIGHT(true, ThemeMode.LIGHT, "ar_light")
    }

    private fun frame(name: String, look: Look, tablet: Boolean, signedIn: Boolean, open: String? = null) {
        val device = if (tablet) "w1024dp-h640dp-land-xhdpi" else "w411dp-h891dp-port-xxhdpi"
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-$device")
        // One activity runs every frame: Home's view model would keep the first frame's language.
        compose.activity.viewModelStore.clear()
        val fresh = FakeAccountSession()
        if (signedIn) fresh.sign(if (look.ar) FakeAccountSession.SALMA.copy(displayName = "سلمى حداد") else FakeAccountSession.SALMA)
        show(SignInContainer(context, fresh, arabic = look.ar), look.mode)
        waitForTag(if (signedIn) "account-button" else "signin-button")
        waitForText(if (look.ar) "تلاوة سورة الكهف" else "Surat Al-Kahf")
        if (open != null) {
            compose.onNodeWithTag(open).performClick()
            waitForTag("account-sheet")
        }
        compose.waitForIdle()
        captureScreenRoboImage("src/test/screenshots/${name}_${look.file}_${if (tablet) "tablet" else "phone"}.png")
    }

    private fun frames(name: String, signedIn: Boolean, open: String? = null) {
        for (look in Look.entries) for (tablet in listOf(false, true)) frame(name, look, tablet, signedIn, open)
    }

    @Test fun signInEntryFrames() = frames("viewer_signin_entry", signedIn = false)

    @Test fun signedInHomeFrames() = frames("viewer_signed_in_home", signedIn = true)

    @Test fun accountSheetFrames() = frames("viewer_account_sheet", signedIn = true, open = "account-button")

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
