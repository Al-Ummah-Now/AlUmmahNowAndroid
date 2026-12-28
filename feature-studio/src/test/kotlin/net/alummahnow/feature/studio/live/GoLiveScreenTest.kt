package net.alummahnow.feature.studio.live

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.Locale
import net.alummahnow.core.bridge.studio.LiveChatLine
import net.alummahnow.core.bridge.studio.LiveStreamDraft
import net.alummahnow.design.theme.AunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What the Go live page lets a person do in each state. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class GoLiveScreenTest {
    @get:Rule val compose = createComposeRule()

    private val calls = mutableListOf<String>()
    private val actions = GoLiveActions(
        onGoLive = { calls += "go" },
        onAllow = { calls += "allow" },
        onRetryCamera = { calls += "retry" },
        onStayLive = { calls += "stay" },
        onEnd = { calls += "end" }
    )
    private val setup = LiveSessionState(
        step = LiveStep.SETUP,
        owner = LiveOwner("u1", "c1"),
        draft = LiveStreamDraft("Evening adhkar"),
        cameras = listOf(LiveDevice("0", null, LiveDeviceKind.BACK_CAMERA), LiveDevice("1", null, LiveDeviceKind.FRONT_CAMERA)),
        camera = LiveDevice("0", null, LiveDeviceKind.BACK_CAMERA),
        hasTorch = true
    )
    private val onAir = setup.copy(
        step = LiveStep.ON_AIR,
        streamId = "s1",
        startedAtMs = 1,
        viewers = 12,
        isChatOpen = true,
        chat = listOf(LiveChatLine("1", "Maryam Haddad", text = "Assalamu alaikum"))
    )

    private fun show(
        state: LiveSessionState,
        page: GoLivePage = GoLivePage(),
        qualifiers: String = "en-ldltr-w411dp-h891dp-mdpi",
        fontScale: Float = 1f
    ) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        compose.setContent {
            AunTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    GoLiveScreen(state, page, actions) { Box(it) }
                }
            }
        }
    }

    @Test fun `every problem has words of its own in English and Arabic`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        fun words(
            language: String
        ) = context.createConfigurationContext(Configuration().apply { setLocale(Locale.forLanguageTag(language)) })
            .let { inLanguage -> LiveProblem.entries.associateWith { inLanguage.getString(it.text()) } }
        val english = words("en")
        val arabic = words("ar")
        LiveProblem.entries.forEach {
            assertTrue("$it", english.getValue(it).isNotBlank() && arabic.getValue(it).any { c -> c in '\u0621'..'\u064A' })
        }
        assertEquals(LiveProblem.entries.size, english.values.toSet().size)
        assertEquals(LiveProblem.entries.size, arabic.values.toSet().size)
    }

    @Test fun `without the camera permission Go live is off and Allow asks`() {
        show(setup.copy(problem = LiveProblem.CAMERA_DENIED))
        compose.onNodeWithTag("live-go").assertIsNotEnabled()
        compose.onNodeWithTag("live-allow").performClick()
        assertEquals(listOf("allow"), calls)
    }

    @Test fun `the button that helps is seen whole above the form`() {
        show(setup.copy(problem = LiveProblem.MICROPHONE_DENIED), GoLivePage(mustUseSettings = true))
        compose.onNodeWithTag("live-allow").assertHeightIsAtLeast(48.dp).assertIsDisplayed()
        val button = compose.onNodeWithTag("live-allow").fetchSemanticsNode()
        assertEquals(button.size.height.toFloat(), button.boundsInRoot.height, 1f)
        compose.onNodeWithTag("live-go").assertIsDisplayed()
    }

    @Test fun `nothing looks refused while Android asks`() {
        show(setup.copy(problem = LiveProblem.CAMERA_DENIED), GoLivePage(isAskingPermission = true))
        compose.onAllNodesWithTag("live-camera-message").assertCountEquals(0)
        compose.onNodeWithTag("live-go").assertIsNotEnabled()
    }

    @Test fun `a camera in use can be tried again`() {
        show(setup.copy(problem = LiveProblem.CAMERA_FAILED))
        compose.onNodeWithTag("live-camera-retry").performClick()
        assertEquals(listOf("retry"), calls)
    }

    @Test fun `a refusal by the server can be tried again`() {
        show(setup.copy(problem = LiveProblem.BUSY))
        compose.onNodeWithTag("live-go").assertIsEnabled().performClick()
        assertEquals(listOf("go"), calls)
    }

    @Test fun `the end question hides what is behind it from TalkBack`() {
        show(onAir, GoLivePage(isEndAsked = true))
        compose.onAllNodesWithTag("live-mute").assertCountEquals(0)
        compose.onNodeWithTag("live-stay").performClick()
        compose.onNodeWithTag("live-end-confirm").performClick()
        assertEquals(listOf("stay", "end"), calls)
    }

    @Test fun `a stream that cannot go on only offers to end`() {
        show(onAir.copy(step = LiveStep.STOPPED, problem = LiveProblem.END_NOT_CONFIRMED))
        compose.onAllNodesWithTag("live-go-again").assertCountEquals(0)
        compose.onNodeWithTag("live-end-confirm").assertExists()
    }

    private fun assertTargets() {
        val nodes = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes()
        assertTrue(nodes.isNotEmpty())
        nodes.forEach {
            val bounds = it.touchBoundsInRoot
            assertTrue("${it.config} $bounds", bounds.width >= 47.5f && bounds.height >= 47.5f)
        }
    }

    /** On a screen that shows the whole form: a control cut by the sheet's edge has a smaller target until it is scrolled. */
    @Test fun `setup has targets of 48dp`() {
        show(setup, qualifiers = "en-ldltr-w411dp-h1500dp-port-mdpi")
        assertTargets()
    }

    @Test fun `on air has targets of 48dp`() {
        show(onAir)
        assertTargets()
    }

    @Test fun `with the largest letters Go live is still in reach on a small phone`() {
        show(setup, qualifiers = "ar-ldrtl-w360dp-h640dp-mdpi", fontScale = 2f)
        compose.onNodeWithTag("live-go").assertIsDisplayed().performClick()
        assertEquals(listOf("go"), calls)
        compose.onNodeWithTag("live-tags").performScrollTo().assertIsDisplayed()
    }
}
