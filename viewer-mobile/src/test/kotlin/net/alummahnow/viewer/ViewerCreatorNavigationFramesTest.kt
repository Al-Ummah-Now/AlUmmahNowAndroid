package net.alummahnow.viewer

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.flow.emptyFlow
import net.alummahnow.core.bridge.links.StudioHandOff
import net.alummahnow.core.bridge.notifications.CalendarEvent
import net.alummahnow.core.bridge.notifications.EventsFilter
import net.alummahnow.core.bridge.notifications.EventsRepository
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.core.bridge.viewer.ViewerCreatorNavigation
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.design.theme.AunTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerCreatorNavigationFramesTest(private val look: ViewerEngagementFramesTest.Look, private val tablet: Boolean) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun entitledAccountDestinations() = capture(true)

    @Test
    fun standardAccountDestinations() = capture(false)

    /** Acting as a channel: Studio, its app from the store, and the channel's posts, each its own entry. */
    @Test
    fun actingAsAChannel() = capture(true, ChannelLiveFixture.channels(look.ar), "channel")

    private fun capture(
        eligible: Boolean,
        channels: List<StudioChannel> = emptyList(),
        account: String = if (eligible) "creator" else "standard"
    ) {
        val device = if (tablet) "w1024dp-h640dp-land-xhdpi" else "w360dp-h800dp-port-xhdpi"
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-$device")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val session = FakeAccountSession()
        session.sign(if (look.ar) FakeAccountSession.SALMA.copy(displayName = "سلمى حداد") else FakeAccountSession.SALMA)
        val base = SignInContainer(context, session, arabic = look.ar, channels = channels)
        val container = object : ViewerContainer by base {
            override val viewer: ViewerRepository = object : ViewerRepository by requireNotNull(base.viewer) {
                override suspend fun creatorNavigation() = ViewerCreatorNavigation(eligible, if (eligible) 2 else 0)
            }

            override val studioApp = object : StudioApp {
                override val isInstalled = false
                override val storeUrl = "https://play.google.com/store/apps/details?id=studio".takeIf { channels.isNotEmpty() }
                override suspend fun prepare() = Unit
                override fun open(page: StudioHandOff) = false
            }
            override fun viewerFor(userId: String?, channelId: String?) = viewer
            override val events = object : EventsRepository {
                override suspend fun viewerFeatures() = if (eligible) UserFeatures(setOf(UserFeatures.UPLOAD)) else UserFeatures.NONE
                override suspend fun upcomingEvents(filter: EventsFilter, limit: Int) = emptyList<CalendarEvent>()
            }
        }
        compose.setContent {
            AunTheme(mode = look.mode) {
                // The Home rails behind the account menu show their thumbnails, not empty placeholders.
                WithFixtureImages {
                    ViewerNavHost(container, false, emptyFlow(), {}, { true }, rememberPlayer = { null })
                }
            }
        }
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("account-button")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("account-button").performClick()
        if (eligible) {
            compose.onNodeWithTag("account-studio").assertExists()
            compose.onNodeWithTag("account-invites").assertExists()
        } else {
            compose.onNodeWithTag("account-studio").assertDoesNotExist()
            compose.onNodeWithTag("account-invites").assertDoesNotExist()
        }
        channels.firstOrNull()?.let { channel ->
            val name = channel.localizedName(if (look.ar) "ar" else "en")
            compose.onNode(hasText(name) and isSelectable()).performScrollTo().performClick()
            compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("account-posts")).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("account-posts").performScrollTo()
        }
        val size = if (tablet) "tablet" else "phone"
        compose.onRoot().captureRoboImage("src/test/screenshots/viewer_account_nav_${account}_${look.file}_$size.png")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_tablet={1}")
        fun params(): List<Array<Any>> =
            ViewerEngagementFramesTest.Look.entries.flatMap { look -> listOf(false, true).map { arrayOf<Any>(look, it) } }
    }
}
