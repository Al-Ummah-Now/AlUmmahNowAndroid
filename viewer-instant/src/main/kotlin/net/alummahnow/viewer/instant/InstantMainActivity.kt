package net.alummahnow.viewer.instant

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import java.util.Locale
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.links.AppLink
import net.alummahnow.core.bridge.links.AppLinkParser
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.credit
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.components.ChannelCreditBlock
import net.alummahnow.design.components.CreditChannel
import net.alummahnow.design.components.ErrorState
import net.alummahnow.design.components.FullScreenLoading
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.isolate
import net.alummahnow.design.language.AppLanguage
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.enableThemedEdgeToEdge
import net.alummahnow.picture.PictureRenderers
import net.alummahnow.player.MediaItems
import net.alummahnow.player.captions.captionedMediaSources
import net.alummahnow.player.ui.AunVideoPlayer

/** Resolved target for the Google Play Instant experience (`E22-D8`). */
data class InstantInvocation(
    val videoId: String,
    val startSeconds: Long? = null,
    val lang: String? = null
) {
    companion object {
        fun resolve(url: String?, webHost: String, shortLinkHost: String): InstantInvocation? {
            if (url.isNullOrBlank()) return null
            val parsed = AppLinkParser.parseInvocation(url, webHost, shortLinkHost) ?: return null
            val videoId = when (val link = parsed.link) {
                is AppLink.Video -> link.id
                is AppLink.Short -> link.id
                else -> return null
            }
            return InstantInvocation(videoId = videoId, startSeconds = parsed.startSeconds, lang = parsed.lang)
        }

        /** Kids-category videos hide external store/install prompts (`Epic 20` / `E22 §9.3`). */
        fun isKidsSafeOnly(video: VideoDetail): Boolean = video.summary.category == "islamic_kids"
    }
}

/** What the instant screen shows for one link. */
sealed interface InstantState {
    data object NoLink : InstantState
    data object Loading : InstantState

    /** [network]: a connection problem (retry helps), else the video is gone or private. */
    data class Failed(val network: Boolean) : InstantState

    /** The video exists but has nothing to play yet (still processing, or a live stream not started). */
    data class NotPlayable(val video: VideoDetail) : InstantState
    data class Playable(val video: VideoDetail) : InstantState

    companion object {
        fun of(video: VideoDetail): InstantState =
            if (video.isReady && !video.playUrl.isNullOrBlank()) Playable(video) else NotPlayable(video)

        fun of(error: Throwable): InstantState = Failed(network = error is CoreError.Network)
    }
}

class InstantMainActivity : ComponentActivity() {
    private val invocationState = mutableStateOf<InstantInvocation?>(null)

    /** The device's main language; a link's own language still comes first ([LinkLanguage]). */
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLanguage.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableThemedEdgeToEdge()
        val catalog = TemporaryCatalogRepository(BuildConfig.API_BASE_URL)
        invocationState.value = InstantInvocation.resolve(intent?.data?.toString(), BuildConfig.WEB_HOST, BuildConfig.SHORT_LINK_HOST)
        setContent {
            AunTheme {
                LinkLanguage(invocationState.value?.lang) {
                    InstantWatchScreen(
                        catalog = catalog,
                        invocation = invocationState.value,
                        onInstallFullApp = ::promptInstallFullApp,
                        onFullscreen = ::setFullscreen
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        invocationState.value = InstantInvocation.resolve(intent.data?.toString(), BuildConfig.WEB_HOST, BuildConfig.SHORT_LINK_HOST)
    }

    private fun promptInstallFullApp() {
        val marketUri = Uri.parse("market://details?id=$packageName")
        val webUri = Uri.parse("https://play.google.com/store/apps/details?id=$packageName")
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, marketUri)) }
            .recoverCatching { startActivity(Intent(Intent.ACTION_VIEW, webUri)) }
    }

    private fun setFullscreen(fullscreen: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (fullscreen) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
}

/**
 * The link's `?lang=` (or `/ar/…` path) for this screen: an instant app has no language setting of its own, so the
 * sharer's page language is the best guess. Without one, the device language is used.
 */
@Composable
private fun LinkLanguage(lang: String?, content: @Composable () -> Unit) {
    if (lang == null) {
        content()
        return
    }
    val base = LocalConfiguration.current
    val context = LocalContext.current
    val config = remember(base, lang) { Configuration(base).apply { setLocale(Locale.forLanguageTag(lang)) } }
    val localized = remember(context, config) { context.createConfigurationContext(config) }
    CompositionLocalProvider(
        LocalConfiguration provides config,
        LocalResources provides localized.resources,
        LocalLayoutDirection provides if (lang == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr,
        content = content
    )
}

@Composable
private fun InstantWatchScreen(
    catalog: CatalogRepository,
    invocation: InstantInvocation?,
    onInstallFullApp: () -> Unit,
    onFullscreen: (Boolean) -> Unit
) {
    var attempt by remember(invocation) { mutableIntStateOf(0) }
    var state by remember(invocation) {
        mutableStateOf<InstantState>(
            if (invocation ==
                null
            ) {
                InstantState.NoLink
            } else {
                InstantState.Loading
            }
        )
    }

    LaunchedEffect(invocation, attempt) {
        val target = invocation ?: return@LaunchedEffect
        state = InstantState.Loading
        state = runCatching { catalog.video(target.videoId) }.fold({ InstantState.of(it) }, { InstantState.of(it) })
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        when (val s = state) {
            InstantState.NoLink -> CenteredMessage(stringResource(DesignR.string.aun_error_not_found))
            InstantState.Loading -> FullScreenLoading()
            // A failed load never shows the store prompt: the video could be a Kids one.
            is InstantState.Failed -> if (s.network) {
                ErrorState(stringResource(DesignR.string.aun_error_network), onRetry = { attempt += 1 })
            } else {
                CenteredMessage(stringResource(DesignR.string.aun_error_not_found))
            }
            is InstantState.NotPlayable -> VideoPage(s.video, player = null, onInstallFullApp, isFullscreen = false, onToggleFullscreen = {
            })
            is InstantState.Playable -> PlayableVideo(s.video, invocation?.startSeconds, onInstallFullApp, onFullscreen)
        }
    }
}

@Composable
private fun CenteredMessage(text: String) {
    Box(Modifier.fillMaxSize().padding(FanousTokens.Spacing.xxl), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
internal fun instantPlayer(context: Context): ExoPlayer =
    ExoPlayer.Builder(context, PictureRenderers(context)).setMediaSourceFactory(captionedMediaSources(context)).build()

@Composable
private fun PlayableVideo(video: VideoDetail, startSeconds: Long?, onInstallFullApp: () -> Unit, onFullscreen: (Boolean) -> Unit) {
    val context = LocalContext.current
    val locale = currentLocale()
    val player = remember(video.id) {
        instantPlayer(context).apply {
            val item = MediaItems.playable(video, locale)
            val startMs = startSeconds?.takeIf { it > 0 && !video.isShort }?.times(MS_PER_SECOND)
            if (startMs != null) setMediaItem(item, startMs) else setMediaItem(item)
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    // Leaving the screen (home, another app, screen off) stops the sound; the person presses play to go on.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(fullscreen) { onFullscreen(fullscreen) }
    BackHandler(enabled = fullscreen) { fullscreen = false }
    DisposableEffect(Unit) { onDispose { onFullscreen(false) } }
    VideoPage(video, player, onInstallFullApp, fullscreen, onToggleFullscreen = { fullscreen = !fullscreen })
}

@Composable
private fun VideoPage(
    video: VideoDetail,
    player: ExoPlayer?,
    onInstallFullApp: () -> Unit,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit
) {
    val locale = currentLocale()
    if (player != null && isFullscreen) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AunVideoPlayer(
                player,
                isFullscreen = true,
                onToggleFullscreen = onToggleFullscreen,
                modifier = Modifier.fillMaxSize(),
                showCast = false
            )
        }
        return
    }
    Column(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg)
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black), contentAlignment = Alignment.Center) {
            if (player != null) {
                AunVideoPlayer(
                    player = player,
                    isFullscreen = false,
                    onToggleFullscreen = onToggleFullscreen,
                    controlsInitiallyVisible = true,
                    modifier = Modifier.fillMaxSize(),
                    showCast = false,
                    poster = video.summary.thumbnailUrl
                )
            } else {
                Text(
                    stringResource(DesignR.string.aun_instant_not_ready),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(FanousTokens.Spacing.lg)
                )
            }
        }
        Column(
            Modifier.padding(horizontal = FanousTokens.Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
        ) {
            Text(
                video.summary.title.resolve(locale),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() }
            )
            val credit = video.summary.credit(locale.language)
            if (credit != null) {
                ChannelCreditBlock(credit.channels.map { CreditChannel(it.name, it.avatarUrl) }, button = null, onOpen = null)
            }
            video.summary.channelName?.takeIf { it.isNotBlank() && credit == null }?.let { channelName ->
                Text(
                    isolate(channelName),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!InstantInvocation.isKidsSafeOnly(video)) {
                Button(
                    onClick = onInstallFullApp,
                    modifier = Modifier.fillMaxWidth().padding(top = FanousTokens.Spacing.sm)
                ) {
                    Text(stringResource(DesignR.string.aun_instant_install_app))
                }
            }
        }
    }
}

private const val MS_PER_SECOND = 1_000L
