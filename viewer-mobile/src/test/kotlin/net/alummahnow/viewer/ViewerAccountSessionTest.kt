package net.alummahnow.viewer

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import net.alummahnow.core.bridge.auth.AuthBridge
import net.alummahnow.core.bridge.auth.AuthState
import net.alummahnow.core.bridge.auth.DeviceCode
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.model.Rail
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.player.offline.OfflineDownloadQuality
import net.alummahnow.player.offline.OfflineDownloadStore
import net.alummahnow.player.offline.PlaybackResumeStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerAccountSessionTest {
    private class FakeAuth(var token: String?) : AuthBridge {
        override val state: StateFlow<AuthState> = MutableStateFlow(AuthState.SignedOut)
        override val isSignInAvailable = true
        override suspend fun beginPkceSignIn(): String = error("unused")
        override suspend fun beginDeviceSignIn(): DeviceCode = error("unused")
        override suspend fun accessToken(): String? = token
        override suspend fun signOut() = Unit
    }

    private class FakeCatalog(var answer: UserFeatures?) : CatalogRepository {
        val tokens = mutableListOf<String?>()
        override suspend fun homeRails(): List<Rail> = emptyList()
        override suspend fun video(id: String): VideoDetail = error("unused")
        override suspend fun related(video: VideoDetail, limit: Int): List<VideoSummary> = emptyList()
        override suspend fun search(query: String, limit: Int): List<VideoSummary> = emptyList()
        override suspend fun viewerFeatures(bearerToken: String?): UserFeatures? {
            tokens += bearerToken
            return answer
        }
    }

    private val dir: File = Files.createTempDirectory("aun-account").toFile()
    private val store = OfflineDownloadStore(File(dir, "downloads"))
    private val resume = PlaybackResumeStore(File(dir, "resume.json"))
    private val cache = ViewerFeaturesCache(File(dir, "features"))

    private fun session(auth: AuthBridge, catalog: CatalogRepository) = ViewerAccountSession(
        auth = auth,
        catalog = catalog,
        featuresCache = cache,
        downloads = { store },
        resumeStore = { resume },
        scope = CoroutineScope(Dispatchers.Unconfined)
    )

    private val on = UserFeatures(setOf(UserFeatures.LISTEN_MODE, UserFeatures.OFFLINE_DOWNLOADS))

    @Test
    fun signedOutShowsNothingEvenIfTheServerWouldSayOn() = runBlocking {
        val catalog = FakeCatalog(on)
        val s = session(FakeAuth(token = null), catalog)
        s.onAuthState(AuthState.SignedOut)
        assertFalse(s.listenModeEnabled)
        assertNull(s.activeUserId)
        assertFalse(store.offlineDownloadsEnabled)
        assertTrue(catalog.tokens.isEmpty())
    }

    @Test
    fun startingOfflineKeepsTheLastKnownSwitchesSoDownloadsStayPlayable() = runBlocking {
        val online = session(FakeAuth("t1"), FakeCatalog(on))
        online.onAuthState(AuthState.SignedIn("u1", "User"))
        assertTrue(online.listenModeEnabled)
        assertTrue(store.offlineDownloadsEnabled)

        // Next launch, no network: the request fails (null) and must not erase the cached answer.
        val offlineCatalog = FakeCatalog(answer = null)
        val offline = session(FakeAuth("t1"), offlineCatalog)
        offline.onAuthState(AuthState.SignedIn("u1", "User"))
        assertEquals(listOf<String?>("t1"), offlineCatalog.tokens)
        assertTrue(offline.listenModeEnabled)
        assertTrue(store.offlineDownloadsEnabled)
        assertEquals(on, cache.load("u1"))
    }

    @Test
    fun signOutClearsThatAccountsCacheDownloadsAndResumePoint() = runBlocking {
        val s = session(FakeAuth("t1"), FakeCatalog(on))
        s.onAuthState(AuthState.SignedIn("u1", "User"))
        store.saveFromStream(
            userId = "u1",
            videoId = "v1",
            title = "t",
            quality = OfflineDownloadQuality.Q480P,
            input = ByteArrayInputStream(byteArrayOf(1, 2, 3))
        )
        resume.save("u1", "v1", 10L)

        s.onAuthState(AuthState.SignedOut)
        assertNull(s.activeUserId)
        assertFalse(s.listenModeEnabled)
        assertNull(cache.load("u1"))
        assertTrue(store.allDownloads("u1").isEmpty())
        assertNull(resume.load("u1"))
    }

    @Test
    fun switchingAccountsNeverSharesTheCache() = runBlocking {
        val catalog = FakeCatalog(on)
        val s = session(FakeAuth("t1"), catalog)
        s.onAuthState(AuthState.SignedIn("u1", "One"))
        catalog.answer = UserFeatures.NONE
        s.onAuthState(AuthState.SignedIn("u2", "Two"))
        assertEquals("u2", s.activeUserId)
        assertFalse(s.listenModeEnabled)
        assertNull(cache.load("u1"))
    }
}
