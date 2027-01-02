package net.alummahnow.feature.collaborations

import android.util.Base64
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import net.alummahnow.core.bridge.studio.CollaborationPreview
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.isolate
import net.alummahnow.picture.PictureRenderers

/**
 * Plays an invitation's video with the platform player's own controls. It counts no view and keeps no watch progress:
 * the video may still be private. [captions] is the text of each track, read with the person's token.
 */
@OptIn(UnstableApi::class)
@Composable
fun PreviewPlayer(preview: CollaborationPreview, captions: Map<String, String>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val language = currentLocale().language
    val player = remember(preview) {
        val audio = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()
        ExoPlayer.Builder(context, PictureRenderers(context))
            .setAudioAttributes(audio, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                setMediaItem(mediaItem(preview, captions, language))
                prepare()
            }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
    DisposableEffect(player) { onDispose { player.release() } }
    AndroidView(
        factory = { PlayerView(it).apply { setShowSubtitleButton(captions.isNotEmpty()) } },
        modifier = modifier.fillMaxSize().testTag("collab-player"),
        update = { view ->
            if (view.player === player) return@AndroidView
            view.player = player
            // Media3 lays every caption line out from left to right: isolated, a line keeps its own direction.
            player.addListener(object : Player.Listener {
                override fun onCues(cueGroup: CueGroup) {
                    view.subtitleView?.setCues(cueGroup.cues.map(::ownDirection))
                }
            })
        },
        onRelease = { it.player = null }
    )
}

@OptIn(UnstableApi::class)
private fun ownDirection(cue: Cue): Cue {
    val text = cue.text ?: return cue
    return cue.buildUpon().setText(text.toString().lines().joinToString("\n", transform = ::isolate)).build()
}

private fun mediaItem(preview: CollaborationPreview, captions: Map<String, String>, language: String): MediaItem {
    val tracks = preview.captions.mapNotNull { track ->
        val text = captions[track.language] ?: return@mapNotNull null
        val data = Base64.encodeToString(text.toByteArray(), Base64.NO_WRAP)
        MediaItem.SubtitleConfiguration.Builder("data:${MimeTypes.TEXT_VTT};base64,$data".toUri())
            .setMimeType(MimeTypes.TEXT_VTT)
            .setLanguage(track.language)
            .setLabel(track.labelLocalized[language] ?: track.label)
            .setSelectionFlags(if (track.isDefault) C.SELECTION_FLAG_DEFAULT else 0)
            .build()
    }
    return MediaItem.Builder().setUri(preview.playUrl).setSubtitleConfigurations(tracks).build()
}
