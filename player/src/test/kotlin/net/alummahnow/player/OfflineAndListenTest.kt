package net.alummahnow.player

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.util.Locale
import kotlinx.coroutines.runBlocking
import net.alummahnow.core.bridge.catalog.AudioStream
import net.alummahnow.core.bridge.catalog.AudioStreamRefusedException
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.downloads.AvailabilitySyncDecision
import net.alummahnow.core.bridge.downloads.DownloadRevocation
import net.alummahnow.core.bridge.downloads.DownloadRevocationsPage
import net.alummahnow.core.bridge.downloads.DownloadsApi
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.core.bridge.model.Rail
import net.alummahnow.core.bridge.model.RailKind
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.player.offline.DownloadSyncRunner
import net.alummahnow.player.offline.NetworkTransferAllowance
import net.alummahnow.player.offline.OfflineDownloadPolicy
import net.alummahnow.player.offline.OfflineDownloadQuality
import net.alummahnow.player.offline.OfflineDownloadSettings
import net.alummahnow.player.offline.OfflineDownloadStore
import net.alummahnow.player.offline.PlaybackResumeStore
import net.alummahnow.player.offline.StorageBudgetExceededException
import net.alummahnow.player.offline.TruncatedDownloadException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
@androidx.media3.common.util.UnstableApi
class OfflineAndListenTest {
    private val recitation = VideoSummary(
        id = "v-quran-1",
        title = LocalizedText("Surah Al-Kahf Recitation", mapOf("ar" to "تلاوة سورة الكهف")),
        thumbnailUrl = null,
        durationSeconds = 1800,
        views = 1200,
        channelId = "ch-1",
        channelName = "Al-Huda",
        publishedAt = "2026-11-23T00:00:00Z",
        category = "Quran"
    )
    private val lecture = VideoSummary(
        id = "v-lecture-2",
        title = LocalizedText("Seerah Lesson 1"),
        thumbnailUrl = null,
        durationSeconds = 2400,
        views = 500,
        channelId = "ch-2",
        channelName = "Seerah Series",
        publishedAt = "2026-11-23T00:00:00Z",
        category = "Lectures"
    )

    private class FakeCatalog(
        var rails: List<Rail>,
        var audio: AudioStream,
        private val byId: Map<String, VideoSummary>
    ) : CatalogRepository {
        val audioTokens = mutableListOf<String?>()
        var videoCalls = 0

        override suspend fun homeRails(): List<Rail> = rails

        override suspend fun video(id: String): VideoDetail {
            videoCalls += 1
            return VideoDetail(
                summary = byId.getValue(id),
                description = LocalizedText("desc"),
                playUrl = "https://cdn.example/$id/master.m3u8",
                availableResolutions = listOf("480p"),
                chapters = emptyList(),
                subtitles = emptyList(),
                likes = 0,
                tags = emptyList(),
                isLive = false,
                isReady = true
            )
        }

        override suspend fun audioStream(videoId: String, bearerToken: String?): AudioStream {
            audioTokens += bearerToken
            return audio
        }

        override suspend fun related(video: VideoDetail, limit: Int): List<VideoSummary> = emptyList()
        override suspend fun search(query: String, limit: Int): List<VideoSummary> =
            byId.values.filter { it.title.fallback.contains(query, ignoreCase = true) }
    }

    private fun catalog(
        rails: List<Rail> = listOf(Rail(RailKind.RECENT, listOf(lecture, recitation))),
        audio: AudioStream = AudioStream.Available("https://media.alummahnow.net/pub/v/rev1/a/orig/index.m3u8", "orig")
    ) = FakeCatalog(rails, audio, mapOf(recitation.id to recitation, lecture.id to lecture))

    private fun newStore(dir: File = Files.createTempDirectory("aun-dl").toFile()) =
        OfflineDownloadStore(rootDir = dir, offlineDownloadsEnabled = true, wallClockMs = { 1_000L })

    private fun save(
        store: OfflineDownloadStore,
        userId: String,
        videoId: String,
        bytes: ByteArray,
        expectedBytes: Long = bytes.size.toLong(),
        thumbnail: File? = null
    ) = store.saveFromStream(
        userId = userId,
        videoId = videoId,
        title = "Title $videoId",
        thumbnail = thumbnail,
        quality = OfflineDownloadQuality.Q480P,
        expectedBytes = expectedBytes,
        input = ByteArrayInputStream(bytes)
    )

    @Test
    fun storeIsolatesAccountsWithCollisionFreeNamesAndPlaysLocalFiles() {
        val store = newStore()
        // These pairs sanitised to the same name before; hashed names keep them apart.
        val a = save(store, "a_b", "c", "first".toByteArray())
        val b = save(store, "a", "b_c", "second".toByteArray())
        assertNotEquals(a.fileName, b.fileName)
        assertTrue(a.fileName.endsWith(".mp4"))
        assertArrayEquals("first".toByteArray(), store.playableFile("a_b", "c")!!.readBytes())
        assertArrayEquals("second".toByteArray(), store.playableFile("a", "b_c")!!.readBytes())
        assertTrue(store.playableDownloads("someone-else").isEmpty())

        store.offlineDownloadsEnabled = false
        assertNull(store.playableFile("a_b", "c"))
        assertTrue(store.playableDownloads("a_b").isEmpty())
    }

    @Test
    fun artworkMustBeALocalStoreFileAndIsDeletedWithTheMedia() {
        val store = newStore()
        assertThrows(IllegalArgumentException::class.java) {
            save(store, "u1", "v1", "x".toByteArray(), thumbnail = File("/sdcard/elsewhere.jpg"))
        }
        val thumb = store.thumbnailFileFor("u1", "v1").apply { writeText("jpeg") }
        val rec = save(store, "u1", "v1", "media".toByteArray(), thumbnail = thumb)
        assertEquals(thumb.name, rec.thumbnailFileName)
        val media = store.playableFile("u1", "v1")!!
        assertTrue(store.remove("u1", "v1"))
        assertFalse(media.exists())
        assertFalse(thumb.exists())
    }

    @Test
    fun overBudgetRedownloadKeepsTheSavedCopyAndNothingIsEvicted() {
        val store = newStore()
        store.updateSettings(OfflineDownloadSettings(maxStorageBytes = 500L))
        save(store, "u1", "keep", ByteArray(300) { 1 })
        save(store, "u1", "v2", ByteArray(100) { 2 })
        // Re-downloading v2 at a size that does not fit (expected size unknown up front) must not destroy it.
        assertThrows(StorageBudgetExceededException::class.java) {
            save(store, "u1", "v2", ByteArray(250) { 3 }, expectedBytes = 0L)
        }
        assertArrayEquals(ByteArray(100) { 2 }, store.playableFile("u1", "v2")!!.readBytes())
        assertNotNull(store.findPlayableByVideoId("u1", "keep"))
        // A new download that does not fit is refused up front; the existing ones stay.
        assertThrows(StorageBudgetExceededException::class.java) {
            save(store, "u1", "v3", ByteArray(200) { 4 })
        }
        assertEquals(2, store.playableDownloads("u1").size)
    }

    @Test
    fun truncatedTransferIsNeverMarkedReady() {
        val store = newStore()
        assertThrows(TruncatedDownloadException::class.java) {
            save(store, "u1", "v1", ByteArray(10), expectedBytes = 64L)
        }
        assertNull(store.findPlayableByVideoId("u1", "v1"))
        assertTrue(store.allDownloads().isEmpty())
    }

    @Test
    fun syncAndRevocationsDeleteMediaAndArtworkAndFailedDeletesAreRetried() {
        val dir = Files.createTempDirectory("aun-dl-sync").toFile()
        val store = newStore(dir)
        save(store, "u1", "v-priv", "abc".toByteArray())
        save(store, "u2", "v-priv", "def".toByteArray())
        save(store, "u1", "v-ok", "ghi".toByteArray())
        val u2File = store.playableFile("u2", "v-priv")!!

        // Sync answers are per account: u2's copy is untouched by u1's sync.
        val deleted = store.applyAvailabilitySync(
            "u1",
            listOf(AvailabilitySyncDecision("v-priv", available = false, reason = "unavailable"), AvailabilitySyncDecision("v-ok", true))
        )
        assertEquals(1, deleted)
        assertTrue(u2File.exists())

        // A revocation removes the video for every account on the device.
        assertEquals(1, store.applyRevocations(listOf("v-priv")))
        assertFalse(u2File.exists())

        // A delete that fails is remembered and retried (a non-empty directory cannot be deleted).
        val thumb = store.thumbnailFileFor("u1", "v-stuck")
        thumb.mkdirs()
        val blocker = File(thumb, "blocker").apply { writeText("x") }
        save(store, "u1", "v-stuck", "jkl".toByteArray(), thumbnail = thumb)
        store.remove("u1", "v-stuck")
        assertTrue(thumb.exists())
        blocker.delete()
        val reopened = newStore(dir)
        assertFalse(thumb.exists())
        assertEquals(listOf("v-ok"), reopened.allDownloads("u1").map { it.videoId })
    }

    @Test
    fun corruptManifestDoesNotOrphanFiles() {
        val dir = Files.createTempDirectory("aun-dl-corrupt").toFile()
        val store = newStore(dir)
        val media = store.run {
            save(this, "u1", "v1", "abc".toByteArray())
            playableFile("u1", "v1")!!
        }
        File(dir, "manifest.json").writeText("{ not json")
        val reopened = newStore(dir)
        assertTrue(reopened.allDownloads().isEmpty())
        assertFalse(media.exists())
        assertTrue(File(dir, "manifest.corrupt.json").exists())
    }

    @Test
    fun carTreeShowsOnlyRealContentAndPlaysOfflineWithoutNetwork() = runBlocking {
        val store = newStore()
        save(store, "u1", "v-offline", "offline".toByteArray())
        val fake = catalog()
        val tree = CarBrowseTree(
            catalog = fake,
            downloadStore = { store },
            activeUserId = { "u1" },
            accessToken = { "token-u1" },
            rootTitle = "Al Ummah Now",
            tabTitle = { it.name }
        )
        // No Continue Watching rail for this account: no Continue tab and no stand-in rail.
        val tabs = tree.children(CarBrowseTree.ROOT_ID, Locale.ENGLISH).map { it.mediaId }
        assertEquals(listOf(CarTab.DOWNLOADS.id, CarTab.RECITATION.id), tabs)
        assertEquals(listOf("v-quran-1"), tree.children(CarTab.RECITATION.id, Locale.ENGLISH).map { it.mediaId })

        fake.rails = emptyList()
        assertEquals(listOf(CarTab.DOWNLOADS.id), tree.children(CarBrowseTree.ROOT_ID, Locale.ENGLISH).map { it.mediaId })

        val offline = tree.resolvePlayable("v-offline", Locale.ENGLISH)
        assertEquals("file", offline.localConfiguration?.uri?.scheme)
        assertTrue(MediaItems.isAudioOnly(offline))
        assertEquals(0, fake.videoCalls)
        assertTrue(fake.audioTokens.isEmpty())
    }

    @Test
    fun carAudioUsesTheSignedInTokenAndARefusalStopsPlayback() = runBlocking {
        val fake = catalog()
        val tree = CarBrowseTree(
            catalog = fake,
            downloadStore = { null },
            activeUserId = { "u1" },
            accessToken = { "token-u1" },
            rootTitle = "Al Ummah Now",
            tabTitle = { it.name }
        )
        val item = tree.resolvePlayable("v-quran-1", Locale.ENGLISH)
        assertEquals("https://media.alummahnow.net/pub/v/rev1/a/orig/index.m3u8", item.localConfiguration?.uri.toString())
        assertTrue(MediaItems.isAudioOnly(item))
        assertEquals(listOf<String?>("token-u1"), fake.audioTokens)

        for (refusal in listOf(
            AudioStream.Refused(401, "unauthorized"),
            AudioStream.Refused(403, "kids_mode_restricted"),
            AudioStream.Refused(404, "feature_off")
        )) {
            fake.audio = refusal
            val error = runCatching { tree.resolvePlayable("v-quran-1", Locale.ENGLISH) }.exceptionOrNull()
            assertTrue(error is AudioStreamRefusedException)
            assertEquals(refusal, (error as AudioStreamRefusedException).refusal)
        }
    }

    @Test
    fun onlyVerifiedCarHostsReachTheCarTree() {
        assertTrue(isVerifiedCarController("com.google.android.projection.gearhead", packageNameVerified = true))
        assertFalse(isVerifiedCarController("com.google.android.projection.gearhead", packageNameVerified = false))
        assertFalse(isVerifiedCarController("com.example.snoop", packageNameVerified = true))
    }

    @Test
    fun syncRunnerPullsRevocationsFromTheCursorThenSyncsTheAccountInBatches() = runBlocking {
        val store = newStore()
        repeat(55) { save(store, "u1", "v$it", byteArrayOf(1)) }
        save(store, "u2", "v-revoked", byteArrayOf(1))
        val sinceSeen = mutableListOf<Long>()
        val batches = mutableListOf<Int>()
        val api = object : DownloadsApi {
            override suspend fun sync(videoIds: List<String>, bearerToken: String): List<AvailabilitySyncDecision> {
                batches += videoIds.size
                return videoIds.map { AvailabilitySyncDecision(it, available = it != "v3") }
            }

            override suspend fun revocations(since: Long, bearerToken: String): DownloadRevocationsPage {
                sinceSeen += since
                return if (since == 0L) {
                    DownloadRevocationsPage(listOf(DownloadRevocation(7, "v-revoked")), nextCursor = 7, hasMore = true)
                } else {
                    DownloadRevocationsPage(emptyList(), nextCursor = since, hasMore = false)
                }
            }
        }
        val runner = DownloadSyncRunner(store, api, accessToken = { "t" }, activeUserId = { "u1" })
        assertEquals(2, runner.syncAvailability())
        assertEquals(listOf(0L, 7L), sinceSeen)
        assertEquals(7L, store.revocationsCursor)
        assertEquals(listOf(50, 5), batches)
        assertNull(store.findPlayableByVideoId("u1", "v3"))
        assertTrue(store.allDownloads("u2").isEmpty())

        // Signed out: nothing is called and nothing is deleted.
        val signedOut = DownloadSyncRunner(store, api, accessToken = { null }, activeUserId = { null })
        assertEquals(0, signedOut.syncAvailability())
    }

    @Test
    fun resumePointIsPerAccountAndPolicyBlocksMeteredDownloads() {
        val resume = PlaybackResumeStore(File(Files.createTempDirectory("aun-resume").toFile(), "resume.json"))
        resume.save("u1", "v-quran-1", 123_456L)
        assertEquals(123_456L, resume.load("u1")?.positionMs)
        assertNull(resume.load("u2"))
        assertEquals(
            NetworkTransferAllowance.BLOCKED_WIFI_ONLY,
            OfflineDownloadPolicy.canDownload(true, OfflineDownloadSettings(wifiOnly = true), true, false)
        )
    }
}
