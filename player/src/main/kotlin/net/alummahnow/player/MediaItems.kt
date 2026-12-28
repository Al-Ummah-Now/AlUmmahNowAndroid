package net.alummahnow.player

import android.net.Uri
import android.os.Bundle
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import java.io.File
import java.util.Locale
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.model.credit
import net.alummahnow.design.format.AunFormat
import net.alummahnow.player.offline.OfflineDownloadRecord

/** Builds Media3 items from core models. One place, so phone, TV and Android Auto behave identically. */
object MediaItems {
    const val EXTRA_CHANNEL_ID = "aun.channelId"
    const val EXTRA_AUDIO_ONLY = "aun.audioOnly"
    private const val QURAN_TRACK_PREFIX = "quran:"

    /** A caption track's id: its index in the video's list, marked when the track carries credited Quran text. */
    fun captionTrackId(index: Int, hasQuranText: Boolean): String = if (hasQuranText) "$QURAN_TRACK_PREFIX$index" else "caption:$index"

    /** The video's caption track a player format came from, by the id [captionTrackId] gave it. */
    fun captionIndex(formatId: String?): Int? = formatId?.substringAfterLast(':')?.toIntOrNull()

    fun hasQuranText(formatId: String?): Boolean = formatId?.contains(QURAN_TRACK_PREFIX) == true

    fun playable(video: VideoDetail, locale: Locale = Locale.getDefault()): MediaItem {
        val playUrl = requireNotNull(video.playUrl) { "video ${video.id} has no play URL" }
        // Only the API's default track starts on: the first one marked, never one picked by the app's language.
        val defaultIndex = video.subtitles.indexOfFirst { it.isDefault }
        val subtitles = video.subtitles.mapIndexed { index, track ->
            MediaItem.SubtitleConfiguration.Builder(track.url.toUri())
                .setId(captionTrackId(index, track.hasQuranText))
                .setMimeType(MimeTypes.TEXT_VTT)
                .setLanguage(track.language)
                .setLabel(CaptionLabels.label(track, locale.language))
                .setSelectionFlags(if (index == defaultIndex) C.SELECTION_FLAG_DEFAULT else 0)
                .build()
        }
        return MediaItem.Builder()
            .setMediaId(video.id)
            .setUri(playUrl)
            .setMimeType(MimeTypes.APPLICATION_M3U8)
            .setSubtitleConfigurations(subtitles)
            .setMediaMetadata(metadata(video.summary, locale, playable = true))
            .build()
    }

    /**
     * Audio-first item for Android Auto from `GET /api/v1/videos/:id/audio` (existing HLS only, E14-D5).
     * Marked with [EXTRA_AUDIO_ONLY] so the service disables the video track while it plays.
     * The URL may be signed: it lives only in this in-memory item, never on disk.
     */
    fun playableAudio(video: VideoDetail, audioUrl: String, locale: Locale = Locale.getDefault()): MediaItem =
        MediaItem.Builder()
            .setMediaId(video.id)
            .setUri(audioUrl)
            .setMimeType(MimeTypes.APPLICATION_M3U8)
            .setMediaMetadata(metadata(video.summary, locale, playable = true, audioOnly = true))
            .build()

    /** Playable offline item backed by a plain local progressive MP4 (`file://`, no network). */
    fun playableOffline(
        record: OfflineDownloadRecord,
        localFile: File,
        artwork: File?,
        audioOnly: Boolean,
        locale: Locale = Locale.getDefault()
    ): MediaItem =
        MediaItem.Builder()
            .setMediaId(record.videoId)
            .setUri(Uri.fromFile(localFile))
            .setMimeType(MimeTypes.VIDEO_MP4)
            .setMediaMetadata(downloadMetadata(record, artwork, locale, audioOnly))
            .build()

    /** Browsable entry for a locally downloaded item (Android Auto Downloads tab; no URL at all). */
    fun browsableDownload(record: OfflineDownloadRecord, artwork: File?, locale: Locale = Locale.getDefault()): MediaItem =
        MediaItem.Builder()
            .setMediaId(record.videoId)
            .setMediaMetadata(downloadMetadata(record, artwork, locale, audioOnly = true))
            .build()

    /** True for items the service must play with the video track disabled. */
    fun isAudioOnly(item: MediaItem?): Boolean = item?.mediaMetadata?.extras?.getBoolean(EXTRA_AUDIO_ONLY) == true

    /** A browsable/playable entry without a URI; the service resolves it on play (Android Auto). */
    fun browsableVideo(video: VideoSummary, locale: Locale = Locale.getDefault()): MediaItem =
        MediaItem.Builder().setMediaId(video.id).setMediaMetadata(metadata(video, locale, playable = true)).build()

    fun folder(id: String, title: String): MediaItem = MediaItem.Builder()
        .setMediaId(id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                .build()
        )
        .build()

    private fun downloadMetadata(record: OfflineDownloadRecord, artwork: File?, locale: Locale, audioOnly: Boolean): MediaMetadata {
        val title = LocalizedText(
            fallback = record.title,
            translations = record.titleAr?.let { mapOf("ar" to it) }.orEmpty()
        ).resolve(locale)
        return MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(record.channelName)
            .setArtworkUri(artwork?.let(Uri::fromFile))
            .setDurationMs(record.durationSeconds?.times(1000))
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(if (audioOnly) MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE else MediaMetadata.MEDIA_TYPE_VIDEO)
            .setExtras(Bundle().apply { putBoolean(EXTRA_AUDIO_ONLY, audioOnly) })
            .build()
    }

    private fun metadata(
        video: VideoSummary,
        locale: Locale,
        playable: Boolean,
        audioOnly: Boolean = false
    ): MediaMetadata =
        MediaMetadata.Builder()
            .setTitle(video.title.resolve(locale))
            .setArtist(
                video.credit(locale.language)?.let { c -> AunFormat.joinList(c.channels.map { it.name }, locale) } ?: video.channelName
            )
            .setArtworkUri(video.thumbnailUrl?.let(Uri::parse))
            .setDurationMs(video.durationSeconds?.times(1000))
            .setIsBrowsable(false)
            .setIsPlayable(playable)
            .setMediaType(if (audioOnly) MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE else MediaMetadata.MEDIA_TYPE_VIDEO)
            .setExtras(
                Bundle().apply {
                    putString(EXTRA_CHANNEL_ID, video.channelId)
                    putBoolean(EXTRA_AUDIO_ONLY, audioOnly)
                }
            )
            .build()
}
