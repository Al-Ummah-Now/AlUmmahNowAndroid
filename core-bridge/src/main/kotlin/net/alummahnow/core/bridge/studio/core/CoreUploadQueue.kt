package net.alummahnow.core.bridge.studio.core

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import net.alummahnow.core.ApiClient
import net.alummahnow.core.AunException
import net.alummahnow.core.Tenant
import net.alummahnow.core.UploadEngine
import net.alummahnow.core.UploadEngineInterface
import net.alummahnow.core.UploadInfo
import net.alummahnow.core.UploadRequest
import net.alummahnow.core.UploadState
import net.alummahnow.core.UploadWait
import net.alummahnow.core.Visibility as CoreVisibility
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.CollaborationsRepository
import net.alummahnow.core.bridge.studio.CollaboratorChoice
import net.alummahnow.core.bridge.studio.SpaceShortfall
import net.alummahnow.core.bridge.studio.StudioRepository
import net.alummahnow.core.bridge.studio.TagRules
import net.alummahnow.core.bridge.studio.UploadDraft
import net.alummahnow.core.bridge.studio.UploadItem
import net.alummahnow.core.bridge.studio.UploadPhase
import net.alummahnow.core.bridge.studio.UploadQueue
import net.alummahnow.core.bridge.studio.UploadStop
import net.alummahnow.core.bridge.studio.UploadWaiting
import net.alummahnow.core.bridge.studio.VideoEdit
import net.alummahnow.core.bridge.studio.Visibility
import net.alummahnow.core.uploadConfigDefault

/**
 * [UploadQueue] over aun-upload's resumable TUS engine (one engine per account, state in
 * `files/uploads/<account>`). A picked `content://` video is staged into app storage first because
 * the engine reads files by path and must find them again after the process restarts; the staged
 * copy is deleted when the upload is done, cancelled or removed. A failed upload keeps it: the person can retry.
 * The copy needs the video's size plus [StagingSpace.MARGIN_BYTES] free: [enqueue] refuses a batch that doesn't fit
 * with [CoreError.NotEnoughSpace], and a file that no longer fits when its turn comes (or fills the disk while it is
 * copied) stays in the queue as failed with [UploadItem.noRoom], its partial copy deleted.
 *
 * A picked file that can't be read when its turn comes stays as failed with [UploadStop.FILE_GONE]; the person chooses
 * it again ([chooseFile]). A lost connection never fails an upload: the engine waits and goes on from the saved place.
 *
 * After the engine finishes, the values `upload/initiate` does not take are applied: language
 * (`PUT /api/videos/{id}`), playlists (`/api/playlists/upload-adds`) and the schedule
 * (`POST /api/videos/{id}/schedule`), as the web uploader does.
 *
 * The OS-level part (a job or foreground worker that keeps the process alive and shows the
 * progress notification) lives in `:feature-upload` and calls [process].
 */
class CoreUploadQueue(
    context: Context,
    private val activeUserId: () -> String?,
    private val clientFor: (userId: String) -> ApiClient,
    private val repositoryFor: (userId: String) -> StudioRepository,
    /** Schedules processing of the durable queue. */
    private val onWorkNeeded: () -> Unit,
    /** Schedules it for uploads left from before, unless that is done already. */
    private val onWorkLeft: () -> Unit = onWorkNeeded,
    /** The brand the queue belongs to; null only in tests, which bring their own [newEngine]. */
    tenant: Tenant? = null,
    newEngine: ((userId: String, dir: File) -> UploadEngineInterface)? = null,
    private val holdTimeoutMs: Long = HOLD_TIMEOUT_MS,
    /** The account may be deleted (the answer to its deletion is missing): nothing of it starts until that is known. */
    private val blocked: (userId: String) -> Boolean = { false },
    private val transfersAllowed: () -> Boolean = { true },
    /** Free bytes on a folder's volume; tests fill the disk. */
    private val freeBytes: (File) -> Long = StagingSpace::freeBytes,
    /** Opens a staged copy for writing; tests fill the disk part way. */
    private val openTarget: (File) -> java.io.OutputStream = { it.outputStream() },
    /** Null: no collaborators here. */
    private val collaborationsFor: (userId: String) -> CollaborationsRepository? = { null },
    private val now: () -> Long = System::currentTimeMillis
) : UploadQueue {
    private val app = context.applicationContext
    private val newEngine = newEngine ?: { userId, dir ->
        UploadEngine.openForTenant(
            requireNotNull(tenant),
            clientFor(userId),
            dir.absolutePath,
            userId,
            uploadConfigDefault(),
            AndroidConnectivity(app, transfersAllowed)
        )
    }

    /** The device's own state: without [transfersAllowed] the engine is told it is offline. */
    private val device = AndroidConnectivity(app)

    /** Where the Core keeps the brand's queue: `files/uploads` for Al Ummah Now. */
    private val root = File(app.filesDir, "uploads").let { tenant?.path(it.absolutePath)?.let(::File) ?: it }.apply { mkdirs() }
    private val staged = File(app.filesDir, "upload-staging").apply { mkdirs() }
    private val stateFile = File(root, "queue.json")
    private val engines = mutableMapOf<String, UploadEngineInterface>()
    private val mutex = Mutex()

    /** Deleted accounts: nothing of theirs is staged, uploaded or written back. Saved with the queue. */
    private val purgedUsers = mutableSetOf<String>()

    /** Accounts whose uploads wait, and what was paused for it. Saved: a hold outlives the process. */
    private val held = mutableMapOf<String, MutableSet<String>>()
    private val heldFile = File(root, "held.json")

    /** Holds an earlier process left. */
    private val leftHeld = mutableSetOf<String>()

    /** Held while a finished upload's settings are applied. */
    private val settling = Mutex()
    private val json = J.json

    private val mutableItems = MutableStateFlow<List<UploadItem>>(emptyList())
    override val items: StateFlow<List<UploadItem>> = mutableItems.asStateFlow()

    @Serializable
    private data class Pending(
        val localId: String,
        val userId: String,
        val source: String,
        val fileName: String,
        val mimeType: String?,
        val title: String,
        val description: String,
        val channelId: String,
        val isPublic: Boolean,
        val category: String?,
        val language: String?,
        val tags: List<String>,
        val playlistIds: List<String>,
        val scheduleAtIso: String?,
        val timezone: String?,
        val batchId: String,
        val index: Int,
        val visibility: Visibility? = null,
        val titleLocalized: Map<String, String> = emptyMap(),
        val descriptionLocalized: Map<String, String> = emptyMap(),
        val reuploadVideoId: String? = null,
        val sizeBytes: Long = 0,
        /** Set when there was no room for its copy: what it needs and what was free. It waits for Retry. */
        val noRoomNeeded: Long? = null,
        val noRoomFree: Long? = null,
        val collaborators: List<CollaboratorChoice> = emptyList(),
        /** The picked file could not be read when its turn came. It waits until the person chooses it again. */
        val fileGone: Boolean = false
    ) {
        val noRoom: SpaceShortfall? get() = noRoomNeeded?.let { SpaceShortfall(it, noRoomFree ?: 0) }

        /** Staged when its turn comes: not waiting for the person after a full disk or a lost file. */
        val stages: Boolean get() = noRoomNeeded == null && !fileGone
    }

    /** What to do after an engine upload finishes (keyed by engine upload id). */
    @Serializable
    private data class FollowUp(val uploadId: String, val stagedPath: String, val draft: Pending, val applied: Boolean = false)

    @Serializable
    private data class State(
        val pending: List<Pending> = emptyList(),
        val followUps: List<FollowUp> = emptyList(),
        val purgedUsers: Set<String> = emptySet()
    )

    init {
        synchronized(purgedUsers) { purgedUsers += load().purgedUsers }
        synchronized(held) {
            runCatching { json.decodeFromString<Map<String, Set<String>>>(heldFile.readText()) }.getOrNull()?.forEach { (user, ids) ->
                held[user] = ids.toMutableSet()
                leftHeld += user
            }
        }
    }

    /** Called under [held]'s lock. */
    private fun saveHeld() {
        runCatching { heldFile.writeText(json.encodeToString<Map<String, Set<String>>>(held)) }
            .onFailure { AunLog.e("upload", "held uploads not saved", it) }
    }

    /** Lets uploads go on that an earlier process held and didn't release, unless their account may be deleted. */
    suspend fun releaseLeft() {
        synchronized(held) { leftHeld.toList() }.forEach { releaseUploads(it, leftOnly = true) }
    }

    private fun isPurged(userId: String): Boolean = synchronized(purgedUsers) { userId in purgedUsers }

    private fun isHeld(userId: String): Boolean = synchronized(held) { userId in held } || blocked(userId)

    private fun load(): State = runCatching { json.decodeFromString<State>(stateFile.readText()) }.getOrDefault(State())

    private fun save(s: State) {
        val tmp = File(root, "queue.json.tmp")
        tmp.writeText(json.encodeToString(s))
        if (!tmp.renameTo(stateFile)) {
            stateFile.writeText(tmp.readText())
            tmp.delete()
        }
    }

    private fun engineDir(userId: String) = File(root, userId.replace(Regex("[^A-Za-z0-9_-]"), "_"))

    private fun engine(userId: String): UploadEngineInterface = synchronized(engines) {
        if (isPurged(userId)) throw CoreError.NotSignedIn()
        engines.getOrPut(userId) {
            // Opening the engine can start queued uploads, even if the caller only lists them.
            check(!blocked(userId)) { "account deletion outcome is unknown" }
            newEngine(userId, engineDir(userId).apply { mkdirs() })
        }
    }

    override suspend fun enqueue(drafts: List<UploadDraft>) {
        val userId = activeUserId() ?: throw CoreError.NotSignedIn()
        val batch = UUID.randomUUID().toString().take(BATCH_ID_LENGTH)
        mutex.withLock {
            withContext(Dispatchers.IO) {
                val s = load()
                // Every file waiting to be copied, of every account, shares this device's space.
                val waiting = s.pending.filter { it.stages }.sumOf { it.sizeBytes.coerceAtLeast(0) }
                val adding = drafts.sumOf { it.sizeBytes.coerceAtLeast(0) }
                StagingSpace.shortfall(waiting + adding, freeBytes(staged))?.let {
                    AunLog.w("upload", "not enough space to queue", "count" to drafts.size)
                    throw CoreError.NotEnoughSpace(it, drafts.size)
                }
                val added = drafts.mapIndexed { i, d ->
                    val uri = Uri.parse(d.source)
                    if (uri.scheme == "content") {
                        runCatching {
                            app.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                    }
                    // A scheduled video uploads private and goes public at its time.
                    val effectiveVisibility = if (d.scheduleAtIso != null) Visibility.PRIVATE else d.visibility
                    Pending(
                        localId = UUID.randomUUID().toString(),
                        userId = userId,
                        source = d.source,
                        fileName = d.fileName,
                        mimeType = d.mimeType,
                        title = d.title,
                        description = d.description,
                        channelId = d.channelId,
                        isPublic = effectiveVisibility == Visibility.PUBLIC,
                        category = d.category,
                        language = d.language,
                        tags = TagRules.list(d.tags),
                        playlistIds = d.playlistIds,
                        scheduleAtIso = d.scheduleAtIso,
                        timezone = d.timezone,
                        batchId = batch,
                        index = i,
                        visibility = effectiveVisibility,
                        titleLocalized = d.titleLocalized,
                        descriptionLocalized = d.descriptionLocalized,
                        reuploadVideoId = d.reuploadVideoId?.trim()?.ifEmpty { null },
                        sizeBytes = d.sizeBytes.coerceAtLeast(0),
                        collaborators = d.collaborators
                    )
                }
                // Signed in and uploading: the account is live (again).
                synchronized(purgedUsers) { purgedUsers -= userId }
                save(s.copy(pending = s.pending + added, purgedUsers = s.purgedUsers - userId))
            }
        }
        AunLog.i("upload", "queued", "count" to drafts.size)
        refresh()
        onWorkNeeded()
    }

    /**
     * Runs from the background worker: stages and hands pending files to the engine, then stays until nothing more can
     * happen by itself, applying follow-ups. An upload that waits for the internet keeps it; one that waits for the person
     * does not. [onUpdate] is called about once a second.
     */
    suspend fun process(onUpdate: (List<UploadItem>) -> Unit) {
        val watch = DefaultNetworkWatch(
            onMoved = { eachEngine { networkChanged() } },
            onBack = {
                settleAt = 0
                eachEngine { poke() }
            }
        )
        watch.during(app) {
            settleAt = 0
            // What waited for this run to start need not wait longer.
            eachEngine { poke() }
            var quiet = 0
            while (true) {
                // Every round: a batch queued while another uploads is staged too.
                stagePending()
                if (now() >= settleAt) applyFollowUps()
                val items = refresh()
                onUpdate(items)
                if (goesOn(items)) {
                    quiet = 0
                } else {
                    // One that rests was just told to try again: give the engine time to say how that went.
                    val rests = items.any { it.rests }
                    if (!rests || ++quiet > REST_ROUNDS) {
                        // A transfer can finish after the first settling pass and before the last activity check.
                        applyFollowUps()
                        if (settleAt == 0L) break
                    }
                }
                delay(POLL_MS)
            }
        }
    }

    /** Something still happens by itself: a file to copy, a transfer of any account, or settings that wait for the internet. */
    private fun goesOn(items: List<UploadItem>): Boolean {
        // The notification follows the selected account, but the job also owns transfers from other accounts.
        val selected = activeUserId()
        val otherTransfers = synchronized(engines) { engines.toMap() }.any { (userId, engine) ->
            userId != selected && !isHeld(userId) && runCatching { engine.list().any { it.needsWork(now()) } }.getOrDefault(false)
        }
        return otherTransfers ||
            settleAt > 0 ||
            items.any { it.isActive && !it.rests && it.phase != UploadPhase.PREPARING } ||
            waitsToStage(load())
    }

    private fun eachEngine(block: UploadEngineInterface.() -> Unit) {
        synchronized(engines) { engines.toMap() }.filterNot { isHeld(it.key) }.values.forEach { engine ->
            runCatching { engine.block() }.onFailure { AunLog.w("upload", "engine not told", "type" to it.javaClass.simpleName) }
        }
    }

    override suspend fun goOn() {
        val userId = activeUserId() ?: return
        val left = withContext(Dispatchers.IO) {
            runCatching {
                // Opens the account's engine, which after a start of the app nothing has done yet.
                if (!isHeld(userId)) engine(userId).poke()
                hasWork() || refresh().any { it.rests }
            }.getOrDefault(false)
        }
        if (left) onWorkLeft()
    }

    /** True when the worker has something to do (used at app start to resume after a reboot). */
    fun hasWork(): Boolean {
        val s = load()

        fun waitsForUser(f: FollowUp): Boolean {
            val info = runCatching { engine(f.draft.userId).get(f.uploadId) }.getOrNull() ?: return false
            return info.state == UploadState.PAUSED || info.state == UploadState.FAILED ||
                (info.state == UploadState.WAITING && !info.needsWork(now()))
        }
        return waitsToStage(s) ||
            s.followUps.any { !it.applied && !isHeld(it.draft.userId) && !waitsForUser(it) } ||
            refresh().any { it.isActive && !it.rests && it.phase != UploadPhase.PREPARING }
    }

    /** A file is waiting for its copy, in an account whose uploads go on. */
    private fun waitsToStage(s: State): Boolean = s.pending.any { it.stages && !isHeld(it.userId) }

    /**
     * The queue after [next] was staged: gone when handed on or refused, kept when its account is held, and kept as
     * failed when there was no room for its copy (the person frees space and tries again, or removes it) or its file
     * could not be read (the person chooses it again).
     */
    private fun pendingAfter(s: State, next: Pending, result: Result<FollowUp?>, gone: Boolean): List<Pending> {
        val noRoom = (result.exceptionOrNull() as? CoreError.NotEnoughSpace)?.shortfall
        return when {
            gone -> s.pending.filterNot { it.localId == next.localId }
            noRoom != null -> s.pending.map {
                if (it.localId == next.localId) it.copy(noRoomNeeded = noRoom.neededBytes, noRoomFree = noRoom.freeBytes) else it
            }
            result.exceptionOrNull() is SourceGone -> s.pending.map {
                if (it.localId == next.localId) it.copy(fileGone = true) else it
            }
            result.isSuccess && result.getOrNull() == null -> s.pending
            else -> s.pending.filterNot { it.localId == next.localId }
        }
    }

    private suspend fun stagePending() = withContext(Dispatchers.IO) {
        while (true) {
            ensureActive()
            val next = mutex.withLock {
                load().pending.firstOrNull { it.stages && !isPurged(it.userId) && !isHeld(it.userId) }
            } ?: break
            val result = runCatching { stage(next) }
            if (result.exceptionOrNull() is CancellationException) result.getOrThrow()
            // Once the engine has accepted a file, persist its mapping even if the job is stopping.
            withContext(NonCancellable) {
                val purged = mutex.withLock {
                    val s = load()
                    // Purged while it was copied: nothing of it is written back.
                    val gone = isPurged(next.userId)
                    val followUps = result.getOrNull()?.takeUnless { gone }?.let { s.followUps + it } ?: s.followUps
                    save(s.copy(pending = pendingAfter(s, next, result, gone), followUps = followUps))
                    gone
                }
                if (purged) {
                    result.getOrNull()?.let { File(it.stagedPath).delete() }
                    removeEngine(next.userId)
                }
            }
            result.onFailure { AunLog.e("upload", "could not queue file", it) }
        }
    }

    /** Null when its account's uploads are held: then nothing of it was handed on. */
    private suspend fun stage(p: Pending): FollowUp? {
        val ext = p.fileName.substringAfterLast('.', "").takeIf { it.length in 1..MAX_EXT }?.let { ".$it" } ?: ".mp4"
        val target = File(staged, p.localId + ext)
        var queued = false
        val id = try {
            copyWithRoom(p, target)
            currentCoroutineContext().ensureActive()
            val coreVisibility = when (p.visibility) {
                Visibility.PUBLIC -> CoreVisibility.PUBLIC
                Visibility.PRIVATE -> CoreVisibility.PRIVATE
                null -> if (p.isPublic) CoreVisibility.PUBLIC else CoreVisibility.PRIVATE
            }
            val request = UploadRequest(
                filePath = target.absolutePath,
                title = p.title,
                description = p.description.ifBlank { null },
                mimeType = p.mimeType,
                channelId = p.channelId,
                isPublic = p.isPublic,
                tags = p.tags.joinToString(",").ifBlank { null },
                category = p.category,
                titleLocalized = p.titleLocalized,
                descriptionLocalized = p.descriptionLocalized,
                priority = 0,
                visibility = coreVisibility,
                reuploadVideoId = p.reuploadVideoId
            )
            // Held while it was copied: it stays in the queue, and is copied again afterwards.
            synchronized(held) { if (isHeld(p.userId)) null else engine(p.userId).enqueue(request) }.also { queued = it != null }
        } catch (e: AunException) {
            throw mapCoreError(e)
        } finally {
            // Whatever stopped it (no space, a purge, a refused file), no copy is left that nothing will send.
            if (!queued) target.delete()
        }
        return id?.let { FollowUp(it, target.absolutePath, p) }
    }

    /**
     * Copies [p]'s file to [target] when it fits with [StagingSpace.MARGIN_BYTES] to spare: space may have gone since
     * it was queued (other apps, other uploads). Throws [CoreError.NotEnoughSpace] when it doesn't fit, or when the
     * disk fills during the copy; then what was copied is deleted and the message says what is free after that.
     */
    private suspend fun copyWithRoom(p: Pending, target: File) {
        val size = p.sizeBytes.takeIf { it > 0 } ?: sourceSize(p.source)
        val shortfall = StagingSpace.shortfall(size, freeBytes(staged)) ?: try {
            copySource(p.source, target)
            null
        } catch (e: java.io.IOException) {
            if (!StagingSpace.isOutOfSpace(e)) throw e
            target.delete()
            SpaceShortfall(size + StagingSpace.MARGIN_BYTES, freeBytes(staged))
        }
        shortfall?.let { throw CoreError.NotEnoughSpace(it, 1) }
    }

    /** The picked file's size, 0 when it can't be read. */
    private fun sourceSize(path: String): Long = runCatching {
        val uri = Uri.parse(path)
        if (uri.scheme == "content") app.describeDocument(uri).second else File(uri.path ?: path).length()
    }.getOrDefault(0L)

    private suspend fun copySource(path: String, target: File) {
        val uri = Uri.parse(path)
        val source = readable {
            if (uri.scheme == "content") {
                requireNotNull(app.contentResolver.openInputStream(uri)) { "cannot open the picked file" }
            } else {
                File(uri.path ?: path).inputStream()
            }
        }
        source.use { input ->
            openTarget(target).use { output ->
                val buffer = ByteArray(COPY_BUFFER)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = readable { input.read(buffer) }
                    if (read < 0) break
                    output.write(buffer, 0, read)
                }
            }
        }
    }

    /** Reads from the picked file: whatever stops that (deleted, moved, access withdrawn) is [SourceGone]. */
    private inline fun <T> readable(read: () -> T): T = try {
        read()
    } catch (e: java.io.IOException) {
        throw SourceGone(e)
    } catch (e: SecurityException) {
        throw SourceGone(e)
    } catch (e: IllegalArgumentException) {
        throw SourceGone(e)
    } catch (e: IllegalStateException) {
        throw SourceGone(e)
    }

    private class SourceGone(cause: Throwable) : Exception("the picked file can't be read", cause)

    /** When settings that failed for the internet are tried again; 0 when none wait. */
    @Volatile
    private var settleAt = 0L
    private var settleWait = SETTLE_WAIT_MS

    private suspend fun applyFollowUps() {
        settleAt = 0
        var offline = false
        val todo = mutex.withLock { load().followUps }.filterNot { it.applied }
        for (f in todo) {
            val settled = settling.withLock {
                if (isHeld(f.draft.userId)) {
                    false
                } else {
                    try {
                        settle(f)
                    } catch (e: CoreError.Network) {
                        AunLog.i("upload", "post-upload settings wait for the internet", "type" to e.javaClass.simpleName)
                        offline = true
                        false
                    }
                }
            }
            if (settled) {
                mutex.withLock {
                    val s = load()
                    save(s.copy(followUps = s.followUps.map { if (it.uploadId == f.uploadId) it.copy(applied = true) else it }))
                }
            }
        }
        if (offline) {
            settleAt = now() + settleWait
            settleWait = (settleWait * 2).coerceAtMost(SETTLE_WAIT_MAX_MS)
        } else {
            settleWait = SETTLE_WAIT_MS
        }
    }

    /**
     * True once [f] needs nothing more: its upload ended (settings applied when it succeeded). Throws
     * [CoreError.Network] when the settings could not be sent for want of internet.
     */
    private suspend fun settle(f: FollowUp): Boolean {
        if (isPurged(f.draft.userId)) {
            File(f.stagedPath).delete()
            return true
        }
        // Not known is not ended: its staged file is still needed.
        val known = runCatching { engine(f.draft.userId).get(f.uploadId) }
        val info = known.getOrNull()
        val state = info?.state
        if (known.isFailure || (state != null && state !in ENDED)) return false
        File(f.stagedPath).delete()
        val videoId = info?.videoId
        if (state != UploadState.DONE || videoId == null) return true
        return runCatching { applyAfterUpload(videoId, f) }
            .onFailure {
                if (it is CancellationException || it is CoreError.Network) throw it
                AunLog.e("upload", "post-upload settings failed", it)
            }
            .isSuccess
    }

    private suspend fun applyAfterUpload(videoId: String, f: FollowUp) {
        val d = f.draft
        val collaborations = if (d.collaborators.isEmpty()) null else collaborationsFor(d.userId)
        val repo by lazy { repositoryFor(d.userId) }
        if (d.language != null) repo.update(videoId, d.channelId, VideoEdit(language = d.language))
        if (d.playlistIds.isNotEmpty()) repo.addToPlaylists(videoId, d.channelId, d.playlistIds, "${d.batchId}-${d.index}")
        if (d.scheduleAtIso != null) repo.schedule(videoId, d.channelId, d.scheduleAtIso, d.timezone ?: "UTC")
        collaborations?.inviteAfterUpload(videoId, d.channelId, d.collaborators)
        AunLog.i("upload", "post-upload settings applied")
    }

    /** Re-reads the active account's queue (also after an account switch, so no other account's rows stay). */
    override fun refresh(): List<UploadItem> {
        val userId = activeUserId()
        val s = load()
        val preparing = s.pending.filter { it.userId == userId }.map {
            val noRoom = it.noRoom
            if (noRoom != null) {
                UploadItem(it.localId, it.title, UploadPhase.FAILED, 0, it.sizeBytes, it.reuploadVideoId, null, noRoom)
            } else if (it.fileGone) {
                UploadItem(
                    it.localId,
                    it.title,
                    UploadPhase.FAILED,
                    0,
                    it.sizeBytes,
                    it.reuploadVideoId,
                    null,
                    stop = UploadStop.FILE_GONE
                )
            } else {
                // A file going back into its video says so from the start: Studio's row shows its progress.
                UploadItem(it.localId, it.title, UploadPhase.PREPARING, 0, 0, it.reuploadVideoId, null)
            }
        }
        val fromEngine = if (userId == null) {
            emptyList()
        } else {
            val online = device.current().online
            val items = runCatching { engine(userId).list() }.getOrDefault(emptyList()).map { info ->
                val item = info.toItem(now(), runs = transfersAllowed() || !online)
                item.copy(resumed = hasResumed(userId, item))
            }
            if (online) items else items.waitingForInternet()
        }
        val all = preparing + fromEngine
        mutableItems.value = all
        return all
    }

    /** Without internet the first in line waits for that, not for its turn. */
    private fun List<UploadItem>.waitingForInternet(): List<UploadItem> {
        val next = firstOrNull { it.isActive && !it.rests } ?: return this
        if (next.phase != UploadPhase.QUEUED) return this
        return map { if (it.id == next.id) it.copy(phase = UploadPhase.WAITING, waiting = UploadWaiting.INTERNET) else it }
    }

    /** The saved bytes each upload went on from after a break, until more are saved. */
    private val goneOnFrom = mutableMapOf<String, Long>()
    private val before = mutableMapOf<String, Pair<UploadPhase, Long>>()

    private fun hasResumed(userId: String, item: UploadItem): Boolean = synchronized(goneOnFrom) {
        val key = "$userId/${item.id}"
        val last = before.put(key, item.phase to item.sentBytes)
        if (item.phase != UploadPhase.UPLOADING || item.sentBytes <= 0) {
            goneOnFrom -= key
            return false
        }
        // Not seen before in this process: the app was closed in between.
        if (last == null || (last.first != UploadPhase.UPLOADING && last.second > 0)) goneOnFrom[key] = item.sentBytes
        if (goneOnFrom[key] != item.sentBytes) goneOnFrom -= key
        key in goneOnFrom
    }

    private fun withEngine(block: UploadEngineInterface.() -> Unit) {
        val userId = activeUserId() ?: return
        runCatching { engine(userId).block() }.onFailure { AunLog.e("upload", "action failed", it) }
        refresh()
    }

    override fun pause(id: String) {
        activeUserId()?.let { user -> synchronized(held) { if (held[user]?.remove(id) == true) saveHeld() } }
        withEngine { pause(id) }
    }

    override fun resume(id: String) = startAgain(id)
    override fun retry(id: String) = startAgain(id)

    override suspend fun chooseFile(id: String, source: String, sizeBytes: Long): Boolean {
        val userId = activeUserId() ?: return false
        val uri = Uri.parse(source)
        if (uri.scheme == "content") {
            runCatching {
                app.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        val waiting = mutex.withLock {
            val s = load()
            // Nothing of it was sent yet: whatever is chosen now is its file.
            s.pending.any { it.localId == id && it.fileGone }.also { found ->
                if (found) {
                    val size = sizeBytes.coerceAtLeast(0)
                    save(
                        s.copy(
                            pending = s.pending.map {
                                if (it.localId == id) it.copy(source = source, sizeBytes = size, fileGone = false) else it
                            }
                        )
                    )
                }
            }
        }
        val same = waiting || withContext(Dispatchers.IO) { replaceStaged(userId, id, source, sizeBytes) }
        refresh()
        if (same) onWorkNeeded()
        return same
    }

    /** Copies the chosen file next to the upload's lost one and lets the engine compare it; false when it is another. */
    private suspend fun replaceStaged(userId: String, id: String, source: String, sizeBytes: Long): Boolean {
        val f = mutex.withLock { load().followUps }.firstOrNull { it.uploadId == id && it.draft.userId == userId } ?: return false
        if (isHeld(userId)) return false
        val lost = File(f.stagedPath)
        val target = File(staged, "${UUID.randomUUID()}.${lost.extension.ifEmpty { "mp4" }}")
        var kept = false
        try {
            copyWithRoom(f.draft.copy(source = source, sizeBytes = sizeBytes.coerceAtLeast(0)), target)
            engine(userId).chooseFile(id, target.absolutePath)
            kept = true
            withContext(NonCancellable) {
                mutex.withLock {
                    val s = load()
                    val path = target.absolutePath
                    save(s.copy(followUps = s.followUps.map { if (it.uploadId == id) it.copy(stagedPath = path) else it }))
                }
            }
            lost.delete()
        } catch (e: AunException) {
            AunLog.w("upload", "the chosen file was not taken", "type" to e.javaClass.simpleName)
        } catch (e: SourceGone) {
            AunLog.w("upload", "the chosen file can't be read", "type" to e.cause?.javaClass?.simpleName)
        } finally {
            if (!kept) target.delete()
        }
        return kept
    }

    override suspend fun cancel(id: String) {
        val userId = activeUserId() ?: return
        mutex.withLock {
            val s = load()
            if (s.pending.any { it.localId == id }) {
                save(s.copy(pending = s.pending.filterNot { it.localId == id }))
                refresh()
                return
            }
        }
        withContext(Dispatchers.IO) { runCatching { engine(userId).cancel(id) }.onFailure { AunLog.e("upload", "cancel failed", it) } }
        refresh()
    }

    override fun remove(id: String) {
        val userId = activeUserId() ?: return
        // One that never started (no room for its copy): only the queue knows it.
        if (dropPending(id)) return
        withEngine { remove(id) }
        // The engine forgot it, so nothing will retry it: its staged copy and its row go too.
        if (mutableItems.value.none { it.id == id }) {
            val s = load()
            s.followUps.firstOrNull { it.uploadId == id && it.draft.userId == userId }?.let { f ->
                File(f.stagedPath).delete()
                save(s.copy(followUps = s.followUps - f))
            }
        }
    }

    override suspend fun holdUploads(userId: String) {
        // From here on nothing new reaches the engine: [stage], [resume] and [retry] look under the same lock.
        synchronized(held) {
            leftHeld -= userId
            held.getOrPut(userId) { mutableSetOf() }
            saveHeld()
        }
        // Purged: nothing of it is there, and nothing of it starts.
        if (isPurged(userId)) return
        val quiet = withContext(Dispatchers.IO) {
            withTimeoutOrNull(holdTimeoutMs) {
                // A finished upload's settings that are being applied are waited for.
                settling.withLock { }
                var engine = engine(userId)
                do {
                    val running = engine.list().filter { it.state in RUNNING }
                    running.forEach { info ->
                        synchronized(held) { if (held[userId]?.add(info.id) == true) saveHeld() }
                        engine.pause(info.id)
                    }
                    // A paused upload's request may still be out, and its answer may start it again.
                    engine = reopen(userId, engine)
                    val again = engine.list().any { it.state in RUNNING }
                    if (again) delay(HOLD_POLL_MS)
                } while (again)
                true
            }
        }
        refresh()
        // Not a cancellation: the caller is told.
        checkNotNull(quiet) { "uploads still under way" }
    }

    /** Replaces [userId]'s engine. Its store can only be opened again when the last request of the old one has ended. */
    private suspend fun reopen(userId: String, old: UploadEngineInterface): UploadEngineInterface {
        synchronized(engines) {
            engines.remove(userId)
            old.shutdown()
        }
        while (true) {
            val opened = runCatching { engine(userId) }
            opened.getOrNull()?.let { return it }
            if (isPurged(userId)) throw CoreError.NotSignedIn()
            AunLog.i("upload", "waiting for a request to end", "type" to opened.exceptionOrNull()?.javaClass?.simpleName)
            delay(HOLD_POLL_MS)
        }
    }

    override suspend fun releaseUploads(userId: String) = releaseUploads(userId, leftOnly = false)

    private suspend fun releaseUploads(userId: String, leftOnly: Boolean) {
        val released = withContext(Dispatchers.IO) {
            synchronized(held) {
                // A new deletion may have taken over since startup listed the holds. Keep the check and
                // engine resumes under the same lock that acquires a hold.
                if ((leftOnly && userId !in leftHeld) || blocked(userId)) return@synchronized false
                val paused = held.remove(userId) ?: return@synchronized false
                leftHeld -= userId
                saveHeld()
                runCatching { engine(userId) }.getOrNull()?.let { engine ->
                    paused.forEach { id -> runCatching { engine.goOn(id) } }
                }
                true
            }
        }
        if (released) {
            refresh()
            onWorkNeeded()
        }
    }

    private fun UploadEngineInterface.goOn(id: String) = if (get(id)?.state == UploadState.FAILED) retry(id) else resume(id)

    /** Drops [id] when it never reached the engine; false when it isn't waiting here. */
    private fun dropPending(id: String): Boolean {
        val s = load()
        if (s.pending.none { it.localId == id }) return false
        save(s.copy(pending = s.pending.filterNot { it.localId == id }))
        refresh()
        return true
    }

    /** Lets a file that had no room for its copy be staged again; false when [id] isn't one. */
    private fun clearNoRoom(id: String): Boolean {
        val s = load()
        if (s.pending.none { it.localId == id && !it.stages }) return false
        save(s.copy(pending = s.pending.map { if (it.localId == id) it.copy(noRoomNeeded = null, noRoomFree = null) else it }))
        return true
    }

    /** Starts [id] again, or later when its account's uploads are held. */
    private fun startAgain(id: String) {
        val userId = activeUserId() ?: return
        if (clearNoRoom(id)) {
            refresh()
            onWorkNeeded()
            return
        }
        synchronized(held) {
            if (isHeld(userId)) {
                held.getOrPut(userId) { mutableSetOf() }.add(id)
                saveHeld()
            } else {
                withEngine { goOn(id) }
            }
        }
        onWorkNeeded()
    }

    override suspend fun purgeAccount(userId: String) {
        synchronized(purgedUsers) { purgedUsers += userId }
        withContext(Dispatchers.IO) {
            val gone = mutex.withLock {
                // A queue that can't be read is not an empty one: saving it would remove the other accounts' uploads.
                val s = if (stateFile.exists()) json.decodeFromString<State>(stateFile.readText()) else State()
                save(
                    s.copy(
                        pending = s.pending.filterNot { it.userId == userId },
                        followUps = s.followUps.filterNot { it.draft.userId == userId },
                        purgedUsers = s.purgedUsers + userId
                    )
                )
                s
            }
            val followUps = gone.followUps.filter { it.draft.userId == userId }
            val sources = gone.pending.filter { it.userId == userId }.map { it.source } + followUps.map { it.draft.source }
            removeEngine(userId)
            followUps.forEach { File(it.stagedPath).delete() }
            val others = gone.pending + gone.followUps.map { it.draft }
            val shared = others.filter { it.userId != userId }.map { it.source }.toSet()
            sources.distinct().filterNot { it in shared }.map(Uri::parse).filter { it.scheme == "content" }.forEach { uri ->
                runCatching {
                    app.contentResolver.releasePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
        }
        synchronized(held) {
            leftHeld -= userId
            held.remove(userId)
            saveHeld()
        }
        refresh()
    }

    /** Stops [userId]'s engine and removes what it kept on disk. */
    private suspend fun removeEngine(userId: String) {
        val engine = synchronized(engines) { engines.remove(userId) }
        if (engine != null) {
            runCatching { engine.list() }.getOrDefault(emptyList()).forEach { info -> runCatching { engine.cancel(info.id) } }
            runCatching { engine.shutdown() }
            runCatching { (engine as? AutoCloseable)?.close() }
        }
        engineDir(userId).deleteRecursively()
    }

    internal companion object {
        const val POLL_MS = 1_000L

        /** Seconds the work stays for an upload that rests, after it was told to try again. */
        const val REST_ROUNDS = 10
        const val SETTLE_WAIT_MS = 2_000L
        const val SETTLE_WAIT_MAX_MS = 300_000L

        /** Longer than a request may take, shorter than anyone waits for a button. */
        const val HOLD_TIMEOUT_MS = 60_000L
        const val HOLD_POLL_MS = 200L
        const val BATCH_ID_LENGTH = 12
        const val MAX_EXT = 5
        const val COPY_BUFFER = 1 shl 20

        /** Nothing more can happen to it. A failed upload is not one: it can be retried, with its staged file. */
        val ENDED = setOf(UploadState.DONE, UploadState.CANCELLED)
        val RUNNING = setOf(
            UploadState.QUEUED,
            UploadState.WAITING,
            UploadState.HASHING,
            UploadState.INITIATING,
            UploadState.UPLOADING,
            UploadState.COMPLETING
        )
    }
}

/** Shorter waits for the server are not worth a word: the upload goes on by itself. */
internal const val LATER_FROM_MS = 10 * 60_000L

private fun UploadInfo.waitsLong(now: Long): Boolean =
    waitingFor == UploadWait.SERVER && (retryAtMs ?: 0) - now >= LATER_FROM_MS

/** Not ended, and not waiting for the person or for hours. */
private fun UploadInfo.needsWork(now: Long): Boolean = state in CoreUploadQueue.RUNNING &&
    !(state == UploadState.WAITING && (waitingFor == UploadWait.SIGN_IN || waitsLong(now)))

/** [runs]: false when the system has not started the background work yet although there is internet. */
internal fun UploadInfo.toItem(now: Long = System.currentTimeMillis(), runs: Boolean = true): UploadItem {
    val waiting = if (state != UploadState.WAITING) {
        null
    } else {
        when (waitingFor) {
            UploadWait.SIGN_IN -> UploadWaiting.SIGN_IN
            UploadWait.SERVER -> UploadWaiting.LATER.takeIf { waitsLong(now) }
            else -> UploadWaiting.INTERNET.takeIf { runs }
        }
    }
    val failed = state == UploadState.FAILED
    return UploadItem(
        id = id,
        title = title,
        phase = when (state) {
            UploadState.QUEUED -> UploadPhase.QUEUED
            UploadState.WAITING -> when {
                waiting != null -> UploadPhase.WAITING
                waitingFor == UploadWait.SERVER -> UploadPhase.UPLOADING
                else -> UploadPhase.QUEUED
            }
            UploadState.HASHING, UploadState.INITIATING, UploadState.UPLOADING -> UploadPhase.UPLOADING
            UploadState.COMPLETING -> UploadPhase.FINISHING
            UploadState.PAUSED -> UploadPhase.PAUSED
            UploadState.DONE -> UploadPhase.DONE
            UploadState.FAILED -> UploadPhase.FAILED
            UploadState.CANCELLED -> UploadPhase.CANCELLED
        },
        sentBytes = sentBytes.toLong(),
        totalBytes = totalBytes.toLong(),
        videoId = videoId,
        error = lastError.takeIf { failed },
        waiting = waiting,
        stop = if (failed) uploadStop(lastErrorKind, lastErrorCode, videoId != null) else null,
        slow = slow,
        secondsLeft = secondsLeft?.toLong(),
        retryAtMs = retryAtMs.takeIf { waiting == UploadWaiting.LATER },
        finishBy = finishBy?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    )
}

/** The reason the person is told for a failure's kind and code; null for one that has no words of its own. */
internal fun uploadStop(kind: String?, code: String?, hasVideo: Boolean): UploadStop? = when {
    code == "source_missing" || code == "source_changed" -> UploadStop.FILE_GONE
    code == "terms_required" -> UploadStop.TERMS
    code == "upload_too_large" || code == "payload_too_large" -> UploadStop.TOO_LARGE
    code == "upload_limit" || code == "upgrade_required" -> UploadStop.PLAN
    code == "upload_stopped" || code == "video_not_found" || (kind == "not_found" && hasVideo) -> UploadStop.DELETED
    kind == "forbidden" || kind == "unauthorized" -> UploadStop.ACCOUNT
    else -> null
}

/** Display name and size of a picked document. */
fun Context.describeDocument(uri: Uri): Pair<String, Long> {
    var name = uri.lastPathSegment ?: "video"
    var size = 0L
    contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
        if (c.moveToFirst()) {
            c.getString(0)?.let { name = it }
            if (!c.isNull(1)) size = c.getLong(1)
        }
    }
    return name to size
}
