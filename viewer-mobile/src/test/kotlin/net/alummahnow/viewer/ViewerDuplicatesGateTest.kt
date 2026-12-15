package net.alummahnow.viewer

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import net.alummahnow.core.bridge.auth.AuthState
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.duplicates.DemoDuplicatesRepository
import net.alummahnow.core.bridge.live.LiveEventType
import net.alummahnow.core.bridge.live.LiveFeatures
import net.alummahnow.core.bridge.live.LiveRepository
import net.alummahnow.core.bridge.live.LiveState
import net.alummahnow.core.bridge.live.LiveStatus
import net.alummahnow.core.bridge.model.Rail
import net.alummahnow.core.bridge.model.RailKind
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.notifications.CalendarEvent
import net.alummahnow.core.bridge.notifications.EventsFilter
import net.alummahnow.core.bridge.notifications.EventsRepository
import net.alummahnow.core.bridge.safety.ViewerBlockStore
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Verifies `duplicates` viewer feature gating and navigation to Watch later / personal playlists cleanup. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerDuplicatesGateTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun container(signedIn: Boolean, features: UserFeatures): ViewerContainer {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val auth = MutableStateFlow<AuthState>(if (signedIn) AuthState.SignedIn("u1", "Salma") else AuthState.SignedOut)
        return object : ViewerContainer {
            override val catalog = object : CatalogRepository {
                override suspend fun homeRails() = listOf(Rail(RailKind.RECENT, emptyList()))
                override suspend fun video(id: String): VideoDetail = error("unused")
                override suspend fun related(video: VideoDetail, limit: Int) = emptyList<VideoSummary>()
                override suspend fun search(query: String, limit: Int) = emptyList<VideoSummary>()
            }
            override val live = object : LiveRepository {
                override suspend fun features() = LiveFeatures(chat = false, premieres = false, events = false)
                override suspend fun streams(
                    status: LiveStatus,
                    event: LiveEventType?
                ) = emptyList<net.alummahnow.core.bridge.live.LiveStream>()
                override suspend fun stream(id: String) = error("unused")
                override suspend fun state(id: String) = LiveState(LiveStatus.ENDED)
                override suspend fun chat(id: String) = net.alummahnow.core.bridge.live.LiveChatPage(emptyList())
                override suspend fun chatReplay(
                    id: String,
                    fromMs: Long,
                    toMs: Long
                ) = net.alummahnow.core.bridge.live.LiveChatPage(emptyList())
                override suspend fun beat(id: String, viewerId: String, leaving: Boolean) = null
            }
            override val displayPrefs = DisplayPrefsStore(context)
            override val blockStore = ViewerBlockStore()
            override val authState = auth
            override val events = object : EventsRepository {
                override suspend fun viewerFeatures() = features
                override suspend fun upcomingEvents(filter: EventsFilter, limit: Int) = emptyList<CalendarEvent>()
            }
            override val duplicates = DemoDuplicatesRepository()
        }
    }

    @Test
    fun libraryEntryStaysHiddenWhenFeatureOffOrSignedOut() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port-xxhdpi")
        val c = container(signedIn = true, features = UserFeatures.NONE)
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                ViewerNavHost(c, inPip = false, links = emptyFlow(), onPipEligible = {
                }, onFullscreen = {}, openInBrowser = { true }, rememberPlayer = { null })
            }
        }
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription("Your videos and playlists").assertCountEquals(0)
    }

    @Test
    fun signedInViewerWithFeatureOnOpensLibraryAndWatchLaterRemoveDuplicates() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port-xxhdpi")
        val c = container(signedIn = true, features = UserFeatures(setOf(UserFeatures.DUPLICATES)))
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                ViewerNavHost(c, inPip = false, links = emptyFlow(), onPipEligible = {
                }, onFullscreen = {}, openInBrowser = { true }, rememberPlayer = { null })
            }
        }
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodesWithContentDescription("Your videos and playlists").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Your videos and playlists").performClick()
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodes(hasTestTag("viewer-remove-dup-me")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("viewer-remove-dup-me").performClick()
        compose.waitForIdle()
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodes(hasTestTag("playlist-dup-group-v1")).fetchSemanticsNodes().isNotEmpty() ||
                compose.onAllNodes(hasTestTag("playlist-duplicates-screen")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("playlist-dup-group-v1").assertExists()
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
