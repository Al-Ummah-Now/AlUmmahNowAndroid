package net.alummahnow.feature.studio

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import net.alummahnow.core.bridge.studio.UpgradeMode
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.studio.channels.FirstChannelActions
import net.alummahnow.feature.studio.channels.FirstChannelError
import net.alummahnow.feature.studio.channels.FirstChannelRefresh
import net.alummahnow.feature.studio.channels.FirstChannelScreen
import net.alummahnow.feature.studio.channels.FirstChannelStep
import net.alummahnow.feature.studio.channels.FirstChannelUiState
import net.alummahnow.feature.studio.terms.CreatorTermsGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val HOST = "videos.alummahnow.net"

/** Every state of the page of an account without a channel: en/ar, dark/light, phone/tablet. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class FirstChannelShotsTest(private val name: String) {
    private fun page(step: FirstChannelStep, refresh: FirstChannelRefresh = FirstChannelRefresh.Idle) =
        FirstChannelUiState.Page(step, refresh)

    private fun form(lang: Lang, error: FirstChannelError? = null, creating: Boolean = false) =
        page(FirstChannelStep.Form(if (lang == Lang.AR) "قناة أمينة" else "Amina\u2019s channel", creating, error))

    private fun state(lang: Lang): FirstChannelUiState = when (name) {
        "form" -> page(FirstChannelStep.Form())
        "creating" -> form(lang, creating = true)
        "name_taken" -> form(lang, FirstChannelError(R.string.studio_first_name_taken, FirstChannelError.Fix.NAME))
        "offline" -> form(lang, FirstChannelError(net.alummahnow.design.R.string.aun_error_network))
        "server_error" -> form(lang, FirstChannelError(R.string.studio_first_failed))
        "no_profile" -> form(lang, FirstChannelError(R.string.studio_first_no_profile, FirstChannelError.Fix.PROFILE))
        "terms_refused" -> form(lang, FirstChannelError(R.string.studio_first_terms_required, FirstChannelError.Fix.TERMS))
        "request" -> page(FirstChannelStep.NotAllowed(UpgradeMode.REQUEST), FirstChannelRefresh.NothingNew)
        "upgrade" -> page(FirstChannelStep.NotAllowed(UpgradeMode.PAY))
        "invitation" -> page(FirstChannelStep.NotAllowed(null))
        "no_more" -> page(FirstChannelStep.NotAllowed(null, another = true))
        "suspended" -> page(FirstChannelStep.Suspended)
        "deletion" -> page(FirstChannelStep.PendingDeletion)
        "load_failed" -> FirstChannelUiState.Failed(net.alummahnow.design.R.string.aun_error_network)
        else -> error(name)
    }

    @Composable
    private fun Shown(lang: Lang) {
        if (name == "terms") {
            CreatorTermsGate(
                saving = false,
                error = null,
                onOpenUrl = {},
                onAgree = {},
                webHost = HOST,
                title = stringResource(R.string.studio_first_terms_title),
                body = stringResource(R.string.studio_first_terms_body)
            )
        } else {
            FirstChannelScreen(state(lang), FirstChannelActions(), HOST)
        }
    }

    private fun shootAll(device: Device, mode: ThemeMode) =
        Lang.entries.forEach { lang -> shoot("first_channel_$name", lang, mode, device) { Shown(lang) } }

    @Test fun darkPhone() = shootAll(Device.PHONE, ThemeMode.DARK)

    @Test fun lightPhone() = shootAll(Device.PHONE, ThemeMode.LIGHT)

    @Test fun darkTablet() = shootAll(Device.TABLET, ThemeMode.DARK)

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun names() = listOf(
            "form", "creating", "name_taken", "offline", "server_error", "no_profile", "terms", "terms_refused", "request",
            "upgrade", "invitation", "no_more", "suspended", "deletion", "load_failed"
        )
    }
}

/** What the page's controls do, and that they can be reached and heard. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class FirstChannelScreenTest {
    @get:Rule val compose = createComposeRule()

    private fun show(step: FirstChannelStep, actions: FirstChannelActions, height: Int = 891) {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h${height}dp")
        compose.setContent { AunTheme { FirstChannelScreen(FirstChannelUiState.Page(step), actions, HOST) } }
    }

    @Test
    fun `without a name Create waits, and buttons are 48dp high`() {
        show(FirstChannelStep.Form(), FirstChannelActions())
        compose.onNodeWithTag("first-channel-create").assertIsNotEnabled().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("first-channel-refresh").assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun `in the space a keyboard leaves, typing keeps Create in view`() {
        show(FirstChannelStep.Form("Name"), FirstChannelActions(), height = 200)
        compose.onNodeWithTag("first-channel-create").assertIsNotDisplayed()
        compose.onNodeWithTag("first-channel-name").performScrollTo().performClick()
        compose.waitForIdle()
        val button = compose.onNodeWithTag("first-channel-create").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("$button", button.top >= 0.dp && button.bottom <= 200.dp)
    }

    @Test
    fun `Request tier says it opens the browser and goes to the upgrade page`() {
        val urls = mutableListOf<String>()
        show(FirstChannelStep.NotAllowed(UpgradeMode.REQUEST), FirstChannelActions(onOpenUrl = { urls += it }))
        compose.onNodeWithContentDescription("Request tier, opens in your browser").performScrollTo().performClick()
        assertEquals(listOf("https://$HOST/en/upgrade"), urls)
    }

    @Test
    fun `with the upgrade page off there is no link to it`() {
        show(FirstChannelStep.NotAllowed(null), FirstChannelActions())
        compose.onNodeWithTag("first-channel-upgrade").assertDoesNotExist()
        compose.onNodeWithTag("first-channel-name").assertDoesNotExist()
        compose.onNodeWithTag("first-channel-refresh").assertExists()
    }

    @Test
    fun `paid tiers are not offered, only help`() {
        show(FirstChannelStep.NotAllowed(UpgradeMode.PAY), FirstChannelActions())
        compose.onNodeWithTag("first-channel-upgrade").assertDoesNotExist()
        compose.onNodeWithTag("first-channel-contact").assertExists()
    }

    @Test
    fun `a missing profile can be created from the page`() {
        var asked = 0
        show(
            FirstChannelStep.Form("Name", error = FirstChannelError(R.string.studio_first_no_profile, FirstChannelError.Fix.PROFILE)),
            FirstChannelActions(onCreateProfile = { asked++ })
        )
        compose.onNodeWithTag("first-channel-profile").performScrollTo().performClick()
        assertEquals(1, asked)
    }
}
