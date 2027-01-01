package net.alummahnow.tv

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import android.view.View
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.ui.PlayerView
import java.util.Locale
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.live.LiveRepository
import net.alummahnow.core.bridge.model.VideoCredit
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.credit
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.design.format.currentLocale
import net.alummahnow.feature.viewer.search.ViewerSearchScreen
import net.alummahnow.feature.viewer.shorts.opensAsShort
import net.alummahnow.player.MediaItems
import net.alummahnow.player.TrackOptions
import net.alummahnow.player.captions.StockViewCaptions
import net.alummahnow.player.ui.CaptionSettingsDialog
import net.alummahnow.player.ui.rememberCaptionStyleState

@Composable
internal fun TvSearch(
    repository: CatalogRepository,
    onBack: () -> Unit,
    onOpen: (String, String) -> Unit,
    category: String? = null,
    viewer: ViewerRepository? = null,
    onSignIn: (() -> Unit)? = null,
    isOwnChannel: (String, String?) -> Boolean,
    isBlocked: (String?, String?) -> Boolean = { _, _ -> false }
) {
    val context = LocalContext.current
    val locale = currentLocale()
    val recognizer = remember(context, locale) {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale.toLanguageTag())
        }.takeIf { it.resolveActivity(context.packageManager) != null }
    }
    var spoken by rememberSaveable { mutableStateOf<String?>(null) }
    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
    }
    ViewerSearchScreen(
        repository = repository,
        onBack = onBack,
        voiceQuery = spoken,
        initialCategory = category,
        focusInput = true,
        voiceAction = if (recognizer == null) {
            null
        } else {
            {
                Button(onClick = {
                    try {
                        speech.launch(recognizer)
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(context, R.string.tv_voice_unavailable, Toast.LENGTH_SHORT).show()
                    }
                }) { Text(stringResource(R.string.tv_voice_search)) }
            }
        },
        onOpen = onOpen,
        viewer = viewer,
        onSignIn = onSignIn,
        isOwnChannel = isOwnChannel,
        isBlocked = isBlocked
    )
}

@Composable
internal fun rememberTvSiteOpener(): (String, String) -> Unit {
    val context = LocalContext.current
    val locale = currentLocale()
    return remember(context, locale) {
        { path, id ->
            val url = "${BuildConfig.WEB_BASE_URL}/${locale.language}/$path/${Uri.encode(id)}"
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(context, R.string.tv_no_browser, Toast.LENGTH_SHORT).show()
            }
        }
    }
}

@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun TvSearchPlayback(
    repository: CatalogRepository,
    id: String,
    live: LiveRepository? = null,
    viewer: TvCreditViewer = TvCreditViewer(),
    /** The video, when it is read already. */
    first: VideoDetail? = null,
    /** It was not known before that the video is a Short: it opens in the Shorts player instead. */
    onShort: (VideoDetail) -> Unit = {}
) {
    val context = LocalContext.current
    val locale = currentLocale()
    val player = remember(id) { tvExoPlayer(context) }
    val captionStyle = rememberCaptionStyleState()
    var captionsOpen by remember(id) { mutableStateOf(false) }
    var failed by remember(id) { mutableStateOf(false) }
    var attempt by remember(id) { mutableIntStateOf(0) }
    var credited by remember(id) { mutableStateOf<Pair<String, VideoCredit>?>(null) }
    DisposableEffect(player) {
        onDispose { player.release() }
    }
    // Home on the remote: a TV shows no controls outside the app, so nothing sounds there. The person presses play to go on.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
    LaunchedEffect(player, attempt) {
        failed = false
        try {
            val item = if (live == null) {
                val video = first?.takeIf { it.id == id && attempt == 0 } ?: repository.video(id)
                if (first == null && video.opensAsShort) {
                    onShort(video)
                    return@LaunchedEffect
                }
                if (video.playUrl.isNullOrBlank()) throw CoreError.NotFound("playback")
                credited = video.summary.credit(locale.language)?.let { video.summary.title.resolve(locale) to it }
                MediaItems.playable(video, locale)
            } else {
                val state = live.state(id)
                val url = state.playbackUrl ?: state.vodUrl ?: throw CoreError.NotFound("live playback")
                MediaItem.fromUri(url)
            }
            player.setMediaItem(item)
            player.prepare()
        } catch (_: CoreError) {
            failed = true
        }
    }
    if (live != null) {
        // The names on a recording come with the stream itself; without them it plays all the same.
        LaunchedEffect(live, id) {
            credited = try {
                val stream = live.stream(id)
                stream.credit(locale.language)?.let { stream.title to it }
            } catch (_: CoreError) {
                null
            }
        }
    }
    if (failed) {
        Button(onClick = { attempt++ }) { Text(stringResource(R.string.tv_retry_video)) }
    } else {
        val overlay: (@Composable BoxScope.(PlayerView) -> Unit)? = credited?.let { (title, credit) ->
            { view -> TvCredit(id, title, credit, view, viewer) }
        }
        TvPlayer(player, captionStyle.style.vowelMarks, onCaptions = { captionsOpen = true }, overlay = overlay) { requestFocus() }
        if (captionsOpen) CaptionSettingsDialog(player, captionStyle, onDismiss = { captionsOpen = false })
    }
}

/** [tvPlayerView] with its captions in the font the viewer chose. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun TvPlayer(
    player: Player,
    vowelMarks: Boolean,
    onCaptions: () -> Unit,
    /** Drawn over the player: the channels of a video of two or more. */
    overlay: (@Composable BoxScope.(PlayerView) -> Unit)? = null,
    onCreated: PlayerView.() -> Unit = {}
) {
    val locale = currentLocale()
    var view by remember { mutableStateOf<PlayerView?>(null) }
    // The view outlives a video that another one replaces: its button opens the captions of the one shown.
    val openCaptions by rememberUpdatedState(onCaptions)
    Box(Modifier.fillMaxSize()) {
        AndroidView(
            factory = { context -> tvPlayerView(context, player, locale) { openCaptions() }.apply(onCreated).also { view = it } },
            modifier = Modifier.fillMaxSize(),
            // Another video in this one's place: its own player, not the closed one.
            update = { if (it.player !== player) it.player = player }
        )
        view?.let { overlay?.invoke(this, it) }
    }
    view?.let {
        CaptionsButton(player, it)
        it.subtitleView?.let { captions -> StockViewCaptions(player, captions, vowelMarks) }
    }
}

/** The captions button is there when the video has captions. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun CaptionsButton(player: Player, view: PlayerView) {
    DisposableEffect(player, view) {
        fun update(tracks: Tracks) = view.setShowSubtitleButton(TrackOptions.subtitles(tracks).size > 1)
        val listener = object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) = update(tracks)
        }
        player.addListener(listener)
        update(player.currentTracks)
        onDispose { player.removeListener(listener) }
    }
}

/**
 * The TV player: Media3's stock controls, with the time text in the app's digits ([PlayerTimeText]). The captions button
 * opens our own list, which has the font too.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun tvPlayerView(context: Context, player: Player, locale: Locale, onCaptions: () -> Unit = {}): PlayerView =
    PlayerView(PlayerTimeText.numberingContext(context, locale)).apply {
        this.player = player
        findViewById<View>(androidx.media3.ui.R.id.exo_subtitle)?.setOnClickListener { onCaptions() }
        PlayerTimeText.localize(this, locale)
        // Captions stand at the very bottom of the picture, which some TVs cut off
        subtitleView?.apply {
            val density = resources.displayMetrics.density
            setPadding((SAFE_SIDES * density).toInt(), 0, (SAFE_SIDES * density).toInt(), (SAFE_BOTTOM * density).toInt())
            // Marks under the last line reach a little below it
            clipToPadding = false
            clipChildren = false
        }
    }

/** The outer 5% of a TV picture, in dp. */
private const val SAFE_SIDES = 48
private const val SAFE_BOTTOM = 27
