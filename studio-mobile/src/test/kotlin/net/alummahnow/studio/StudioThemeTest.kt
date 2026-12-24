package net.alummahnow.studio

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.flow.emptyFlow
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.design.theme.AppTheme
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.ThemeMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Light or Dark in Studio, from the account sheet: the choice is the device's, whoever is signed in. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-ldltr-w411dp-h2400dp-port-mdpi", application = android.app.Application::class)
class StudioThemeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val base: File = Files.createTempDirectory("studio-theme").toFile()
    private val session = FakeSession("a", "b")
    private val container = FakeContainer(
        base,
        session,
        mapOf(
            "a" to FakeStudioRepository(StudioChannel("ca", "Channel A")),
            "b" to FakeStudioRepository(StudioChannel("cb", "Channel B"))
        )
    )
    private var dark: Boolean? = null

    @After fun stop() {
        base.deleteRecursively()
    }

    private fun waitFor(tag: String) =
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    private fun waitGone(tag: String) =
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isEmpty() }

    private fun switchTo(id: String) {
        compose.onNodeWithTag("account-button").performClick()
        waitFor("account-$id")
        compose.onNodeWithTag("account-$id").performClick()
        compose.waitUntil(TIMEOUT_MS) { session.active.value?.userId == id }
        waitFor("tab-create")
    }

    private fun signOut(id: String) {
        compose.onNodeWithTag("account-button").performClick()
        waitFor("sign-out-$id")
        compose.onNodeWithTag("sign-out-$id").performClick()
        waitFor("confirm-ok")
        compose.onNodeWithTag("confirm-ok").performClick()
        waitGone("confirm-ok")
    }

    @Test
    fun `the theme is picked from the account sheet, and stays after a switch and signing out`() {
        compose.setContent {
            AppTheme(container.displayPrefs, siteTheme = null) {
                StudioApp(container, emptyFlow(), openInBrowser = { true })
                dark = LocalFanous.current.dark
            }
        }
        waitFor("tab-create")
        listOf("Night (dark)" to true, "Parchment (light)" to false).forEach { (choice, isDark) ->
            compose.onNodeWithTag("account-button").performClick()
            waitFor("theme-language")
            compose.onNodeWithTag("theme-language").performScrollTo().performClick()
            waitFor("theme-language-sheet")
            compose.onAllNodes(hasTestTag("account-sheet")).assertCountEquals(0)
            compose.onNodeWithText(choice).performClick()
            // Behind the sheet, at once.
            compose.waitUntil(TIMEOUT_MS) { dark == isDark }
            compose.onNodeWithText(choice).assertIsSelected()
            Espresso.pressBack()
            waitGone("theme-language-sheet")
        }
        switchTo("b")
        signOut("b")
        compose.waitUntil(TIMEOUT_MS) { session.active.value?.userId == "a" }
        signOut("a")
        compose.waitUntil(TIMEOUT_MS) { session.active.value == null }
        compose.waitForIdle()
        assertEquals(false, dark)
        assertEquals(ThemeMode.LIGHT, container.displayPrefs.themeNow())
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
