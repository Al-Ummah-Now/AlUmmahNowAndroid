package net.alummahnow.feature.viewer

import app.cash.turbine.test
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.viewer.BellLevel
import net.alummahnow.core.bridge.viewer.PlaylistVisibility
import net.alummahnow.core.bridge.viewer.ViewerRejected
import net.alummahnow.feature.viewer.engage.EngagementViewModel
import net.alummahnow.feature.viewer.library.LibraryList
import net.alummahnow.feature.viewer.library.LibraryViewModel
import net.alummahnow.fixtures.BrandChannel
import net.alummahnow.fixtures.FakeViewerRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ViewerViewModelsTest {
    private val video = BrandChannel.kahf.id

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    private fun engage(repo: FakeViewerRepository?, userId: String? = "u1") =
        EngagementViewModel(repo, userId, video, BrandChannel.CHANNEL_ID, likes = 312)

    @Test
    fun `a guest is asked to sign in and nothing is sent`() = runTest {
        val vm = engage(null, null)
        vm.notices.test {
            vm.toggleLike()
            assertEquals(ViewerNotice.SignInNeeded, awaitItem())
            assertFalse(vm.openSave())
            assertEquals(ViewerNotice.SignInNeeded, awaitItem())
        }
        assertFalse(vm.state.value.signedIn)
        assertFalse(vm.state.value.liked)
    }

    @Test
    fun `loads the account's state for the video`() = runTest {
        val repo = FakeViewerRepository().apply {
            likedIds += video
            subscribed = true
            bellLevel = BellLevel.ALL
            watchLaterIds += video
        }
        val s = engage(repo).state.value
        assertTrue(s.liked)
        assertEquals(313L, s.likes)
        assertTrue(s.subscribed)
        assertEquals(BellLevel.ALL, s.bell)
        assertTrue(s.inWatchLater)
    }

    @Test
    fun `a refused like goes back and says why`() = runTest {
        val repo = FakeViewerRepository()
        val vm = engage(repo)
        repo.failNext = ViewerRejected(ViewerRejected.VIDEOS_BANNED, 403)
        vm.notices.test {
            vm.toggleLike()
            assertEquals(ViewerNotice.Plain(R.string.viewer_error_banned), awaitItem())
        }
        assertFalse(vm.state.value.liked)
        assertEquals(312L, vm.state.value.likes)
    }

    @Test
    fun `subscribing starts on highlights and the bell changes`() = runTest {
        val repo = FakeViewerRepository()
        val vm = engage(repo)
        vm.toggleSubscribe()
        assertTrue(vm.state.value.subscribed)
        assertEquals(BellLevel.HIGHLIGHTS, vm.state.value.bell)
        vm.setBell(BellLevel.NONE)
        assertEquals(BellLevel.NONE, vm.state.value.bell)
        assertEquals(listOf("subscribe:true", "bell:none"), repo.calls)
    }

    @Test
    fun `watch later full keeps the video out`() = runTest {
        val repo = FakeViewerRepository()
        val vm = engage(repo)
        repo.failNext = ViewerRejected(ViewerRejected.WATCH_LATER_FULL, 409)
        vm.notices.test {
            vm.toggleWatchLater()
            assertEquals(ViewerNotice.Plain(R.string.viewer_error_watch_later_full), awaitItem())
        }
        assertFalse(vm.state.value.inWatchLater)
    }

    @Test
    fun `saves to a playlist and creates one with the video`() = runTest {
        val repo = FakeViewerRepository()
        val vm = engage(repo)
        assertTrue(vm.openSave())
        val p2 = vm.state.value.playlists!!.first { it.id == "p2" }
        assertTrue(video in p2.videoIds)
        vm.notices.test {
            vm.togglePlaylist(p2)
            assertEquals(ViewerNotice.Plain(R.string.viewer_removed_from, p2.title), awaitItem())
            vm.createPlaylist("  Night  ", PlaylistVisibility.PRIVATE)
            assertEquals(ViewerNotice.Plain(R.string.viewer_saved_to, "Night"), awaitItem())
        }
        assertFalse(video in vm.state.value.playlists!!.first { it.id == "p2" }.videoIds)
        assertEquals("p-new", vm.state.value.playlists!!.first().id)
        assertEquals(listOf("playlist:p2:false", "create:Night:private"), repo.calls)
    }

    @Test
    fun `an expired session asks to sign in again`() = runTest {
        val repo = FakeViewerRepository()
        val vm = engage(repo)
        repo.failNext = CoreError.NotSignedIn()
        vm.notices.test {
            vm.toggleLike()
            assertEquals(ViewerNotice.SignInNeeded, awaitItem())
        }
    }

    @Test
    fun `history pages, removes, pauses and clears`() = runTest {
        val repo = FakeViewerRepository()
        val vm = LibraryViewModel(repo, LibraryList.HISTORY)
        assertEquals(4, vm.state.value.videos.size)
        assertTrue(vm.state.value.hasMore)
        vm.loadMore()
        assertEquals(6, vm.state.value.videos.size)
        assertNull(vm.state.value.nextCursor)
        val first = vm.state.value.videos.first()
        vm.remove(first)
        assertFalse(vm.state.value.videos.any { it.id == first.id })
        vm.setHistoryPaused(true)
        assertTrue(vm.state.value.historyPaused)
        vm.clearHistory()
        assertTrue(vm.state.value.isEmpty)
        assertEquals(listOf("history_remove:${first.id}", "history_paused:true", "history_clear"), repo.calls)
    }

    @Test
    fun `a failed remove puts the video back`() = runTest {
        val repo = FakeViewerRepository()
        val vm = LibraryViewModel(repo, LibraryList.WATCH_LATER)
        val before = vm.state.value.videos
        repo.failNext = CoreError.Network(IOException("offline"))
        vm.notices.test {
            vm.remove(before.first())
            assertEquals(ViewerNotice.Plain(R.string.viewer_error_network), awaitItem())
        }
        assertEquals(before, vm.state.value.videos)
    }

    @Test
    fun `an empty list says so`() = runTest {
        val vm = LibraryViewModel(FakeViewerRepository(), LibraryList.LIKED)
        assertTrue(vm.state.value.isEmpty)
    }

    @Test
    fun `channel discovery checks the full access list and profile owner for mobile and TV`() {
        val channels = setOf("owned", "managed")
        assertTrue(hideChannelSubscription("me", null, "owned"))
        assertTrue(hideChannelSubscription("me", channels, "owned"))
        assertTrue(hideChannelSubscription("me", channels, "managed", "someone"))
        assertTrue(hideChannelSubscription("me", channels, "profile", "me"))
        assertFalse(hideChannelSubscription("me", channels, "other", "someone"))
        assertFalse(hideChannelSubscription(null, channels, "owned"))
    }

    @Test
    fun `acting as a channel hides subscribe on that same channel`() = runTest {
        val repo = FakeViewerRepository().apply {
            commentAuthor = commentAuthor.copy(channelId = BrandChannel.CHANNEL_ID)
        }
        val vm = EngagementViewModel(repo, "u1", video, BrandChannel.CHANNEL_ID, likes = 10)
        assertTrue(vm.state.value.ownChannel)
        assertFalse(vm.state.value.canSubscribe)
    }
}
