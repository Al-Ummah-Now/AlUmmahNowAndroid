package net.alummahnow.viewer

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.feature.viewer.subscriptions.AllSubscriptions
import net.alummahnow.feature.viewer.subscriptions.SubscriptionsViewModel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A channel blocked on this device a moment ago is hidden at once, whatever the server still answers. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class BlockedSubscriptionsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val blocked: (String?, String?) -> Boolean = { id, _ -> id == "history" }

    @Test
    fun `not in the row on Subscriptions`() {
        RuntimeEnvironment.setQualifiers("en-ldltr-${DiscoveryFrameDevice.TABLET.qualifiers}")
        val viewer = SubscriptionServer(SubscriptionServer.seven).repository()
        compose.setContent {
            AunTheme {
                WithFixtureImages {
                    SubscriptionFeed(viewer, "u1", {}, {}, {}, { it }, {}, blocked) { Text("Subscriptions") }
                }
            }
        }
        shows("subscription-channel")
    }

    @Test
    fun `not on All subscriptions`() {
        RuntimeEnvironment.setQualifiers("en-ldltr-${DiscoveryFrameDevice.TABLET.qualifiers}")
        val vm = SubscriptionsViewModel(SubscriptionServer(SubscriptionServer.seven).repository(), "en")
        compose.setContent { AunTheme { WithFixtureImages { AllSubscriptions(vm, {}, {}, isBlocked = blocked) } } }
        shows("subscription-open")
    }

    private fun shows(tag: String) {
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(hasTestTag(tag) and hasContentDescription("Quran channel", substring = true)).assertCountEquals(1)
        compose.onAllNodes(hasTestTag(tag) and hasContentDescription("Islamic history", substring = true)).assertCountEquals(0)
    }
}
