package net.alummahnow.player

import androidx.media3.common.C
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import net.alummahnow.player.captions.CaptionVowelMarks

/** A selectable video quality. [height] null means Auto (adaptive). */
data class QualityOption(val height: Int?, val groupIndex: Int = -1, val trackIndex: Int = -1) {
    val isAuto: Boolean get() = height == null
}

/** A subtitle choice. [language] null means Off; [label] tells a language's own and automatic captions apart. */
data class SubtitleOption(val language: String?, val label: String?)

/** An audio track the stream offers: one per audio group, in the stream's order. */
data class AudioOption(val groupIndex: Int, val language: String?, val label: String?)

/** Playback speeds offered in the UI, as the website's player: 0.25× to 2× in 0.25 steps, pitch-corrected by ExoPlayer. */
val PlaybackSpeeds: List<Float> = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

object TrackOptions {
    /** Auto first, then distinct heights, highest first. */
    fun qualities(tracks: Tracks): List<QualityOption> {
        val options = mutableListOf<QualityOption>()
        tracks.groups.forEachIndexed { g, group ->
            if (group.type != C.TRACK_TYPE_VIDEO) return@forEachIndexed
            for (t in 0 until group.length) {
                val height = group.getTrackFormat(t).height
                if (height > 0 && group.isTrackSupported(t)) options += QualityOption(height, g, t)
            }
        }
        return listOf(QualityOption(null)) + options.distinctBy { it.height }.sortedByDescending { it.height }
    }

    /** The quality currently forced by an override, or Auto. */
    fun selectedQuality(params: TrackSelectionParameters, tracks: Tracks): QualityOption {
        val height = tracks.groups
            .filter { it.type == C.TRACK_TYPE_VIDEO }
            .firstNotNullOfOrNull { group ->
                params.overrides[group.mediaTrackGroup]?.trackIndices?.singleOrNull()?.let { group.getTrackFormat(it).height }
            }
        return QualityOption(height)
    }

    fun applyQuality(params: TrackSelectionParameters, tracks: Tracks, option: QualityOption): TrackSelectionParameters {
        val builder = params.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        if (!option.isAuto) {
            val group = tracks.groups.getOrNull(option.groupIndex) ?: return builder.build()
            builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
        }
        return builder.build()
    }

    /** The stream's audio tracks, or none when there is only one. */
    fun audios(tracks: Tracks): List<AudioOption> {
        val options = tracks.groups.mapIndexedNotNull { g, group ->
            if (group.type != C.TRACK_TYPE_AUDIO || group.length == 0) return@mapIndexedNotNull null
            val format = group.getTrackFormat(0)
            AudioOption(g, format.language, format.label)
        }
        return if (options.size > 1) options else emptyList()
    }

    fun selectedAudio(tracks: Tracks): Int? = tracks.groups.indexOfFirst {
        it.type == C.TRACK_TYPE_AUDIO && it.isSelected
    }.takeIf { it >= 0 }

    fun applyAudio(params: TrackSelectionParameters, tracks: Tracks, option: AudioOption): TrackSelectionParameters {
        val group = tracks.groups.getOrNull(option.groupIndex) ?: return params
        return params.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
            .build()
    }

    /** The video's caption track (by its index in [net.alummahnow.core.bridge.model.VideoDetail.subtitles]) now shown. */
    fun selectedCaptionIndex(params: TrackSelectionParameters, tracks: Tracks): Int? {
        if (C.TRACK_TYPE_TEXT in params.disabledTrackTypes) return null
        val selected = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_TEXT && it.isSelected } ?: return null
        val format = (0 until selected.length).firstOrNull { selected.isTrackSelected(it) }?.let { selected.getTrackFormat(it) }
        return MediaItems.captionIndex(format?.id)
    }

    /** Off first, then the tracks in the server's order: a language can have the creator's captions and the automatic ones. */
    fun subtitles(tracks: Tracks): List<SubtitleOption> {
        val languages = tracks.groups
            .filter { it.type == C.TRACK_TYPE_TEXT }
            .flatMap { group -> (0 until group.length).map { group.getTrackFormat(it) } }
            .mapNotNull { f -> f.language?.let { SubtitleOption(it, f.label) } }
            .distinct()
        return listOf(SubtitleOption(null, null)) + languages
    }

    /** The video has Arabic captions, the only ones the vowel marks font draws. */
    fun hasArabicCaptions(tracks: Tracks): Boolean = tracks.groups.any { group ->
        group.type == C.TRACK_TYPE_TEXT &&
            (0 until group.length).any { CaptionVowelMarks.isArabic(group.getTrackFormat(it).language) }
    }

    fun selectedSubtitle(params: TrackSelectionParameters, tracks: Tracks): SubtitleOption {
        if (C.TRACK_TYPE_TEXT in params.disabledTrackTypes) return SubtitleOption(null, null)
        val selected = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_TEXT && it.isSelected } ?: return SubtitleOption(null, null)
        val format = (0 until selected.length).firstOrNull { selected.isTrackSelected(it) }?.let { selected.getTrackFormat(it) }
        return SubtitleOption(format?.language, format?.label)
    }

    /**
     * For a video that is loaded now: only the API's default caption track starts on (the website's rule), with no
     * language preference from the app, and no override or Off carried over from the last video.
     */
    fun forNewVideo(params: TrackSelectionParameters): TrackSelectionParameters = params.buildUpon()
        .setPreferredTextLanguage(null)
        .clearOverridesOfType(C.TRACK_TYPE_TEXT)
        .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
        .build()

    /** The player's captions button: off when they are on; else [last], when this video has it, or its first captions. */
    fun toggleSubtitle(params: TrackSelectionParameters, tracks: Tracks, last: SubtitleOption?): TrackSelectionParameters {
        val options = subtitles(tracks)
        val next = if (selectedSubtitle(params, tracks).language != null) {
            options.first()
        } else {
            last?.takeIf { it in options } ?: options.getOrNull(1) ?: return params
        }
        return applySubtitle(params, tracks, next)
    }

    /** The language is kept as the preference for the next video; the override picks this very track in this one. */
    fun applySubtitle(params: TrackSelectionParameters, tracks: Tracks, option: SubtitleOption): TrackSelectionParameters {
        val builder = params.buildUpon().clearOverridesOfType(C.TRACK_TYPE_TEXT)
        if (option.language == null) return builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setPreferredTextLanguage(option.language)
        tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.forEach { group ->
            val index = (0 until group.length).firstOrNull {
                val format = group.getTrackFormat(it)
                format.language == option.language && format.label == option.label
            }
            if (index != null) return builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index)).build()
        }
        return builder.build()
    }
}
