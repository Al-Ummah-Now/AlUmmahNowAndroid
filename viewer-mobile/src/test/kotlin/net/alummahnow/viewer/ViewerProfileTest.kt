package net.alummahnow.viewer

import android.content.Context
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.net.URI
import kotlinx.coroutines.flow.MutableSharedFlow
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Edit profile and Privacy & data from the account sheet, in the app's shell ([ViewerNavHost]) over fakes. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerProfileTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val opened = mutableListOf<String>()
    private val links = MutableSharedFlow<String>(extraBufferCapacity = 4)

    @Before
    fun setUp() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port")
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    private fun shell(): SignInContainer {
        val session = FakeAccountSession()
        session.sign(FakeAccountSession.SALMA)
        val container = SignInContainer(context, session)
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                WithFixtureImages {
                    ViewerNavHost(
                        container,
                        inPip = false,
                        links = links,
                        onPipEligible = {},
                        onFullscreen = {},
                        openInBrowser = {
                            opened += it
                            true
                        },
                        rememberPlayer = { null },
                        openSignIn = {
                            opened += it
                            true
                        }
                    )
                }
            }
        }
        waitForTag("account-button")
        return container
    }

    private fun fromSheet(action: String, screen: String) {
        compose.onNodeWithTag("account-button").performClick()
        waitForTag("account-sheet")
        compose.onNodeWithTag(action).performClick()
        waitForTag(screen)
    }

    private fun waitForTag(tag: String) =
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun theProfileIsEditedInEitherLanguageAndSaved() {
        val repo = shell().viewer!!
        fromSheet("account-edit-profile", "profile-screen")
        waitForTag("profile-field-first_name")
        compose.onNodeWithTag("profile-save").assertIsNotEnabled()
        compose.onNodeWithTag("profile-lang-ar").performClick()
        compose.onNodeWithTag("profile-field-first_name").performTextClearance()
        compose.onNodeWithTag("profile-field-first_name").performTextInput("سَلمى")
        compose.onNodeWithTag("profile-save").assertIsEnabled().performClick()
        compose.waitUntil(TIMEOUT_MS) { repo.calls.isNotEmpty() }
        assertEquals("profile:Salma/سَلمى:Recitations and khutbahs I come back to.:Asia/Amman", repo.calls.single())
    }

    @Test
    fun aTimezoneIsPickedFromTheWebsList() {
        val repo = shell().viewer!!
        fromSheet("account-edit-profile", "profile-screen")
        waitForTag("profile-timezone")
        compose.onNodeWithTag("profile-timezone").performScrollTo().performClick()
        waitForTag("timezone-sheet")
        compose.onNodeWithTag("timezone-list").performScrollToNode(hasTestTag("tz-Africa/Cairo"))
        compose.onNodeWithTag("tz-Africa/Cairo").performClick()
        compose.onNodeWithTag("profile-save").performClick()
        compose.waitUntil(TIMEOUT_MS) { repo.calls.isNotEmpty() }
        assertEquals("Africa/Cairo", repo.profileState.timezone)
    }

    @Test
    fun aPictureIsRemovedAfterConfirming() {
        val repo = shell().viewer!!
        fromSheet("account-edit-profile", "profile-screen")
        waitForTag("profile-remove-cover")
        compose.onNodeWithTag("profile-remove-cover").performClick()
        waitForTag("confirm-dialog")
        compose.onNodeWithTag("confirm-ok").performClick()
        compose.waitUntil(TIMEOUT_MS) { "remove:cover" in repo.calls }
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag("profile-remove-cover")).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun theEmailIsChangedInTheSignInAccount() {
        shell()
        fromSheet("account-edit-profile", "profile-screen")
        waitForTag("profile-account-settings")
        compose.onNodeWithTag("profile-account-settings").performScrollTo().performClick()
        assertEquals(listOf(expectedAccountUrl), opened)
    }

    @Test
    fun dataIsErasedOnlyAfterTypingTheWord() {
        val repo = shell().viewer!!.apply { erasePasses = 2 }
        fromSheet("account-privacy", "privacy-screen")
        compose.onNodeWithTag("privacy-erase").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("privacy-erase-field").performScrollTo().performTextInput("DEL")
        compose.onNodeWithTag("privacy-erase").assertIsNotEnabled()
        compose.onNodeWithTag("privacy-erase-field").performTextInput("ETE")
        compose.onNodeWithTag("privacy-erase").performScrollTo().assertIsEnabled().performClick()
        waitForTag("privacy-erase-done")
        assertEquals(listOf("erase:", "erase:r1"), repo.calls)
    }

    @Test
    fun privacyLinksToTheSignInAccountAndTheWebsite() {
        shell()
        fromSheet("account-privacy", "privacy-screen")
        compose.onNodeWithTag("privacy-account-settings").performScrollTo().performClick()
        compose.onNodeWithTag("privacy-open-site").performScrollTo().performClick()
        assertEquals(
            listOf(expectedAccountUrl, "${BuildConfig.WEB_BASE_URL}/en/settings/privacy"),
            opened
        )
    }

    private val expectedAccountUrl = "https://profile.${URI(BuildConfig.AUTH_ISSUER).host}/"

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
