package net.alummahnow.player

import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import androidx.core.content.IntentCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.ListenableFuture
import java.util.Locale
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.withContext
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.catalog.AudioStream
import net.alummahnow.core.bridge.catalog.AudioStreamRefusedException
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.model.RailKind
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.design.language.AppLanguage
import net.alummahnow.player.offline.OfflineDownloadStore
import net.alummahnow.player.offline.PlaybackResumeStore

/**
 * Browse tree (system media controls, other controllers) and late resolution of play URLs, plus the
 * Android Auto tree (E14-S8c).
 *
 * The Auto tree holds personal data (downloads, resume point), so it is served only to a car host whose
 * package name Media3 verified, only while signed in, and only while `listenMode` is on. Every other
 * controller gets the public rails tree and nothing personal. Disk and network work runs off the main thread.
 */
@UnstableApi
internal class LibraryCallback(
    private val context: Context,
    private val catalog: CatalogRepository,
    private val scope: CoroutineScope,
    /** Lazy: the store reads its manifest from disk, so it is first touched off the main thread. */
    private val downloadStore: () -> OfflineDownloadStore? = { null },
    private val resumeStore: PlaybackResumeStore? = null,
    private val listenModeEnabled: () -> Boolean = { false },
    private val activeUserId: () -> String? = { null },
    private val accessToken: suspend () -> String? = { null },
    private val io: CoroutineDispatcher = Dispatchers.IO
) : MediaLibrarySession.Callback {

    private val tree =
        BrowseTree(catalog, text(R.string.aun_browse_root)) { kind -> text(BrowseTree.titleRes(kind)) }

    private val carTree = CarBrowseTree(
        catalog = catalog,
        downloadStore = downloadStore,
        activeUserId = activeUserId,
        accessToken = accessToken,
        rootTitle = text(R.string.aun_browse_root),
        tabTitle = { tab -> text(CarBrowseTree.titleRes(tab)) }
    )

    /** A verified car host, and the car surfaces are switched on for a signed-in account. */
    private fun carAllowed(controller: MediaSession.ControllerInfo): Boolean =
        isVerifiedCarController(controller.packageName, controller.isPackageNameVerified) &&
            listenModeEnabled() &&
            activeUserId() != null

    private fun isCar(controller: MediaSession.ControllerInfo): Boolean =
        isVerifiedCarController(controller.packageName, controller.isPackageNameVerified)

    /**
     * One video closes and the next one opens: the media notification goes and comes back. Android's System UI can
     * handle the going late, and then stops the session, which plays the new video by now. While something plays (or
     * loads to play) its media card cannot be dismissed, so a stop from there is not the user's. Once the card shows
     * Play it can: after the end, an error, or while a call has the sound.
     */
    @Suppress("OVERRIDE_DEPRECATION") // The commands on offer cannot tell a late stop from one that is meant.
    override fun onPlayerCommandRequest(session: MediaSession, controller: MediaSession.ControllerInfo, playerCommand: Int): Int {
        // Media3 names System UI as the app's own notification while that is up, and as itself before.
        val isMediaCard = session.isMediaNotificationController(controller) || controller.packageName == SYSTEM_UI
        if (!isMediaCard || playerCommand != Player.COMMAND_STOP || Util.shouldShowPlayButton(session.player)) {
            return SessionResult.RESULT_SUCCESS
        }
        AunLog.i("player", "late stop refused", "from" to controller.packageName)
        return SessionError.ERROR_INVALID_STATE
    }

    /**
     * The Stop key of a headset, a car kit or a keyboard. Media3 would ask for it in the name of the media notification,
     * where [onPlayerCommandRequest] cannot tell it from a late stop. A dismissed notification comes as this key too.
     */
    override fun onMediaButtonEvent(session: MediaSession, controllerInfo: MediaSession.ControllerInfo, intent: Intent): Boolean {
        val key = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
        val isPressed = key?.keyCode == KeyEvent.KEYCODE_MEDIA_STOP && key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0
        if (!isPressed || intent.getBooleanExtra(MediaNotification.NOTIFICATION_DISMISSED_EVENT_KEY, false)) return false
        session.player.stop()
        return true
    }

    override fun onGetLibraryRoot(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        params: LibraryParams?
    ): ListenableFuture<LibraryResult<MediaItem>> = scope.future {
        when {
            carAllowed(browser) -> LibraryResult.ofItem(carTree.root(), params)
            // Off or signed out: the app shows nothing in the car at all.
            isCar(browser) -> LibraryResult.ofError(SessionError.ERROR_NOT_SUPPORTED)
            else -> LibraryResult.ofItem(tree.root(), params)
        }
    }

    override fun onGetChildren(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        parentId: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
        if (isCar(browser) && !carAllowed(browser)) {
            return@future LibraryResult.ofError(SessionError.ERROR_NOT_SUPPORTED)
        }
        runCatching {
            withContext(io) {
                val items = if (carAllowed(browser)) carTree.children(parentId, locale()) else tree.children(parentId, locale())
                paginate(items, page, pageSize)
            }
        }.fold(
            onSuccess = { LibraryResult.ofItemList(ImmutableList.copyOf(it), params) },
            onFailure = {
                AunLog.w("player", "browse failed", "parent" to parentId, "error" to it.message)
                LibraryResult.ofError(SessionError.ERROR_IO)
            }
        )
    }

    override fun onSearch(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        params: LibraryParams?
    ): ListenableFuture<LibraryResult<Void>> = scope.future {
        if (!carAllowed(browser)) {
            return@future LibraryResult.ofError(SessionError.ERROR_NOT_SUPPORTED)
        }
        val count = runCatching { withContext(io) { carTree.search(query, locale()) } }.getOrDefault(emptyList()).size
        session.notifySearchResultChanged(browser, query, count, params)
        LibraryResult.ofVoid(params)
    }

    override fun onGetSearchResult(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
        if (!carAllowed(browser)) {
            return@future LibraryResult.ofError(SessionError.ERROR_NOT_SUPPORTED)
        }
        runCatching { withContext(io) { paginate(carTree.search(query, locale()), page, pageSize) } }.fold(
            onSuccess = { LibraryResult.ofItemList(ImmutableList.copyOf(it), params) },
            onFailure = { LibraryResult.ofError(SessionError.ERROR_IO) }
        )
    }

    override fun onGetItem(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        mediaId: String
    ): ListenableFuture<LibraryResult<MediaItem>> = scope.future {
        if (isCar(browser) && !carAllowed(browser)) {
            return@future LibraryResult.ofError(SessionError.ERROR_NOT_SUPPORTED)
        }
        runCatching { withContext(io) { resolve(browser, mediaId) } }
            .fold({ LibraryResult.ofItem(it, null) }, { LibraryResult.ofError(errorCode(it)) })
    }

    override fun onAddMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: MutableList<MediaItem>
    ): ListenableFuture<MutableList<MediaItem>> = scope.future {
        if (isCar(controller) && !carAllowed(controller)) {
            throw AudioStreamRefusedException(AudioStream.Refused(status = 404, code = "feature_off"))
        }
        val trusted = acceptsPrebuiltItems(controller.packageName, context.packageName)
        withContext(io) {
            mediaItems.map { item ->
                if (trusted && item.localConfiguration != null) item else resolve(controller, item.mediaId)
            }.toMutableList()
        }
    }

    override fun onPlaybackResumption(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        isForPlayback: Boolean
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
        val none = MediaSession.MediaItemsWithStartPosition(emptyList(), 0, 0L)
        if (isCar(controller) && !carAllowed(controller)) return@future none
        val userId = activeUserId() ?: return@future none
        withContext(io) {
            // Only the account's own last item; never an auto-picked rail video.
            val point = resumeStore?.load(userId) ?: return@withContext none
            val resolved = runCatching { resolve(controller, point.videoId) }.getOrNull() ?: return@withContext none
            MediaSession.MediaItemsWithStartPosition(listOf(resolved), 0, point.positionMs)
        }
    }

    /** Own app: the full video item. Verified car: offline copy first, else the audio stream (refusal stops). */
    private suspend fun resolve(controller: MediaSession.ControllerInfo, mediaId: String): MediaItem = when {
        carAllowed(controller) -> carTree.resolvePlayable(mediaId, locale())
        controller.packageName == context.packageName ->
            carTree.offlineItem(mediaId, audioOnly = false, locale()) ?: MediaItems.playable(catalog.video(mediaId), locale())
        else -> MediaItems.playable(catalog.video(mediaId), locale())
    }

    private fun errorCode(error: Throwable): Int =
        if (error is AudioStreamRefusedException) SessionError.ERROR_NOT_SUPPORTED else SessionError.ERROR_BAD_VALUE

    /** Read each time: the service outlives a change of the app's or the device's language. */
    private fun locale(): Locale = AppLanguage.locale(context)

    private fun text(id: Int): String = AppLanguage.wrap(context).getString(id)
}

/**
 * The session service is exported (Android Auto, system media controls), so a foreign controller could
 * otherwise hand us an item pointing at any URI. Only our own process may pass a ready-made item; every
 * other caller gets the item rebuilt from the catalog by `mediaId`.
 */
internal fun acceptsPrebuiltItems(callerPackage: String, ownPackage: String): Boolean = callerPackage == ownPackage

private const val SYSTEM_UI = "com.android.systemui"

private val CAR_HOST_PACKAGES = setOf(
    "com.google.android.projection.gearhead",
    "com.android.car.media",
    "com.google.android.apps.automotive.templates.host"
)

/**
 * A car host whose package name Media3 verified against the binder's uid. Any other app (even one
 * claiming a car package name without verification) never reaches the personal car tree.
 */
internal fun isVerifiedCarController(callerPackage: String, packageNameVerified: Boolean): Boolean =
    packageNameVerified && callerPackage in CAR_HOST_PACKAGES

internal fun <T> paginate(items: List<T>, page: Int, pageSize: Int): List<T> {
    if (page < 0 || pageSize <= 0) return items
    val from = page * pageSize
    if (from >= items.size) return emptyList()
    return items.subList(from, (from + pageSize).coerceAtMost(items.size))
}

/** Pure browse-tree logic, unit-tested without a session. */
internal class BrowseTree(
    private val catalog: CatalogRepository,
    private val rootTitle: String,
    private val title: (RailKind) -> String
) {
    fun root(): MediaItem = MediaItems.folder(ROOT_ID, rootTitle)

    suspend fun children(parentId: String, locale: Locale): List<MediaItem> {
        val rails = catalog.homeRails()
        if (parentId == ROOT_ID) return rails.map { MediaItems.folder(FOLDER_PREFIX + it.kind.name, title(it.kind)) }
        val kind =
            parentId.removePrefix(FOLDER_PREFIX).let { name -> RailKind.entries.firstOrNull { it.name == name } } ?: return emptyList()
        return rails.firstOrNull { it.kind == kind }?.videos.orEmpty().map { MediaItems.browsableVideo(it, locale) }
    }

    companion object {
        const val ROOT_ID = "aun:root"
        const val FOLDER_PREFIX = "aun:rail:"

        fun titleRes(kind: RailKind): Int = when (kind) {
            RailKind.CONTINUE_WATCHING -> net.alummahnow.design.R.string.aun_rail_continue
            RailKind.TRENDING -> net.alummahnow.design.R.string.aun_rail_trending
            RailKind.RECOMMENDED -> net.alummahnow.design.R.string.aun_rail_recommended
            RailKind.POPULAR -> net.alummahnow.design.R.string.aun_rail_popular
            RailKind.RECENT -> net.alummahnow.design.R.string.aun_rail_recent
            RailKind.CATEGORY -> net.alummahnow.design.R.string.aun_rail_category
        }
    }
}

internal enum class CarTab(val id: String) {
    CONTINUE_LISTENING("aun:car:continue"),
    DOWNLOADS("aun:car:downloads"),
    RECITATION("aun:car:recitation")
}

/**
 * Shallow audio-first browse tree for Android Auto (E14-S8c). The caller has already checked the car
 * host, sign-in and `listenMode`. A tab appears only when it has real content: no stand-in rails.
 * Downloads play from local files with no network call; online items use the audio stream, and a
 * server refusal stops playback instead of falling back to the video stream.
 */
@UnstableApi
internal class CarBrowseTree(
    private val catalog: CatalogRepository,
    private val downloadStore: () -> OfflineDownloadStore?,
    private val activeUserId: () -> String?,
    private val accessToken: suspend () -> String?,
    private val rootTitle: String,
    private val tabTitle: (CarTab) -> String
) {
    fun root(): MediaItem = MediaItems.folder(ROOT_ID, rootTitle)

    suspend fun children(parentId: String, locale: Locale): List<MediaItem> {
        if (parentId == ROOT_ID) {
            val rails = runCatching { catalog.homeRails() }.getOrDefault(emptyList())
            return CarTab.entries
                .filter { tabItems(it, rails, locale).isNotEmpty() }
                .map { MediaItems.folder(it.id, tabTitle(it)) }
        }
        val tab = CarTab.entries.firstOrNull { it.id == parentId } ?: return emptyList()
        val rails = if (tab == CarTab.DOWNLOADS) emptyList() else runCatching { catalog.homeRails() }.getOrDefault(emptyList())
        return tabItems(tab, rails, locale)
    }

    private fun tabItems(tab: CarTab, rails: List<net.alummahnow.core.bridge.model.Rail>, locale: Locale): List<MediaItem> =
        when (tab) {
            CarTab.DOWNLOADS -> downloads().map { MediaItems.browsableDownload(it, downloadStore()?.thumbnailFile(it), locale) }
            CarTab.CONTINUE_LISTENING ->
                rails.firstOrNull { it.kind == RailKind.CONTINUE_WATCHING }?.videos.orEmpty()
                    .map { MediaItems.browsableVideo(it, locale) }
            CarTab.RECITATION ->
                rails.flatMap { it.videos }.filter(::isRecitationCandidate).distinctBy { it.id }
                    .map { MediaItems.browsableVideo(it, locale) }
        }

    private fun downloads() = activeUserId()?.let { downloadStore()?.playableDownloads(it) }.orEmpty()

    suspend fun search(query: String, locale: Locale): List<MediaItem> {
        val needle = query.trim()
        if (needle.isEmpty()) return emptyList()
        val offlineMatches = downloads()
            .filter {
                it.title.contains(needle, ignoreCase = true) ||
                    (it.titleAr?.contains(needle, ignoreCase = true) == true) ||
                    (it.channelName?.contains(needle, ignoreCase = true) == true)
            }
            .map { MediaItems.browsableDownload(it, downloadStore()?.thumbnailFile(it), locale) }
        val onlineMatches = runCatching { catalog.search(needle, limit = 15) }
            .getOrDefault(emptyList())
            .map { MediaItems.browsableVideo(it, locale) }
        return (offlineMatches + onlineMatches).distinctBy { it.mediaId }
    }

    /** The account's local copy as a `file://` item, or null. Never touches the network. */
    fun offlineItem(mediaId: String, audioOnly: Boolean, locale: Locale): MediaItem? {
        val store = downloadStore()
        val userId = activeUserId()
        val record = if (store != null && userId != null) store.findPlayableByVideoId(userId, mediaId) else null
        val file = record?.let { store?.playableFile(it.userId, mediaId) } ?: return null
        return MediaItems.playableOffline(record, file, store?.thumbnailFile(record), audioOnly, locale)
    }

    /** Offline copy first (zero network), else the audio stream. A refusal throws; there is no video fallback. */
    suspend fun resolvePlayable(mediaId: String, locale: Locale): MediaItem {
        offlineItem(mediaId, audioOnly = true, locale)?.let { return it }
        return when (val stream = catalog.audioStream(mediaId, accessToken())) {
            is AudioStream.Refused -> throw AudioStreamRefusedException(stream)
            is AudioStream.Available -> MediaItems.playableAudio(catalog.video(mediaId), stream.url, locale)
        }
    }

    private fun isRecitationCandidate(video: VideoSummary): Boolean {
        val cat = video.category?.lowercase(Locale.ROOT).orEmpty()
        if (cat.contains("quran") || cat.contains("recitation") || cat.contains("تلاوة")) return true
        val t = video.title.fallback.lowercase(Locale.ROOT)
        return t.contains("quran") || t.contains("surah") || t.contains("recitation") || t.contains("قرآن") || t.contains("سورة")
    }

    companion object {
        const val ROOT_ID = "aun:car:root"

        fun titleRes(tab: CarTab): Int = when (tab) {
            CarTab.CONTINUE_LISTENING -> R.string.aun_car_continue
            CarTab.DOWNLOADS -> R.string.aun_car_downloads
            CarTab.RECITATION -> R.string.aun_car_recitation
        }
    }
}
