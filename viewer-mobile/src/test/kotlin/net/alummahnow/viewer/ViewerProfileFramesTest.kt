package net.alummahnow.viewer

import android.content.Context
import android.graphics.BitmapFactory
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.coroutines.flow.MutableSharedFlow
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.viewer.ProfileImage
import net.alummahnow.core.bridge.viewer.ProfileSetup
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.feature.account.profile.ProfilePrompt
import net.alummahnow.feature.viewer.profile.CropScreen
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Frames of Edit profile and Privacy & data: the account sheet with both, the editor, its timezone list, the crop and
 * the privacy page before and after erasing. Roborazzi goldens (recorded on Linux): dark and light, en and ar, phone
 * and tablet, one activity per frame.
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerProfileFramesTest(private val look: ViewerEngagementFramesTest.Look, private val tablet: Boolean) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val links = MutableSharedFlow<String>(extraBufferCapacity = 4)
    private val suffix get() = "${look.file}_${if (tablet) "tablet" else "phone"}"

    @Before
    fun qualifiers() {
        val device = if (tablet) "w1024dp-h640dp-land-xhdpi" else "w411dp-h891dp-port-xxhdpi"
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-$device")
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    private fun shell() {
        val session = FakeAccountSession()
        session.sign(if (look.ar) FakeAccountSession.SALMA.copy(displayName = "سلمى حداد") else FakeAccountSession.SALMA)
        val container = SignInContainer(context, session, arabic = look.ar)
        compose.setContent {
            AunTheme(mode = look.mode) {
                WithFixtureImages {
                    ViewerNavHost(
                        container,
                        inPip = false,
                        links = links,
                        onPipEligible = {},
                        onFullscreen = {},
                        openInBrowser = { true },
                        rememberPlayer = { null }
                    )
                }
            }
        }
        waitForTag("account-button")
        compose.waitForIdle()
    }

    private fun open(route: String, tag: String) {
        shell()
        links.tryEmit(route)
        waitForTag(tag)
    }

    private fun waitForTag(tag: String) =
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    private fun capture(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("src/test/screenshots/${name}_$suffix.png")
    }

    @Test
    fun createProfile() {
        val user = FakeAccountSession.SALMA
        val account = if (tablet) user.copy(displayName = user.email) else user
        var submitted: String? = null
        val setup = object : ProfileSetup {
            override suspend fun profile() = throw CoreError.NotFound("profile")
            override suspend fun createProfile(displayName: String) {
                submitted = displayName
            }
        }
        compose.setContent {
            AunTheme(mode = look.mode) {
                Surface(Modifier.fillMaxSize()) { ProfilePrompt(account, setup) }
            }
        }
        val title = compose.onNodeWithText(if (look.ar) "إنشاء ملفك الشخصي" else "Create your profile")
        title.assertExists()
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(1)
        val field = compose.onNode(hasSetTextAction())
        field.assertTextContains(if (tablet) "" else "Salma Haddad")
        compose.onNodeWithText(if (look.ar) "اسم العرض" else "Display name").assertExists()
        capture("viewer_create_profile")
        val submit = compose.onNodeWithText(if (look.ar) "إنشاء الملف الشخصي" else "Create profile")
        field.performTextReplacement("   ")
        submit.assertIsNotEnabled()
        field.performTextReplacement("  سلمى  ")
        submit.performClick()
        title.assertDoesNotExist()
        assertEquals("سلمى", submitted)
    }

    @Test
    fun accountSheet() {
        shell()
        compose.onNodeWithTag("account-button").performClick()
        waitForTag("account-privacy")
        compose.mainClock.advanceTimeBy(SETTLE_MS)
        capture("viewer_account_sheet_profile")
    }

    @Test
    fun profile() {
        open(Routes.PROFILE, "profile-field-first_name")
        capture("viewer_profile_edit")
    }

    @Test
    fun timezones() {
        open(Routes.PROFILE, "profile-timezone")
        compose.onNodeWithTag("profile-timezone").performScrollTo().performClick()
        waitForTag("timezone-sheet")
        compose.mainClock.advanceTimeBy(SETTLE_MS)
        capture("viewer_profile_timezones")
    }

    @Test
    fun crop() {
        val bitmap = ViewerProfileFramesTest::class.java.getResourceAsStream("/thumbs/kahf.jpg")!!.use { BitmapFactory.decodeStream(it) }
        compose.setContent {
            AunTheme(mode = look.mode) { CropScreen(bitmap.asImageBitmap(), ProfileImage.AVATAR, onDone = {}, onCancel = {}) }
        }
        waitForTag("crop-screen")
        capture("viewer_profile_crop")
    }

    @Test
    fun privacy() {
        open(Routes.PRIVACY, "privacy-export")
        capture("viewer_privacy")
    }

    @Test
    fun privacyErased() {
        open(Routes.PRIVACY, "privacy-erase-field")
        compose.onNodeWithTag("privacy-erase-field").performScrollTo().performTextInput(if (look.ar) "حذف" else "DELETE")
        compose.onNodeWithTag("privacy-erase").performScrollTo().performClick()
        waitForTag("privacy-erase-done")
        compose.onNodeWithTag("privacy-erase-done").performScrollTo()
        capture("viewer_privacy_erased")
    }

    companion object {
        private const val TIMEOUT_MS = 10_000L
        private const val SETTLE_MS = 500L

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_tablet={1}")
        fun params(): List<Array<Any>> =
            ViewerEngagementFramesTest.Look.entries.flatMap { look -> listOf(false, true).map { arrayOf<Any>(look, it) } }
    }
}
