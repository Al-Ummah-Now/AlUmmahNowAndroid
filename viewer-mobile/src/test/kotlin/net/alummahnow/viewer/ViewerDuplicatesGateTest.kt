package net.alummahnow.viewer

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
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
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.DisplayPrefsStore
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.fixtures.FakeViewerRepository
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

    private fun container(features: UserFeatures): ViewerContainer = playlistManagerFixture(features)

    private fun openManager() {
        // Your videos and playlists open from More, as on the website.
        compose.onNodeWithText("More").performClick()
        compose.onNode(hasText("Your videos and playlists") and hasAnyAncestor(hasClickAction()), useUnmergedTree = true).performClick()
        compose.onNodeWithTag("library-playlists").performClick()
    }

    @Test
    fun signedInViewerWithoutFeatureHasNoCleanupAction() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port-xxhdpi")
        show(UserFeatures.NONE)
        openManager()
        compose.onNodeWithTag("manage-actions-me").assertDoesNotExist()
    }

    @Test
    fun signedInViewerWithFeatureOpensWatchLaterCleanupInsideManagePlaylists() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port-xxhdpi")
        show(UserFeatures(setOf(UserFeatures.DUPLICATES)))
        openManager()
        compose.onNodeWithTag("manage-actions-me").performClick()
        compose.onNodeWithTag("viewer-remove-dup-me").performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag("playlist-dup-group-v1")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun show(features: UserFeatures) {
        val c = container(features)
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                ViewerNavHost(c, inPip = false, links = emptyFlow(), onFullscreen = {}, openInBrowser = { true }, rememberPlayer = { null })
            }
        }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("More").fetchSemanticsNodes().isNotEmpty()
        }
    }
}

internal fun playlistManagerFixture(features: UserFeatures, arabic: Boolean = false): ViewerContainer {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val auth = MutableStateFlow<AuthState>(AuthState.SignedIn("u1", "Salma"))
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
        override val viewer: ViewerRepository = FakeViewerRepository(arabic)
    }
}
