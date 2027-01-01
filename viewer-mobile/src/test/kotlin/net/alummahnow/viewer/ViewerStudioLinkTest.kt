package net.alummahnow.viewer

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.emptyFlow
import net.alummahnow.core.bridge.links.StudioHandOff
import net.alummahnow.core.bridge.notifications.CalendarEvent
import net.alummahnow.core.bridge.notifications.EventsFilter
import net.alummahnow.core.bridge.notifications.EventsRepository
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.design.theme.AunTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Studio and Upload open the Studio app when it is there, else the website, for the channel the person acts as. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerStudioLinkTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val pages = mutableListOf<String>()
    private val studio = object : StudioApp {
        override var isInstalled = false
        override var storeUrl: String? = null
        val opened = mutableListOf<StudioHandOff>()
        var prepared = 0
        override suspend fun prepare() {
            prepared++
        }
        override fun open(page: StudioHandOff) = isInstalled.also { if (it) opened += page }
    }
    private val site = "${BuildConfig.WEB_BASE_URL}/en"

    private fun show(channels: List<StudioChannel> = listOf(StudioChannel("ch-1", "Noor"))) {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h1600dp-port-mdpi")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val session = FakeAccountSession().apply { sign(FakeAccountSession.SALMA) }
        val base = SignInContainer(context, session, channels = channels)
        val container = object : ViewerContainer by base {
            override val studioApp = this@ViewerStudioLinkTest.studio
            override val events = object : EventsRepository {
                override suspend fun viewerFeatures() = UserFeatures(setOf(UserFeatures.UPLOAD))
                override suspend fun upcomingEvents(filter: EventsFilter, limit: Int) = emptyList<CalendarEvent>()
            }
        }
        compose.setContent {
            AunTheme { ViewerNavHost(container, false, emptyFlow(), {}, { pages.add(it) }, rememberPlayer = { null }) }
        }
        waitFor("account-button")
    }

    private fun waitFor(tag: String) =
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    private fun openMenu() {
        compose.onNodeWithTag("account-button").performClick()
        waitFor("account-settings")
    }

    private fun tapStudio() {
        openMenu()
        compose.onNodeWithTag("account-studio").performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun tapUpload() {
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(UPLOAD).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(UPLOAD).performClick()
        compose.waitForIdle()
    }

    private fun actAsTheChannel() {
        openMenu()
        compose.onNode(hasText("Noor") and isSelectable()).performScrollTo().performClick()
        compose.waitForIdle()
    }

    @Test
    fun withoutTheAppTheWebsiteOpens() {
        show()
        tapUpload()
        tapStudio()
        assertEquals(listOf("$site/upload", "$site/studio"), pages)
    }

    @Test
    fun actingAsAChannelItsOwnPagesOpen() {
        show()
        actAsTheChannel()
        compose.onNodeWithTag("account-studio").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(listOf("$site/studio/ch-1"), pages)
    }

    @Test
    fun theAppOpensOnTheSameAccountAndChannel() {
        studio.isInstalled = true
        show()
        assertEquals("asked before anyone taps", 1, studio.prepared)
        tapUpload()
        actAsTheChannel()
        compose.onNodeWithTag("account-studio").performScrollTo().performClick()
        compose.waitForIdle()
        val user = FakeAccountSession.SALMA.userId
        assertEquals(
            listOf(StudioHandOff("$site/studio", user, upload = true), StudioHandOff("$site/studio/ch-1", user, upload = false)),
            studio.opened
        )
        assertEquals(emptyList<String>(), pages)
    }

    @Test
    fun someoneWithoutAChannelGetsTheWebsitesPage() {
        studio.isInstalled = true
        show(channels = emptyList())
        tapUpload()
        assertEquals(listOf("$site/upload"), pages)
        openMenu()
        compose.onNodeWithTag("account-studio").assertDoesNotExist()
        compose.onNodeWithTag("account-get-studio").assertDoesNotExist()
    }

    @Test
    fun postsHasItsOwnEntry() {
        show()
        actAsTheChannel()
        compose.onNodeWithTag("account-posts").performScrollTo().performClick()
        waitFor("studio-posts")
        assertEquals(emptyList<String>(), pages)
    }

    @Test
    fun getStudioIsOfferedOnlyWhenItIsInTheStoreAndNotHere() {
        show()
        openMenu()
        compose.onNodeWithTag("account-get-studio").assertDoesNotExist()
    }

    @Test
    fun getStudioOpensItsStorePage() {
        studio.storeUrl = "https://play.google.com/store/apps/details?id=studio"
        show()
        openMenu()
        compose.onNodeWithTag("account-get-studio").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(listOf(studio.storeUrl), pages)
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
        val UPLOAD = hasContentDescription("Upload")
    }
}
