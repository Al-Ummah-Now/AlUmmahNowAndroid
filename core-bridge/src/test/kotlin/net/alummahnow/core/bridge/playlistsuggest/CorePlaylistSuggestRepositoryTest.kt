package net.alummahnow.core.bridge.playlistsuggest

import kotlinx.coroutines.test.runTest
import net.alummahnow.core.ApiErrorAction
import net.alummahnow.core.ApiErrorBody
import net.alummahnow.core.ApiErrorLanguage
import net.alummahnow.core.AunException
import net.alummahnow.core.Playlist
import net.alummahnow.core.PlaylistMetadata
import net.alummahnow.core.PlaylistSuggestJob
import net.alummahnow.core.PlaylistSuggestion
import net.alummahnow.core.PlaylistSuggestionStatus
import net.alummahnow.core.PlaylistSuggestionsPage
import net.alummahnow.core.PlaylistSuggestionsQuery
import net.alummahnow.core.SuggestedVideos
import net.alummahnow.core.SuggestedVideosQuery
import net.alummahnow.core.Visibility
import net.alummahnow.core.bridge.CoreError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CorePlaylistSuggestRepositoryTest {

    private class FakeApi : CorePlaylistSuggestApi {
        var lastQuery: PlaylistSuggestionsQuery? = null
        var lastSuggestedQuery: SuggestedVideosQuery? = null
        var lastMetadata: PlaylistMetadata? = null
        var lastCreateIds: List<String> = emptyList()
        val added = mutableListOf<String>()
        var failWith: AunException? = null

        private fun maybeFail() {
            failWith?.let { throw it }
        }

        override suspend fun playlistSuggestions(query: PlaylistSuggestionsQuery): PlaylistSuggestionsPage {
            maybeFail()
            lastQuery = query
            return PlaylistSuggestionsPage(items = emptyList(), nextCursor = null, lastScannedAt = null, activeJob = null)
        }
        override suspend fun playlistSuggestion(id: String, channelId: String): PlaylistSuggestion = error("unused")
        override suspend fun playlistSuggestionDismiss(id: String, channelId: String, revision: String, key: String) = maybeFail()
        override suspend fun playlistSuggestionRestore(id: String, channelId: String, key: String) = maybeFail()
        override suspend fun playlistSuggestionAccept(id: String, channelId: String, playlistId: String, key: String) = maybeFail()
        override suspend fun playlistSuggestScan(channelId: String, key: String): PlaylistSuggestJob = error("unused")
        override suspend fun playlistSuggestPollJob(job: PlaylistSuggestJob, channelId: String): PlaylistSuggestJob = error("unused")
        override suspend fun suggestedVideos(query: SuggestedVideosQuery): SuggestedVideos {
            lastSuggestedQuery = query
            return SuggestedVideos(items = emptyList())
        }
        override suspend fun playlistCreateWithVideos(channelId: String, metadata: PlaylistMetadata, videoIds: List<String>): Playlist {
            lastMetadata = metadata
            lastCreateIds = videoIds
            return playlist("pl-new", metadata.title ?: "")
        }
        override suspend fun playlistFetch(id: String, channelId: String): Playlist = playlist(id, "Weekend", listOf("v1", "v2"))
        override suspend fun playlistAddVideo(id: String, videoId: String, channelId: String) {
            added += "$id:$videoId"
        }
    }

    private val fake = FakeApi()
    private val repo = CorePlaylistSuggestRepository(CorePlaylistSuggestApiProvider { fake })

    @Test
    fun listSendsTheStatusAndClampsTheLimit() = runTest {
        repo.list("c1", SuggestionStatus.DISMISSED, cursor = "next", limit = 500)
        val q = fake.lastQuery!!
        assertEquals("c1", q.channelId)
        assertEquals(PlaylistSuggestionStatus.DISMISSED, q.status)
        assertEquals("next", q.cursor)
        assertEquals(50u, q.limit)
    }

    @Test
    fun suggestedVideosCapsTheSeedAndLimit() = runTest {
        val seed = (1..80).map { "v$it" }
        repo.suggestedVideos("c1", playlistId = null, seed = seed, limit = 100)
        val q = fake.lastSuggestedQuery!!
        assertEquals(PlaylistSuggestRepository.MAX_SEED, q.seed.size)
        assertEquals(24u, q.limit)
    }

    @Test
    fun createSendsBothNamesAndFallsBackToArabicForTheTitle() = runTest {
        val created = repo.createPlaylist("c1", titleEn = "  ", titleAr = " فقه الطهارة ", SuggestVisibility.UNLISTED, listOf("a", "b"))
        val meta = fake.lastMetadata!!
        assertEquals("فقه الطهارة", meta.title)
        assertEquals(mapOf("ar" to "فقه الطهارة"), meta.titleLocalized)
        assertEquals(Visibility.UNLISTED, meta.visibility)
        assertEquals(listOf("a", "b"), fake.lastCreateIds)
        assertEquals("pl-new", created.id)

        repo.createPlaylist("c1", titleEn = "Fiqh", titleAr = null, SuggestVisibility.PUBLIC, listOf("a"))
        assertEquals("Fiqh", fake.lastMetadata!!.title)
        assertEquals(mapOf("en" to "Fiqh"), fake.lastMetadata!!.titleLocalized)
        assertNull(fake.lastMetadata!!.descriptionLocalized)
    }

    @Test
    fun playlistVideosAndAddGoThroughTheCore() = runTest {
        assertEquals(listOf("v1", "v2"), repo.playlistVideoIds("pl", "c1"))
        repo.addToPlaylist("pl", "c1", listOf("v3", "v4"))
        assertEquals(listOf("pl:v3", "pl:v4"), fake.added)
    }

    @Test
    fun apiErrorsMapToTheirCodes() = runTest {
        fake.failWith = apiError(409u, "stale_revision")
        try {
            repo.dismiss("s1", "c1", "r1", "k1")
            fail("expected an error")
        } catch (e: PlaylistSuggestException) {
            assertEquals(PlaylistSuggestErrorCode.STALE_REVISION, e.code)
            assertEquals(409, e.httpStatus)
        }
        assertEquals(
            PlaylistSuggestErrorCode.FEATURE_OFF,
            (mapPlaylistSuggestError(apiError(404u, "feature_off")) as PlaylistSuggestException).code
        )
        assertEquals(PlaylistSuggestErrorCode.UNKNOWN, (mapPlaylistSuggestError(apiError(500u, "boom")) as PlaylistSuggestException).code)
        assertTrue(mapPlaylistSuggestError(AunException.Offline()) is CoreError.Network)
        assertTrue(mapPlaylistSuggestError(AunException.Network("timeout")) is CoreError.Network)
    }

    private fun apiError(status: UShort, code: String) = AunException.Api(
        status = status,
        body = ApiErrorBody(
            success = false,
            code = code,
            message = "raw server message never surfaced",
            lang = ApiErrorLanguage.EN,
            action = ApiErrorAction.RETRY,
            retryAfter = null,
            feature = null,
            reference = null,
            errorJson = null,
            jobId = null
        )
    )
}

private fun playlist(id: String, title: String, videos: List<String> = emptyList()) = Playlist(
    id = id,
    title = title,
    description = null,
    titleLocalized = null,
    descriptionLocalized = null,
    thumbnailUrl = null,
    userId = "u1",
    channelId = "c1",
    videos = videos,
    visibility = Visibility.PUBLIC,
    isUnlisted = false
)
