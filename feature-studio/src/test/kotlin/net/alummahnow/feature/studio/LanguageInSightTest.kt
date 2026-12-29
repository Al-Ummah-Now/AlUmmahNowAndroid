package net.alummahnow.feature.studio

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.Locale
import net.alummahnow.design.components.ThemeAndLanguageSheet
import net.alummahnow.design.language.AppLanguage
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.DisplayPrefsStore
import net.alummahnow.feature.account.signin.SignInUiState
import net.alummahnow.feature.studio.channels.AccountSheet
import net.alummahnow.feature.studio.signin.SignInScreen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The language from the sign-in screen and from the account sheet, on Android 8 to 12, where the app keeps it itself. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [26, 30, 32], application = Application::class, qualifiers = "en-rUS-w411dp-h891dp-port")
class LanguageInSightTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app get() = RuntimeEnvironment.getApplication()
    private val startLocale = Locale.getDefault()

    @Before fun register() {
        shadowOf(app.packageManager).run {
            addActivityIfNotPresent(ComponentName(app, SignInActivity::class.java))
            addActivityIfNotPresent(ComponentName(app, SheetActivity::class.java))
        }
    }

    @After fun reset() = Locale.setDefault(startLocale)

    private fun ActivityScenario<out ComponentActivity>.assertShows(language: String, direction: Int) = onActivity {
        assertEquals(language, it.resources.configuration.locales[0].language)
        assertEquals(direction, it.resources.configuration.layoutDirection)
    }

    @Test fun `the sign-in screen changes at once, without an account, and a new start keeps it`() {
        ActivityScenario.launch(SignInActivity::class.java).use { screen ->
            compose.onNodeWithTag("language-switch").assertTextEquals("العربية").performClick()
            compose.onNodeWithTag("language-switch").assertTextEquals("English")
            screen.assertShows("ar", View.LAYOUT_DIRECTION_RTL)
        }
        ActivityScenario.launch(SignInActivity::class.java).use { screen ->
            screen.assertShows("ar", View.LAYOUT_DIRECTION_RTL)
            compose.onNodeWithTag("language-switch").performClick()
            compose.onNodeWithTag("language-switch").assertTextEquals("العربية")
            screen.assertShows("en", View.LAYOUT_DIRECTION_LTR)
        }
    }

    @Test fun `the account sheet names the language and its choices change it at once`() {
        ActivityScenario.launch(SheetActivity::class.java).use { screen ->
            compose.onNodeWithText("Match device (English)", useUnmergedTree = true).assertExists()
            compose.onNodeWithTag("theme-language").performClick()
            compose.onNodeWithText("العربية").performScrollTo().performClick()
            compose.waitForIdle()
            screen.assertShows("ar", View.LAYOUT_DIRECTION_RTL)
            assertEquals("ar", AppLanguage.current(app))
            // The sheet again, in Arabic, with the choice by its own name.
            compose.onNodeWithText("العربية", useUnmergedTree = true).assertExists()
            compose.onNodeWithTag("theme-language").performClick()
            compose.onNodeWithText("مطابقة الجهاز (الإنجليزية)").performScrollTo().performClick()
            compose.waitForIdle()
            screen.assertShows("en", View.LAYOUT_DIRECTION_LTR)
        }
    }
}

/** As every activity of the apps: its texts and direction are the chosen language's. */
abstract class InAppLanguage : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLanguage.wrap(newBase))
}

class SignInActivity : InAppLanguage() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AunTheme { SignInScreen(SignInUiState.Idle, {}, null, null) } }
    }
}

class SheetActivity : InAppLanguage() {
    private val choosing = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AunTheme {
                if (choosing.value) {
                    ThemeAndLanguageSheet(DisplayPrefsStore(applicationContext), onDismiss = { choosing.value = false })
                } else {
                    AccountSheet(
                        accounts = emptyList(),
                        activeUserId = null,
                        channel = null,
                        onSwitchAccount = {},
                        onAddAccount = {},
                        onSignOut = {},
                        onSwitchChannel = {},
                        onDismiss = {},
                        webHost = "videos.alummahnow.net",
                        onThemeAndLanguage = { choosing.value = true }
                    )
                }
            }
        }
    }
}
