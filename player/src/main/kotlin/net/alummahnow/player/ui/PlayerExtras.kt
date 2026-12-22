package net.alummahnow.player.ui

import android.graphics.Rect
import net.alummahnow.core.bridge.model.AudioTrackInfo
import net.alummahnow.core.bridge.model.Chapter

/**
 * What the watch page adds around the video, as the website's player has it. Every part is optional: the live page,
 * the instant app and the tests leave them out and get the plain player.
 */
class PlayerExtras(
    /** The Next button, when there is an up-next video. */
    val onNext: (() -> Unit)? = null,
    /** Markers on the seek bar, the chapter while seeking and, briefly, the chapter that starts over the video. */
    val chapters: List<Chapter> = emptyList(),
    /** The Quran Foundation credit under Quran captions and in the Captions menu (`playerCredits`). */
    val credits: Boolean = true,
    /** "Download captions" for the shown track (by its index in the video's tracks), when `viewerCaptionDownload` is on. */
    val captionDownloadUrl: ((Int) -> String?)? = null,
    /** The video's audio tracks from the API: their names, kinds and the creator's order in the picker. */
    val audioTracks: List<AudioTrackInfo> = emptyList(),
    /** Where playback resumed (ms): "Start from beginning" shows until the viewer has played on past it. */
    val resumedAtMs: Long? = null,
    /** What shows when the video ends; null keeps the last frame with the play button. */
    val endScreen: EndScreenModel? = null,
    /** "Report a problem" on the error screen. */
    val onReportProblem: (() -> Unit)? = null,
    /** The Autoplay switch in the player's top bar. */
    val autoplay: AutoplayToggle? = null,
    /** Opens a link the player offers (the Quran credit, a captions file). */
    val onOpenUrl: ((String) -> Unit)? = null
)

/** The small window, as the app offers it: the button's action, and the player's place in the app window for the animation. */
class PlayerPictureInPicture(val onEnter: () -> Unit, val onPlayerBounds: (Rect) -> Unit)

class AutoplayToggle(val on: Boolean, val onChange: (Boolean) -> Unit)

/** A video the end screen offers. */
class EndCard(val id: String, val title: String, val channel: String?, val thumbnailUrl: String?, val play: () -> Unit)

/**
 * The end screen, as the website's `EndScreen`: [upNext] with a countdown of [autoAdvanceSeconds] (0 when Autoplay is
 * off), Play now, Watch again and Cancel; without an up-next, Watch again. [suggestions] are the "More videos".
 */
class EndScreenModel(
    val upNext: EndCard?,
    val suggestions: List<EndCard>,
    val autoAdvanceSeconds: Int,
    val onReplay: () -> Unit
)

/** The chapter playing at [positionMs], by index, or null before the first chapter or without chapters. */
internal fun chapterIndexAt(chapters: List<Chapter>, positionMs: Long): Int? {
    val seconds = positionMs / MS_PER_SECOND
    val index = chapters.indexOfLast { it.startSeconds <= seconds }
    return index.takeIf { it >= 0 }
}

internal const val MS_PER_SECOND = 1000.0
