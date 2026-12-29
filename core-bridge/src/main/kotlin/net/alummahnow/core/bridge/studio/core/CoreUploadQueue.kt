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
import kotlinx.serialization.encodeToString
import net.alummahnow.core.ApiClient
import net.alummahnow.core.AunException
import net.alummahnow.core.Tenant
import net.alummahnow.core.UploadEngine
import net.alummahnow.core.UploadEngineInterface
import net.alummahnow.core.UploadInfo
import net.alummahnow.core.UploadState
import net.alummahnow.core.UploadWait
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.CollaborationsRepository
import net.alummahnow.core.bridge.studio.StudioRepository
import net.alummahnow.core.bridge.studio.TagRules
import net.alummahnow.core.bridge.studio.UploadDraft
import net.alummahnow.core.bridge.studio.UploadItem
import net.alummahnow.core.bridge.studio.UploadNotice
import net.alummahnow.core.bridge.studio.UploadPhase
import net.alummahnow.core.bridge.studio.UploadQueue
import net.alummahnow.core.bridge.studio.UploadStop
import net.alummahnow.core.bridge.studio.UploadWaiting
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
 * (`POST /api/videos/{id}/schedule`), as the web uploader does. One that is refused ends without the others
 * ([applyAfterUpload]); the video is never published because its time passed meanwhile.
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
    openTarget: (File) -> java.io.OutputStream = { it.outputStream() },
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
    private val copies = PickedFileCopy(app, staged, freeBytes, openTarget)
    private val resumed = ResumedUploads()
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

    private fun load(): UploadQueueState =
        runCatching { json.decodeFromString<UploadQueueState>(stateFile.readText()) }.getOrDefault(UploadQueueState())

    private fun save(s: UploadQueueState) {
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
                    PendingUpload(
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
                        reuploadFileName = d.reuploadFileName,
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
                        if (settleAt == 0L) {
                            if (refresh() != items) onUpdate(this.items.value)
                            break
                        }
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

        fun waitsForUser(f: UploadFollowUp): Boolean {
            val info = runCatching { engine(f.draft.userId).get(f.uploadId) }.getOrNull() ?: return false
            val waitsLong = info.state == UploadState.WAITING && !info.needsWork(now())
            return waitsLong || info.state == UploadState.PAUSED || info.state == UploadState.FAILED
        }
        return waitsToStage(s) ||
            s.followUps.any { !it.applied && !isHeld(it.draft.userId) && !waitsForUser(it) } ||
            refresh().any { it.isActive && !it.rests && it.phase != UploadPhase.PREPARING }
    }

    /** A file is waiting for its copy, in an account whose uploads go on. */
    private fun waitsToStage(s: UploadQueueState): Boolean = s.pending.any { it.stages && !isHeld(it.userId) }

    /**
     * The queue after [next] was staged: gone when handed on or refused, kept when its account is held, and kept as
     * failed when there was no room for its copy (the person frees space and tries again, or removes it) or its file
     * could not be read (the person chooses it again).
     */
    private fun pendingAfter(
        s: UploadQueueState,
        next: PendingUpload,
        result: Result<UploadFollowUp?>,
        gone: Boolean
    ): List<PendingUpload> {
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
    private suspend fun stage(p: PendingUpload): UploadFollowUp? {
        val ext = p.fileName.substringAfterLast('.', "").takeIf { it.length in 1..MAX_EXT }?.let { ".$it" } ?: ".mp4"
        val target = File(staged, p.localId + ext)
        var queued = false
        val id = try {
            copies.copy(p.source, p.sizeBytes, target)
            currentCoroutineContext().ensureActive()
            val request = p.toRequest(target.absolutePath)
            // Held while it was copied: it stays in the queue, and is copied again afterwards.
            synchronized(held) { if (isHeld(p.userId)) null else engine(p.userId).enqueue(request) }.also { queued = it != null }
        } catch (e: AunException) {
            throw mapCoreError(e)
        } finally {
            // Whatever stopped it (no space, a purge, a refused file), no copy is left that nothing will send.
            if (!queued) target.delete()
        }
        return id?.let { UploadFollowUp(it, target.absolutePath, p) }
    }

    /** When settings that failed for the internet are tried again; 0 when none wait. */
    @Volatile
    private var settleAt = 0L
    private var settleWait = SETTLE_WAIT_MS

    private suspend fun applyFollowUps() {
        settleAt = 0
        var waits = false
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
                        waits = true
                        false
                    } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                        if (!e.isBusy()) throw e
                        AunLog.i("upload", "post-upload settings wait for the server", "tries" to f.tries)
                        // A server that never gets to it does not keep the phone working for ever
                        val given = f.tries + 1 >= MAX_SETTLE_TRIES
                        change(f.uploadId) { if (given) it.copy(notice = it.notice ?: UploadNotice.SETTINGS_NOT_SAVED) else it.copy(tries = it.tries + 1) }
                        waits = waits || !given
                        given
                    }
                }
            }
            if (settled) change(f.uploadId) { it.copy(applied = true) }
        }
        if (waits) {
            settleAt = now() + settleWait
            settleWait = (settleWait * 2).coerceAtMost(SETTLE_WAIT_MAX_MS)
        } else {
            settleWait = SETTLE_WAIT_MS
        }
    }

    private suspend fun change(uploadId: String, change: (UploadFollowUp) -> UploadFollowUp) = mutex.withLock {
        val s = load()
        save(s.copy(followUps = s.followUps.map { if (it.uploadId == uploadId) change(it) else it }))
    }

    override suspend fun choosePublishTime(id: String, atIso: String, timezone: String) {
        // Not while its settings are being sent: what comes of those is saved too
        settling.withLock { change(id) { it.publishingAt(atIso, timezone) } }
        refresh()
        onWorkNeeded()
    }

    /**
     * True once [f] needs nothing more: its upload ended, and every setting was sent or refused when it succeeded. Throws
     * [CoreError.Network] when settings could not be sent for want of internet, and what the server said when it is busy.
     */
    private suspend fun settle(f: UploadFollowUp): Boolean {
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
        return try {
            applyAfterUpload(videoId, f, repositoryFor, collaborationsFor, now) { step, notice ->
                change(f.uploadId) { it.ended(step, notice) }
            }
            true
        } catch (e: CoreError.NotSignedIn) {
            AunLog.w("upload", "post-upload settings wait for the sign-in", "type" to e.javaClass.simpleName)
            false
        }
    }

    /** Re-reads the active account's queue (also after an account switch, so no other account's rows stay). */
    override fun refresh(): List<UploadItem> {
        val userId = activeUserId()
        val s = load()
        val preparing = s.pending.filter { it.userId == userId }.map { it.toItem() }
        val fromEngine = if (userId == null) {
            emptyList()
        } else {
            val online = device.current().online
            val items = runCatching { engine(userId).list() }.getOrDefault(emptyList()).map { info ->
                val item = info.toItem(now(), runs = transfersAllowed() || !online)
                item.copy(
                    resumed = resumed.hasResumed(userId, item),
                    notice = s.followUps.firstOrNull { it.uploadId == item.id }?.notice.takeIf { item.phase == UploadPhase.DONE }
                )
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

    override suspend fun chooseFile(id: String, source: String, fileName: String, sizeBytes: Long): Boolean {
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
                    val again = s.pending.map { if (it.localId == id) it.chosenAgain(source, fileName, sizeBytes) else it }
                    save(s.copy(pending = again))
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
            copies.copy(source, sizeBytes, target)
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

    /**
     * Replaces [userId]'s engine once the last request of the old one has ended. One that never answers is not waited
     * for longer than a request may take: what it was for is paused, and a late answer does not start it again.
     */
    private suspend fun reopen(userId: String, old: UploadEngineInterface): UploadEngineInterface {
        synchronized(engines) {
            engines.remove(userId)
            old.shutdown()
        }
        withTimeoutOrNull(holdTimeoutMs * 3 / 4) { old.stopped() }
            ?: AunLog.i("upload", "a request stays out, going on without its answer")
        while (true) {
            val opened = runCatching { engine(userId) }
            opened.getOrNull()?.let { return it }
            if (isPurged(userId)) throw CoreError.NotSignedIn()
            AunLog.i("upload", "waiting for the upload store", "type" to opened.exceptionOrNull()?.javaClass?.simpleName)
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
                val s = if (stateFile.exists()) json.decodeFromString<UploadQueueState>(stateFile.readText()) else UploadQueueState()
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

        /** Times a busy server is asked to save one upload's settings: more than an hour with the waits in between. */
        const val MAX_SETTLE_TRIES = 20

        /** Longer than a request may take, shorter than anyone waits for a button. */
        const val HOLD_TIMEOUT_MS = 60_000L
        const val HOLD_POLL_MS = 200L
        const val BATCH_ID_LENGTH = 12
        const val MAX_EXT = 5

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
