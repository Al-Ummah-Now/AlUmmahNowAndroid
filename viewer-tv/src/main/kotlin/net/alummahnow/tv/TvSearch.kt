package net.alummahnow.tv

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import java.util.Locale
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.live.LiveRepository
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.design.format.currentLocale
import net.alummahnow.feature.viewer.search.ViewerSearchScreen
import net.alummahnow.player.MediaItems

@Composable
internal fun TvSearch(
    repository: CatalogRepository,
    onBack: () -> Unit,
    onOpen: (String, String) -> Unit,
    category: String? = null,
    viewer: ViewerRepository? = null,
    onSignIn: (() -> Unit)? = null,
    isOwnChannel: (String, String?) -> Boolean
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
        isOwnChannel = isOwnChannel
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
internal fun TvSearchPlayback(repository: CatalogRepository, id: String, live: LiveRepository? = null) {
    val context = LocalContext.current
    val locale = currentLocale()
    val player = remember(id) { ExoPlayer.Builder(context).build() }
    var failed by remember(id) { mutableStateOf(false) }
    var attempt by remember(id) { mutableIntStateOf(0) }
    DisposableEffect(player) {
        onDispose { player.release() }
    }
    LaunchedEffect(player, attempt) {
        failed = false
        try {
            val item = if (live == null) {
                val video = repository.video(id)
                if (video.playUrl.isNullOrBlank()) throw CoreError.NotFound("playback")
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
    if (failed) {
        Button(onClick = { attempt++ }) { Text(stringResource(R.string.tv_retry_video)) }
    } else {
        AndroidView(
            factory = { viewContext -> tvPlayerView(viewContext, player, locale).apply { requestFocus() } },
            modifier = Modifier.fillMaxSize()
        )
    }
}

/** The TV player: Media3's stock controls, with the time text in the app's digits ([PlayerTimeText]). */
internal fun tvPlayerView(context: Context, player: Player, locale: Locale): PlayerView =
    PlayerView(PlayerTimeText.numberingContext(context, locale)).apply {
        this.player = player
        PlayerTimeText.localize(this, locale)
    }
