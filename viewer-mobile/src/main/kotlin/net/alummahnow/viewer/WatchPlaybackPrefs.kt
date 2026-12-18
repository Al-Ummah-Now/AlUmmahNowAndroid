package net.alummahnow.viewer

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.feature.watch.SavedPosition
import net.alummahnow.feature.watch.SavedPositions
import net.alummahnow.player.ResumeRules
import org.json.JSONObject

/**
 * Where a guest stopped in each video, kept on the device as the website keeps it for signed-out viewers: the 50 most
 * recent videos, each for at most 90 days. A signed-in viewer's position is the account's, on the server.
 */
class DeviceWatchProgress(private val prefs: SharedPreferences, private val nowMs: () -> Long = System::currentTimeMillis) {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences("aun_watch_progress", Context.MODE_PRIVATE))

    @Synchronized
    fun save(videoId: String, positionSeconds: Double, durationSeconds: Double) {
        val entries = read().filterKeys { it != videoId }.toMutableMap()
        entries[videoId] = Entry(positionSeconds, durationSeconds, nowMs())
        write(entries)
    }

    @Synchronized
    fun load(videoId: String): SavedPosition? = read()[videoId]?.let {
        SavedPosition(it.position, it.duration, completed = it.duration > 0 && it.position / it.duration > COMPLETED_RATIO)
    }

    @Synchronized
    fun clear() = prefs.edit().remove(KEY).apply()

    private fun read(): Map<String, Entry> {
        val raw = prefs.getString(KEY, null) ?: return emptyMap()
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        val cutoff = nowMs() - RETENTION_MS
        return root.keys().asSequence().mapNotNull { id ->
            val o = root.optJSONObject(id) ?: return@mapNotNull null
            val at = o.optLong("at")
            if (at < cutoff) null else id to Entry(o.optDouble("position"), o.optDouble("duration"), at)
        }.toMap()
    }

    private fun write(entries: Map<String, Entry>) {
        val kept = entries.entries.sortedByDescending { it.value.at }.take(MAX_ENTRIES)
        val root = JSONObject()
        kept.forEach { (id, e) -> root.put(id, JSONObject().put("position", e.position).put("duration", e.duration).put("at", e.at)) }
        prefs.edit().putString(KEY, root.toString()).apply()
    }

    private data class Entry(val position: Double, val duration: Double, val at: Long)

    private companion object {
        const val KEY = "entries"
        const val MAX_ENTRIES = 50
        const val RETENTION_MS = 90L * 24 * 60 * 60 * 1000
        const val COMPLETED_RATIO = 0.9
    }
}

/** The watch page's saved position: the account's when signed in, the device's for a guest. */
internal fun savedPositions(repository: ViewerRepository?, signedIn: Boolean, device: DeviceWatchProgress?): SavedPositions =
    SavedPositions { videoId ->
        if (signedIn && repository != null) {
            repository.savedProgress(videoId)?.let { SavedPosition(it.positionSeconds, it.durationSeconds, it.completed) }
        } else {
            device?.load(videoId)
        }
    }

/**
 * The Autoplay next switch: on by default and kept on the device; for a signed-in viewer it is the account's
 * (`/api/profile/playback`), read when they sign in and saved on every change, as the website's `useAutoplaySetting`.
 */
class AutoplayPreference(private val prefs: SharedPreferences, private val scope: CoroutineScope) {
    constructor(context: Context, scope: CoroutineScope) :
        this(context.applicationContext.getSharedPreferences("aun_playback", Context.MODE_PRIVATE), scope)

    private val state = MutableStateFlow(prefs.getBoolean(KEY, true))
    val on: StateFlow<Boolean> = state.asStateFlow()

    private var repository: ViewerRepository? = null

    /** The signed-in account's repository, or null for a guest: the account's switch then replaces the device's. */
    fun attach(repository: ViewerRepository?) {
        this.repository = repository
        if (repository == null) return
        scope.launch {
            runCatching { repository.autoplayNext() }
                .onSuccess { saved -> if (saved != null && this@AutoplayPreference.repository === repository) store(saved) }
                .onFailure { AunLog.w("viewer", "autoplay setting not read", "type" to it.javaClass.simpleName) }
        }
    }

    fun set(on: Boolean) {
        store(on)
        val repo = repository ?: return
        scope.launch {
            runCatching { repo.setAutoplayNext(on) }
                .onFailure { AunLog.w("viewer", "autoplay setting not saved", "type" to it.javaClass.simpleName) }
        }
    }

    private fun store(on: Boolean) {
        state.value = on
        prefs.edit().putBoolean(KEY, on).apply()
    }

    private companion object {
        const val KEY = "autoplayNext"
    }
}

/**
 * Records how far the viewer got in [videoId], as the website's watch progress: nothing until
 * [ResumeRules.MIN_WATCHED_SECONDS] of real playback in this page, then every [ResumeRules.SAVE_INTERVAL_MS] while it
 * plays and on pause, seek, end and leaving. Signed in, to the account's history (a paused history is skipped by the
 * server); a guest, on the device. Shorts and live streams are never resumed, so nothing is kept for them.
 */
@Composable
internal fun RecordWatchProgress(
    repository: ViewerRepository?,
    signedIn: Boolean,
    device: DeviceWatchProgress?,
    player: Player?,
    videoId: String,
    resumable: Boolean,
    appScope: CoroutineScope?
) {
    if (player == null) return
    val account = repository.takeIf { signedIn }
    // The last record runs as the page closes: on the app's scope, which outlives this screen.
    val scope = appScope ?: rememberCoroutineScope()
    val tracker = remembered(videoId)
    fun record() {
        if (player.currentMediaItem?.mediaId != videoId || !ResumeRules.hasWatchedEnough(tracker.watchedSeconds)) return
        val position = player.currentPosition / MS_PER_S
        val duration = player.duration.takeIf { it > 0 }?.div(MS_PER_S) ?: return
        if (account != null) {
            scope.launch {
                runCatching { account.recordProgress(videoId, position.toLong(), duration.toLong()) }
                    .onFailure { AunLog.w("viewer", "progress not recorded", "type" to it.javaClass.simpleName) }
            }
        } else if (resumable) {
            device?.save(videoId, position, duration)
        }
    }
    DisposableEffect(player, videoId) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isPlaying) record()
            }

            override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) record()
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) record()
            }
        }
        player.addListener(listener)
        onDispose {
            record()
            player.removeListener(listener)
        }
    }
    LaunchedEffect(player, videoId) {
        var lastSaved = 0L
        var previous: Double? = null
        while (true) {
            delay(TICK_MS)
            if (player.currentMediaItem?.mediaId != videoId) continue
            val now = player.currentPosition / MS_PER_S
            // Only real playback counts, never a seek: the step is capped by the speed it plays at.
            if (player.isPlaying) {
                tracker.watchedSeconds +=
                    ResumeRules.playbackStep(previous, now, ResumeRules.MAX_PLAYBACK_STEP_SECONDS * player.playbackParameters.speed)
            }
            previous = now
            lastSaved += TICK_MS
            if (player.isPlaying && lastSaved >= ResumeRules.SAVE_INTERVAL_MS) {
                lastSaved = 0L
                record()
            }
        }
    }
}

private class WatchTracker {
    var watchedSeconds = 0.0
}

@Composable
private fun remembered(videoId: String): WatchTracker = androidx.compose.runtime.remember(videoId) { WatchTracker() }

private const val MS_PER_S = 1_000.0
private const val TICK_MS = 250L
