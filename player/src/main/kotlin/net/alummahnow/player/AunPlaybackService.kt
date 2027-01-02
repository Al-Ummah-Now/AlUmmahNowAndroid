package net.alummahnow.player

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.cast.CastPlayer
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.picture.PictureRenderers
import net.alummahnow.player.captions.captionedMediaSources

/**
 * Owns the one player for the app: background audio, lock-screen / notification controls (spec 13.5),
 * Chromecast (13.6) via [CastPlayer] wrapping the local ExoPlayer, plain local `file://` offline
 * playback (E14-D1), and the gated Android Auto browse tree (14.4).
 */
class AunPlaybackService : MediaLibraryService() {
    private var session: MediaLibrarySession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val deps = application as PlayerDependencies
        val exo = ExoPlayer.Builder(this, PictureRenderers(this))
            .setMediaSourceFactory(captionedMediaSources(this))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(SeekGestures.SKIP_MS)
            .setSeekForwardIncrementMs(SeekGestures.SKIP_MS)
            .build()
        val player: Player = if (deps.castEnabled) {
            runCatching { CastPlayer.Builder(this).setLocalPlayer(exo).build() }
                .onFailure { AunLog.w("player", "cast unavailable, local playback only", "error" to it.message) }
                .getOrDefault(exo)
        } else {
            exo
        }
        player.addListener(PlaybackLogger)
        player.addListener(BackToLive(player))
        // Car items from the audio stream are muxed HLS: keep the video track off while they play (E14-D5).
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                applyAudioOnlyTrackSelection(player, MediaItems.isAudioOnly(mediaItem))
            }
        })
        deps.resumeStore?.let { store ->
            player.addListener(object : Player.Listener {
                private fun save(id: String?, positionMs: Long) {
                    val userId = deps.activeUserId ?: return
                    if (id == null) return
                    // File I/O stays off the main thread.
                    ioScope.launch { store.save(userId, id, positionMs) }
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (!isPlaying) save(player.currentMediaItem?.mediaId, player.currentPosition)
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    save(mediaItem?.mediaId, player.currentPosition)
                }
            })
        }
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, deps.sessionActivityClass).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        session = MediaLibrarySession.Builder(
            this,
            player,
            LibraryCallback(
                context = this,
                catalog = deps.catalog,
                scope = scope,
                downloadStore = { deps.downloadStore },
                resumeStore = deps.resumeStore,
                listenModeEnabled = { deps.listenModeEnabled },
                activeUserId = { deps.activeUserId },
                accessToken = { deps.accessToken() }
            )
        )
            .setSessionActivity(openApp)
            .build()
            .also { player.addListener(CastEndsUnseen(it, packageName, onEnd = ::pauseAllPlayersAndStopSelf)) }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        session = null
        scope.cancel()
        ioScope.cancel()
        super.onDestroy()
    }

    internal companion object {
        /** Disables (or restores) the video track; position, speed and play state are untouched. */
        fun applyAudioOnlyTrackSelection(player: Player, audioOnly: Boolean) {
            val current = player.trackSelectionParameters
            if (current.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO) == audioOnly) return
            player.trackSelectionParameters = current.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, audioOnly)
                .build()
        }
    }

    private object PlaybackLogger : Player.Listener {
        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            AunLog.e("player", "playback error", error, "code" to error.errorCodeName)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            AunLog.i("player", "item", "id" to mediaItem?.mediaId, "reason" to reason)
        }
    }
}
