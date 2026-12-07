package net.alummahnow.player.offline

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.downloads.AvailabilitySyncDecision
import net.alummahnow.core.bridge.downloads.DownloadsApi
import net.alummahnow.core.bridge.downloads.DownloadsNotSignedInException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Progressive MP4 rungs the server can hand out (E14-D5: video downloads only, no audio files). */
enum class OfflineDownloadQuality(val wireName: String) {
    Q360P("360p"),
    Q480P("480p"),
    Q720P("720p"),
    Q1080P("1080p");

    companion object {
        fun fromWire(value: String): OfflineDownloadQuality? = entries.firstOrNull { it.wireName == value }
    }
}

/**
 * Plain progressive offline download metadata (E14-D1: no encryption, no licenses).
 * Never holds a URL: artwork is a local file under the store ([thumbnailFileName]).
 */
data class OfflineDownloadRecord(
    val userId: String,
    val videoId: String,
    val title: String,
    val titleAr: String? = null,
    val channelName: String? = null,
    val thumbnailFileName: String? = null,
    val durationSeconds: Long? = null,
    val quality: OfflineDownloadQuality,
    val fileName: String,
    val bytes: Long,
    val downloadedAtMs: Long,
    val lastAccessedAtMs: Long
)

data class OfflineDownloadSettings(
    val wifiOnly: Boolean = true,
    val maxStorageBytes: Long = DEFAULT_MAX_STORAGE_BYTES,
    val defaultQuality: OfflineDownloadQuality = OfflineDownloadQuality.Q480P
) {
    companion object {
        const val DEFAULT_MAX_STORAGE_BYTES: Long = 2L * 1024L * 1024L * 1024L
    }
}

/** The new copy does not fit the user's budget. Nothing already saved is touched. */
class StorageBudgetExceededException(
    val usedBytes: Long,
    val incomingBytes: Long,
    val maxStorageBytes: Long
) : IOException("storage_budget_exceeded: used=$usedBytes incoming=$incomingBytes cap=$maxStorageBytes")

/** The transfer ended before [expectedBytes] arrived; the partial file is discarded and never marked ready. */
class TruncatedDownloadException(val expectedBytes: Long, val receivedBytes: Long) :
    IOException("download_truncated: expected=$expectedBytes received=$receivedBytes")

enum class NetworkTransferAllowance { ALLOWED, BLOCKED_FEATURE_OFF, BLOCKED_WIFI_ONLY, BLOCKED_OFFLINE }

object OfflineDownloadPolicy {
    fun canDownload(
        featureEnabled: Boolean,
        settings: OfflineDownloadSettings,
        isConnected: Boolean,
        isUnmeteredWifi: Boolean
    ): NetworkTransferAllowance = when {
        !featureEnabled -> NetworkTransferAllowance.BLOCKED_FEATURE_OFF
        !isConnected -> NetworkTransferAllowance.BLOCKED_OFFLINE
        settings.wifiOnly && !isUnmeteredWifi -> NetworkTransferAllowance.BLOCKED_WIFI_ONLY
        else -> NetworkTransferAllowance.ALLOWED
    }
}

/**
 * Device-local plain offline download store (E14-S8b, E14-D1/D5/D8):
 * - Progressive `.mp4` files live under `noBackupFilesDir/aun_downloads/media` (excluded from Auto Backup)
 *   and play directly with Media3 via `file://`. Artwork lives under `thumbs/`, never as a URL.
 * - Records are keyed by `(userId, videoId)`; file names are a hash of that pair, so they never collide.
 * - The transfer runs outside the lock; only the short commit holds it, so browsing never waits on a download.
 * - A new copy that would exceed the budget is refused before it replaces anything. Nothing is ever
 *   evicted silently, and a short transfer is never marked ready.
 * - Takedowns (sync, revocations, sign-out) delete media and artwork; a failed delete is remembered and retried.
 */
class OfflineDownloadStore(
    private val rootDir: File,
    @Volatile var offlineDownloadsEnabled: Boolean = false,
    private val wallClockMs: () -> Long = System::currentTimeMillis
) {
    private val manifestFile = File(rootDir, "manifest.json")
    private val mediaDir = File(rootDir, "media")
    private val thumbsDir = File(rootDir, "thumbs")
    private val records = mutableMapOf<String, OfflineDownloadRecord>()
    private val pendingDeletes = linkedSetOf<String>()

    var settings: OfflineDownloadSettings = OfflineDownloadSettings()
        private set

    private var cursor: Long = 0L

    /** Last processed `seq` of the revocations feed (E14-D8). */
    val revocationsCursor: Long
        @Synchronized get() = cursor

    /** Moves the revocations cursor forward (never back) and saves it. */
    @Synchronized
    fun advanceRevocationsCursor(value: Long) {
        if (value > cursor) {
            cursor = value
            persistManifestLocked()
        }
    }

    init {
        mediaDir.mkdirs()
        thumbsDir.mkdirs()
        synchronized(this) {
            loadManifestLocked()
            sweepOrphansLocked()
            retryPendingDeletesLocked()
        }
    }

    private fun recordKey(userId: String, videoId: String): String = "$userId\u001F$videoId"

    private fun baseName(userId: String, videoId: String): String = sha256Hex(recordKey(userId, videoId)).take(HASH_CHARS)

    @Synchronized
    fun updateSettings(newSettings: OfflineDownloadSettings) {
        settings = newSettings
        persistManifestLocked()
    }

    /** Where to save artwork for a download before calling [saveFromStream]. */
    fun thumbnailFileFor(userId: String, videoId: String): File = File(thumbsDir, "${baseName(userId, videoId)}.img")

    /**
     * Streams [input] to disk and records it. The copy happens without holding the store lock; the
     * budget and size checks run before the new file replaces an existing copy.
     */
    fun saveFromStream(
        userId: String,
        videoId: String,
        title: String,
        titleAr: String? = null,
        channelName: String? = null,
        thumbnail: File? = null,
        durationSeconds: Long? = null,
        quality: OfflineDownloadQuality,
        expectedBytes: Long = 0L,
        input: InputStream
    ): OfflineDownloadRecord {
        check(offlineDownloadsEnabled) { "offline_downloads_feature_off" }
        val thumbName = thumbnail?.let { requireInside(it, thumbsDir) }
        val base = baseName(userId, videoId)
        val key = recordKey(userId, videoId)

        synchronized(this) {
            val used = usedBytesExcludingLocked(key)
            checkBudget(used, expectedBytes)
        }

        val part = File(mediaDir, "$base.${System.nanoTime()}.part")
        val written = transfer(part, input, expectedBytes)

        synchronized(this) {
            val fileName = "$base.mp4"
            commitLocked(part, File(mediaDir, fileName), usedBytesExcludingLocked(key), written)
            pendingDeletes.remove(fileName)
            val existing = records[key]
            if (existing != null && existing.thumbnailFileName != null && existing.thumbnailFileName != thumbName) {
                deleteOrRemember(File(thumbsDir, existing.thumbnailFileName))
            }
            val now = wallClockMs()
            val record = OfflineDownloadRecord(
                userId = userId,
                videoId = videoId,
                title = title,
                titleAr = titleAr,
                channelName = channelName,
                thumbnailFileName = thumbName,
                durationSeconds = durationSeconds,
                quality = quality,
                fileName = fileName,
                bytes = written,
                downloadedAtMs = now,
                lastAccessedAtMs = now
            )
            records[key] = record
            persistManifestLocked()
            return record
        }
    }

    /** The plain local media file for direct Media3 `file://` playback. */
    @Synchronized
    fun playableFile(userId: String, videoId: String): File? {
        if (!offlineDownloadsEnabled) return null
        val key = recordKey(userId, videoId)
        val record = records[key] ?: return null
        val file = File(mediaDir, record.fileName).takeIf { it.isFile } ?: return null
        records[key] = record.copy(lastAccessedAtMs = wallClockMs())
        persistManifestLocked()
        return file
    }

    @Synchronized
    fun thumbnailFile(record: OfflineDownloadRecord): File? =
        record.thumbnailFileName?.let { File(thumbsDir, it) }?.takeIf { it.isFile }

    @Synchronized
    fun playableDownloads(userId: String): List<OfflineDownloadRecord> {
        if (!offlineDownloadsEnabled) return emptyList()
        return records.values
            .filter { it.userId == userId && File(mediaDir, it.fileName).isFile }
            .sortedByDescending { it.downloadedAtMs }
    }

    @Synchronized
    fun allDownloads(userId: String? = null): List<OfflineDownloadRecord> =
        records.values
            .filter { userId == null || it.userId == userId }
            .sortedByDescending { it.downloadedAtMs }

    @Synchronized
    fun findPlayableByVideoId(userId: String, videoId: String): OfflineDownloadRecord? {
        if (!offlineDownloadsEnabled) return null
        val rec = records[recordKey(userId, videoId)] ?: return null
        return rec.takeIf { File(mediaDir, it.fileName).isFile }
    }

    @Synchronized
    fun totalUsedBytes(): Long = records.values.sumOf { it.bytes }

    @Synchronized
    fun remove(userId: String, videoId: String): Boolean {
        val removed = records.remove(recordKey(userId, videoId)) ?: return false
        deleteRecordFilesLocked(removed)
        persistManifestLocked()
        return true
    }

    /**
     * Applies `POST /api/v1/downloads/sync` answers for [userId]: every `available: false` copy is
     * deleted with its artwork (video deleted, made private, or the creator turned downloads off).
     */
    @Synchronized
    fun applyAvailabilitySync(userId: String, decisions: List<AvailabilitySyncDecision>): Int {
        val unavailable = decisions.filter { !it.available }.map { it.videoId }.toSet()
        return removeWhereLocked { it.userId == userId && it.videoId in unavailable }
    }

    /** Applies the urgent revocations feed (E14-D8): removes the videos for every account on the device. */
    @Synchronized
    fun applyRevocations(videoIds: Collection<String>): Int {
        val revoked = videoIds.toSet()
        return removeWhereLocked { it.videoId in revoked }
    }

    /** Called on sign-out for one account: removes that user's local downloads and artwork. */
    @Synchronized
    fun clearForUser(userId: String): Int = removeWhereLocked { it.userId == userId }

    /** Called on full device reset: removes every local download. */
    @Synchronized
    fun wipeAll() {
        removeWhereLocked { true }
        sweepOrphansLocked()
    }

    private fun removeWhereLocked(predicate: (OfflineDownloadRecord) -> Boolean): Int {
        val keys = records.filterValues(predicate).keys.toList()
        for (k in keys) {
            records.remove(k)?.let(::deleteRecordFilesLocked)
        }
        retryPendingDeletesLocked()
        if (keys.isNotEmpty()) persistManifestLocked()
        return keys.size
    }

    /** Streams to [part]; a failed or short transfer leaves nothing behind. Returns the bytes written. */
    private fun transfer(part: File, input: InputStream, expectedBytes: Long): Long {
        val written = try {
            copyTo(part, input)
        } catch (e: IOException) {
            deleteQuietly(part)
            throw e
        }
        if (expectedBytes > 0L && written != expectedBytes) {
            deleteQuietly(part)
            throw TruncatedDownloadException(expectedBytes, written)
        }
        return written
    }

    /** Budget check on the real size, then the rename: an existing copy is replaced only if the new one fits. */
    private fun commitLocked(part: File, dest: File, usedBytes: Long, written: Long) {
        val fits = runCatching { checkBudget(usedBytes, written) }
        if (fits.isFailure || !part.renameTo(dest)) {
            deleteQuietly(part)
            throw fits.exceptionOrNull() ?: IOException("download_commit_failed")
        }
    }

    private fun usedBytesExcludingLocked(key: String): Long =
        records.filterKeys { it != key }.values.sumOf { it.bytes }

    private fun checkBudget(usedBytes: Long, incomingBytes: Long) {
        val cap = settings.maxStorageBytes
        if (cap > 0L && incomingBytes > 0L && usedBytes + incomingBytes > cap) {
            throw StorageBudgetExceededException(usedBytes, incomingBytes, cap)
        }
    }

    private fun deleteRecordFilesLocked(rec: OfflineDownloadRecord) {
        deleteOrRemember(File(mediaDir, rec.fileName))
        rec.thumbnailFileName?.let { deleteOrRemember(File(thumbsDir, it)) }
    }

    private fun deleteOrRemember(file: File) {
        if (file.exists() && !file.delete()) {
            AunLog.w("downloads", "delete failed, will retry")
            pendingDeletes += relativeName(file)
        }
    }

    private fun retryPendingDeletesLocked() {
        if (pendingDeletes.isEmpty()) return
        val before = pendingDeletes.size
        pendingDeletes.removeAll { name ->
            val f = File(rootDir, name)
            !f.exists() || f.delete()
        }
        if (pendingDeletes.size != before) persistManifestLocked()
    }

    /** Deletes leftover transfers and files no record points at (e.g. after a corrupt manifest). */
    private fun sweepOrphansLocked() {
        val keptMedia = records.values.map { it.fileName }.toSet()
        val keptThumbs = records.values.mapNotNull { it.thumbnailFileName }.toSet()
        mediaDir.listFiles()?.filter { it.name !in keptMedia }?.forEach(::deleteOrRemember)
        thumbsDir.listFiles()?.filter { it.name !in keptThumbs }?.forEach(::deleteOrRemember)
    }

    private fun relativeName(file: File): String = file.relativeTo(rootDir).path

    private fun requireInside(file: File, dir: File): String {
        val canonical = file.canonicalFile
        require(canonical.parentFile == dir.canonicalFile) { "thumbnail_must_be_local_store_file" }
        return canonical.name
    }

    private fun copyTo(dest: File, input: InputStream): Long {
        var total = 0L
        FileOutputStream(dest).use { out ->
            val buf = ByteArray(COPY_BUFFER_BYTES)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (n > 0) {
                    out.write(buf, 0, n)
                    total += n
                }
            }
            out.fd.sync()
        }
        return total
    }

    private fun loadManifestLocked() {
        if (!manifestFile.exists()) return
        val root = try {
            JSONObject(manifestFile.readText())
        } catch (e: JSONException) {
            // Unreadable: keep it aside for diagnosis; the orphan sweep then removes files nothing points at.
            AunLog.w("downloads", "manifest unreadable", "error" to e.message)
            manifestFile.renameTo(File(rootDir, "manifest.corrupt.json"))
            return
        } catch (e: IOException) {
            AunLog.w("downloads", "manifest unreadable", "error" to e.message)
            return
        }
        cursor = root.optLong("revocationsCursor", 0L)
        root.optJSONObject("settings")?.let { s ->
            settings = OfflineDownloadSettings(
                wifiOnly = s.optBoolean("wifiOnly", true),
                maxStorageBytes = s.optLong("maxStorageBytes", OfflineDownloadSettings.DEFAULT_MAX_STORAGE_BYTES),
                defaultQuality = OfflineDownloadQuality.fromWire(s.optString("defaultQuality")) ?: OfflineDownloadQuality.Q480P
            )
        }
        root.optJSONArray("pendingDeletes")?.let { arr ->
            for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotEmpty() }?.let(pendingDeletes::add)
        }
        val arr = root.optJSONArray("items") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val rec = arr.optJSONObject(i)?.let(::parseRecord) ?: continue
            if (File(mediaDir, rec.fileName).isFile) records[recordKey(rec.userId, rec.videoId)] = rec
        }
    }

    private fun parseRecord(o: JSONObject): OfflineDownloadRecord? = try {
        OfflineDownloadRecord(
            userId = o.getString("userId"),
            videoId = o.getString("videoId"),
            title = o.getString("title"),
            titleAr = o.optString("titleAr").takeIf { it.isNotEmpty() },
            channelName = o.optString("channelName").takeIf { it.isNotEmpty() },
            thumbnailFileName = o.optString("thumbnailFileName").takeIf { it.isNotEmpty() },
            durationSeconds = if (o.has("durationSeconds")) o.getLong("durationSeconds") else null,
            quality = OfflineDownloadQuality.fromWire(o.getString("quality")) ?: return null,
            fileName = o.getString("fileName"),
            bytes = o.getLong("bytes"),
            downloadedAtMs = o.getLong("downloadedAtMs"),
            lastAccessedAtMs = o.getLong("lastAccessedAtMs")
        )
    } catch (_: JSONException) {
        null
    }

    private fun persistManifestLocked() {
        val arr = JSONArray()
        for (rec in records.values) {
            arr.put(
                JSONObject().apply {
                    put("userId", rec.userId)
                    put("videoId", rec.videoId)
                    put("title", rec.title)
                    rec.titleAr?.let { put("titleAr", it) }
                    rec.channelName?.let { put("channelName", it) }
                    rec.thumbnailFileName?.let { put("thumbnailFileName", it) }
                    rec.durationSeconds?.let { put("durationSeconds", it) }
                    put("quality", rec.quality.wireName)
                    put("fileName", rec.fileName)
                    put("bytes", rec.bytes)
                    put("downloadedAtMs", rec.downloadedAtMs)
                    put("lastAccessedAtMs", rec.lastAccessedAtMs)
                }
            )
        }
        val payload = JSONObject()
            .put("version", MANIFEST_VERSION)
            .put("revocationsCursor", cursor)
            .put(
                "settings",
                JSONObject()
                    .put("wifiOnly", settings.wifiOnly)
                    .put("maxStorageBytes", settings.maxStorageBytes)
                    .put("defaultQuality", settings.defaultQuality.wireName)
            )
            .put("pendingDeletes", JSONArray(pendingDeletes.toList()))
            .put("items", arr)
        writeFileAtomic(manifestFile, payload.toString())
    }

    companion object {
        private const val COPY_BUFFER_BYTES = 64 * 1024
        private const val HASH_CHARS = 40
        private const val MANIFEST_VERSION = 4

        fun createDefault(context: Context, offlineDownloadsEnabled: Boolean = false): OfflineDownloadStore =
            OfflineDownloadStore(
                rootDir = File(context.noBackupFilesDir, "aun_downloads"),
                offlineDownloadsEnabled = offlineDownloadsEnabled
            )

        private fun deleteQuietly(file: File) {
            if (file.exists() && !file.delete()) AunLog.w("downloads", "could not delete partial file")
        }
    }
}

private const val HEX_DIGITS = "0123456789abcdef"
private const val NIBBLE_SHIFT = 4
private const val NIBBLE_MASK = 0x0f

internal fun sha256Hex(value: String): String =
    MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { byte ->
        val v = byte.toInt()
        "${HEX_DIGITS[(v ushr NIBBLE_SHIFT) and NIBBLE_MASK]}${HEX_DIGITS[v and NIBBLE_MASK]}"
    }

internal fun writeFileAtomic(file: File, text: String) {
    file.parentFile?.mkdirs()
    val tmp = File(file.parentFile, "${file.name}.tmp")
    tmp.writeText(text)
    if (!tmp.renameTo(file)) {
        tmp.copyTo(file, overwrite = true)
        tmp.delete()
    }
}

/** Last item and position for car playback resumption, kept per account. */
data class PlaybackResumePoint(val userId: String, val videoId: String, val positionMs: Long)

class PlaybackResumeStore(private val file: File) {
    @Synchronized
    fun save(userId: String, videoId: String, positionMs: Long) {
        writeFileAtomic(
            file,
            JSONObject()
                .put("userId", userId)
                .put("videoId", videoId)
                .put("positionMs", positionMs.coerceAtLeast(0L))
                .toString()
        )
    }

    /** The saved point for [userId] only; another account's point is never offered. */
    @Synchronized
    fun load(userId: String): PlaybackResumePoint? {
        if (!file.exists()) return null
        return runCatching {
            val o = JSONObject(file.readText())
            val owner = o.optString("userId")
            val id = o.optString("videoId")
            if (id.isBlank() || owner != userId) null else PlaybackResumePoint(owner, id, o.optLong("positionMs", 0L))
        }.getOrNull()
    }

    @Synchronized
    fun clear() {
        file.delete()
    }
}

fun interface DownloadSyncExecutor {
    /** Runs one cleanup pass; returns how many local copies were removed. */
    suspend fun syncAvailability(): Int
}

/**
 * One cleanup pass (E14-D8): first the urgent revocations feed from the saved cursor (applies to every
 * account on the device), then `POST /downloads/sync` for the signed-in account's copies in batches.
 * Signed out: nothing runs and nothing is deleted.
 */
class DownloadSyncRunner(
    private val store: OfflineDownloadStore,
    private val api: DownloadsApi,
    private val accessToken: suspend () -> String?,
    private val activeUserId: () -> String?
) : DownloadSyncExecutor {
    override suspend fun syncAvailability(): Int {
        val token = accessToken() ?: return 0
        val userId = activeUserId() ?: return 0
        return try {
            pullRevocations(token) + syncUser(userId, token)
        } catch (_: DownloadsNotSignedInException) {
            0
        }
    }

    private suspend fun pullRevocations(token: String): Int {
        var removed = 0
        repeat(MAX_REVOCATION_PAGES) {
            val since = store.revocationsCursor
            val page = api.revocations(since, token)
            removed += store.applyRevocations(page.items.map { it.videoId })
            val next = maxOf(page.nextCursor, page.items.maxOfOrNull { it.seq } ?: 0L)
            store.advanceRevocationsCursor(next)
            if (!page.hasMore || next <= since) return removed
        }
        return removed
    }

    private suspend fun syncUser(userId: String, token: String): Int {
        val ids = store.allDownloads(userId).map { it.videoId }
        var removed = 0
        for (batch in ids.chunked(DownloadsApi.MAX_SYNC_BATCH)) {
            removed += store.applyAvailabilitySync(userId, api.sync(batch, token))
        }
        return removed
    }

    private companion object {
        const val MAX_REVOCATION_PAGES = 50
    }
}

class DownloadAvailabilitySyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val deps = applicationContext as? net.alummahnow.player.PlayerDependencies ?: return Result.success()
        val executor = deps.downloadSyncExecutor ?: return Result.success()
        return try {
            executor.syncAvailability()
            Result.success()
        } catch (e: IOException) {
            AunLog.w("downloads", "sync failed, will retry", "error" to e.message)
            Result.retry()
        }
    }

    companion object {
        private const val WORK_NAME = "aun_offline_availability_sync"
        private const val WORK_NAME_NOW = "aun_offline_availability_sync_now"

        /** Periodic pass every 12 hours plus one pass as soon as the network allows (app start, sign-in). */
        fun schedule(context: Context) {
            val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            val periodic = PeriodicWorkRequestBuilder<DownloadAvailabilitySyncWorker>(12, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            val wm = WorkManager.getInstance(context)
            wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, periodic)
            wm.enqueueUniqueWork(
                WORK_NAME_NOW,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<DownloadAvailabilitySyncWorker>().setConstraints(constraints).build()
            )
        }

        fun cancel(context: Context) {
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(WORK_NAME)
            wm.cancelUniqueWork(WORK_NAME_NOW)
        }
    }
}
