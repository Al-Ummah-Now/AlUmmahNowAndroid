package net.alummahnow.tv

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import net.alummahnow.picture.PictureRenderers
import net.alummahnow.player.captions.captionedMediaSources

/** Every player of the TV app. As on a phone, it takes the sound from other apps, and waits while another one has it. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun tvExoPlayer(context: Context): ExoPlayer = ExoPlayer.Builder(context, PictureRenderers(context))
    .setMediaSourceFactory(captionedMediaSources(context))
    .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
    .setHandleAudioBecomingNoisy(true)
    .build()
