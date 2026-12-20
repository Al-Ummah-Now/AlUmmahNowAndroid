package net.alummahnow.tv

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.AunClient
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.live.HttpLiveRepository
import net.alummahnow.core.bridge.live.LiveRepository
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.studio.StudioAccount
import net.alummahnow.core.bridge.telemetry.CoreTelemetryService
import net.alummahnow.core.bridge.telemetry.TelemetryConsent
import net.alummahnow.core.bridge.theme.HttpSiteThemeService
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.PrefsSiteThemeCache
import net.alummahnow.design.theme.SiteThemeStore
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.design.theme.rememberSiteTheme
import net.alummahnow.fanous.FanousThemeId
import net.alummahnow.feature.home.rememberVideoFeed
import net.alummahnow.feature.home.videoFeed
import net.alummahnow.feature.viewer.R as ViewerR
import net.alummahnow.feature.viewer.discovery.PublicChannelScreen
import net.alummahnow.feature.viewer.discovery.PublicPlaylistScreen
import net.alummahnow.feature.viewer.explore.ExploreScreen
import net.alummahnow.feature.viewer.islamic.IslamicExperience
import net.alummahnow.feature.viewer.islamic.RamadanRail
import net.alummahnow.feature.viewer.islamic.SalahOverlay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val initialEnabled = prefs.getBoolean(KEY_TELEMETRY, false)
        val telemetry = CoreTelemetryService.createOrNull(
            appVersion = BuildConfig.VERSION_NAME,
            deviceClass = "tv",
            videosApiBaseUrl = BuildConfig.API_BASE_URL,
            userAgent = "AlUmmahNow-TV-Android/${BuildConfig.VERSION_NAME}",
            clientHeader = AunClient.value("tv", BuildConfig.VERSION_NAME),
            bufferPath = File(applicationContext.noBackupFilesDir, "tv-telemetry-buffer.json").absolutePath,
            initialEnabled = initialEnabled
        )
        CoreTelemetryService.installUncaughtExceptionHandler(telemetry)
        val catalog = TemporaryCatalogRepository(BuildConfig.API_BASE_URL)
        // The site theme an admin picks, the one the websites show (admin-api `GET /public/site-theme`)
        val siteTheme =
            SiteThemeStore(HttpSiteThemeService(BuildConfig.ADMIN_API_BASE_URL)::siteTheme, PrefsSiteThemeCache(applicationContext))
        val account = runCatching { CoreTvViewerAccount(applicationContext, catalog) }
            .onFailure { AunLog.w("tv-account", "account storage unavailable", "error" to it.javaClass.simpleName) }
            .getOrNull()
        setContent {
            var telemetryEnabled by rememberSaveable { mutableStateOf(initialEnabled) }
            LaunchedEffect(telemetryEnabled) {
                if (telemetryEnabled) telemetry.flush()
            }
            DisposableEffect(Unit) {
                onDispose { telemetry.persist() }
            }
            TvApp(
                site = rememberSiteTheme(siteTheme),
                telemetryEnabled = telemetryEnabled,
                catalog = catalog,
                account = account,
                live = remember { HttpLiveRepository(BuildConfig.API_BASE_URL) },
                onToggleTelemetry = {
                    val next = !telemetryEnabled
                    if (next) {
                        if (telemetry.setConsent(TelemetryConsent.FULL) && prefs.edit().putBoolean(KEY_TELEMETRY, true).commit()) {
                            telemetryEnabled = true
                        } else {
                            telemetry.setConsent(TelemetryConsent.OFF)
                            prefs.edit().putBoolean(KEY_TELEMETRY, false).commit()
                            telemetryEnabled = false
                        }
                    } else {
                        telemetry.setConsent(TelemetryConsent.OFF)
                        if (prefs.edit().putBoolean(KEY_TELEMETRY, false).commit()) {
                            telemetryEnabled = false
                        }
                    }
                }
            )
        }
    }

    companion object {
        private const val PREFS_NAME = "aun_tv_prefs"
        private const val KEY_TELEMETRY = "telemetry_enabled"
    }
}

/** The TV app's root screen, also used by the store screenshot tests. */
@Composable
internal fun TvApp(
    mode: ThemeMode? = null,
    site: FanousThemeId = FanousThemeId.FALLBACK,
    telemetryEnabled: Boolean = false,
    onToggleTelemetry: (() -> Unit)? = null,
    catalog: CatalogRepository? = null,
    live: LiveRepository? = null,
    account: TvViewerAccount? = null,
    /** The viewer's Islamic features (E21); null: none of them show. */
    islamic: IslamicExperience? = null
) {
    var screen by rememberSaveable { mutableStateOf(TvScreen.Home) }
    var videoId by rememberSaveable { mutableStateOf<String?>(null) }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var parentScreen by rememberSaveable { mutableStateOf(TvScreen.Search) }
    var searchParent by rememberSaveable { mutableStateOf(TvScreen.Home) }
    var signInOrigin by rememberSaveable { mutableStateOf(TvScreen.Settings) }
    var collectionParent by rememberSaveable { mutableStateOf(TvScreen.Home) }
    var collections by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var liveVideo by rememberSaveable { mutableStateOf(false) }
    var personalPlaylistId by rememberSaveable { mutableStateOf<String?>(null) }
    /** The video screen's player, for the salah card's buttons. */
    var tvPlayer by remember { mutableStateOf<Player?>(null) }
    val activeAccount by (account?.active ?: remember { MutableStateFlow<StudioAccount?>(null) }).collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val currentUser = activeAccount?.takeUnless { it.needsReauth }?.userId
    val accountContent = remember(account, currentUser) {
        if (account == null || currentUser == null) {
            null
        } else {
            runCatching { account.open(currentUser) }
                .onFailure { AunLog.w("tv-account", "account client unavailable", "error" to it.javaClass.simpleName) }
                .getOrNull()
        }
    }
    DisposableEffect(accountContent) {
        onDispose { accountContent?.close?.invoke() }
    }
    LaunchedEffect(currentUser, screen) {
        if (currentUser != null && screen == TvScreen.SignIn) {
            screen = if (signInOrigin == TvScreen.Settings) TvScreen.Home else signInOrigin
        }
        if (accountContent == null && screen in ACCOUNT_SCREENS) screen = TvScreen.Home
    }
    val discoverySignIn: (() -> Unit)? = if (account == null) {
        null
    } else {
        {
            signInOrigin = screen
            screen = TvScreen.SignIn
        }
    }
    val openSite = rememberTvSiteOpener()
    fun openCollection(type: String, id: String) {
        if (screen != TvScreen.Collection) {
            collectionParent = screen
            collections = arrayListOf()
        }
        collections = ArrayList(collections + "$type:$id")
        screen = TvScreen.Collection
    }
    fun backCollection() {
        collections = ArrayList(collections.dropLast(1))
        if (collections.isEmpty()) screen = collectionParent
    }
    fun playVideo(id: String, isLive: Boolean = false) {
        videoId = id
        liveVideo = isLive
        parentScreen = screen
        screen = TvScreen.Video
    }
    fun openItem(type: String, id: String) {
        when (type) {
            "video", "short" -> playVideo(id)
            "live" -> if (live != null) playVideo(id, isLive = true) else openSite("live", id)
            "channel", "playlist" -> openCollection(type, id)
            else -> openSite("post", id)
        }
    }
    BackHandler(screen != TvScreen.Home) {
        if (screen == TvScreen.Collection) {
            backCollection()
        } else {
            screen = when (screen) {
                TvScreen.Support, TvScreen.IslamicSettings -> TvScreen.Settings
                TvScreen.Video -> parentScreen
                TvScreen.Search -> searchParent
                TvScreen.SignIn -> signInOrigin
                TvScreen.ManagePlaylistVideos -> TvScreen.ManagePlaylists
                else -> TvScreen.Home
            }
        }
    }
    AunTheme(mode = mode, site = site) {
        Surface(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                Column(
                    Modifier.safeDrawingPadding().padding(horizontal = 48.dp, vertical = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp)
                ) {
                    when (screen) {
                        TvScreen.Home -> {
                            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge)
                            if (catalog != null) {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    TvAction(stringResource(R.string.tv_search), initialFocus = true) {
                                        category = null
                                        searchParent = TvScreen.Home
                                        screen = TvScreen.Search
                                    }
                                    TvAction(stringResource(ViewerR.string.explore_title)) { screen = TvScreen.Explore }
                                    TvAction(stringResource(ViewerR.string.collection_shorts)) { screen = TvScreen.Shorts }
                                    TvAction(stringResource(R.string.settings)) { screen = TvScreen.Settings }
                                }
                                if (accountContent != null) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        TvAction(stringResource(ViewerR.string.viewer_manage_playlists)) { screen = TvScreen.ManagePlaylists }
                                        TvAction(stringResource(R.string.tv_subscriptions)) { screen = TvScreen.Subscriptions }
                                    }
                                }
                                islamic?.let { TvPrayerStrip(it) { screen = TvScreen.Prayer } }
                                islamic?.let { RamadanRail(it, onVideo = { id -> playVideo(id) }, cardWidth = 200.dp) }
                                if (live != null) {
                                    TvHomeFeed(catalog, Modifier.weight(1f)) { playVideo(it) }
                                }
                            } else {
                                TvAction(stringResource(R.string.settings), initialFocus = true) { screen = TvScreen.Settings }
                            }
                        }
                        TvScreen.Settings -> Column(
                            Modifier.weight(1f).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(24.dp)
                        ) {
                            Text(stringResource(R.string.settings), style = MaterialTheme.typography.headlineLarge)
                            TvAction(stringResource(R.string.support_links), initialFocus = true) { screen = TvScreen.Support }
                            islamic?.let { TvIslamicSettingsRow(it) { screen = TvScreen.IslamicSettings } }
                            if (onToggleTelemetry != null) {
                                val stateText = stringResource(
                                    if (telemetryEnabled) DesignR.string.aun_diagnostics_on else DesignR.string.aun_diagnostics_off
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    TvAction("${stringResource(DesignR.string.aun_diagnostics_toggle)}: $stateText") {
                                        onToggleTelemetry()
                                    }
                                    Text(
                                        text = stringResource(DesignR.string.aun_diagnostics_description),
                                        modifier = Modifier.widthIn(max = 640.dp),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodyLarge
                                    )
                                }
                            }
                            if (account != null) {
                                val active = activeAccount
                                if (currentUser == null || active == null) {
                                    TvAction(stringResource(R.string.tv_sign_in)) {
                                        signInOrigin = TvScreen.Settings
                                        screen = TvScreen.SignIn
                                    }
                                } else {
                                    Text(active.label, style = MaterialTheme.typography.titleLarge)
                                    TvAction(stringResource(R.string.tv_sign_out)) {
                                        scope.launch {
                                            try {
                                                account.signOut(currentUser)
                                            } catch (error: CoreError) {
                                                AunLog.w("tv-account", "sign out failed", "error" to error.javaClass.simpleName)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        TvScreen.Support -> TvSupportLinks()
                        TvScreen.Search -> if (catalog != null) {
                            TvSearch(
                                repository = catalog,
                                category = category,
                                onBack = { screen = searchParent },
                                onOpen = ::openItem,
                                viewer = accountContent?.viewer,
                                onSignIn = discoverySignIn
                            )
                        }
                        TvScreen.Explore -> if (catalog != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                TvAction(stringResource(ViewerR.string.explore_title), initialFocus = true) { screen = TvScreen.Home }
                                TvAction(stringResource(R.string.tv_search)) {
                                    category = null
                                    searchParent = TvScreen.Explore
                                    screen = TvScreen.Search
                                }
                            }
                            ExploreScreen(
                                catalog,
                                live,
                                onCategory = {
                                    category = it
                                    searchParent = TvScreen.Explore
                                    screen = TvScreen.Search
                                },
                                onVideo = { openItem("video", it) },
                                onChannel = { openItem("channel", it) },
                                onLive = { openItem("live", it) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        TvScreen.Collection -> if (catalog != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                TvAction(stringResource(ViewerR.string.discovery_back), initialFocus = true, onClick = ::backCollection)
                                TvAction(stringResource(R.string.tv_search)) {
                                    category = null
                                    searchParent = TvScreen.Collection
                                    screen = TvScreen.Search
                                }
                            }
                            collections.lastOrNull()?.let { destination ->
                                val type = destination.substringBefore(':')
                                val id = destination.substringAfter(':')
                                if (type == "channel") {
                                    PublicChannelScreen(
                                        catalog,
                                        id,
                                        byHandle = false,
                                        onOpen = ::openItem,
                                        modifier = Modifier.weight(1f),
                                        viewer = accountContent?.viewer,
                                        onSignIn = discoverySignIn
                                    )
                                } else {
                                    PublicPlaylistScreen(catalog, id, onVideo = { playVideo(it) }, modifier = Modifier.weight(1f))
                                }
                            }
                        }
                        TvScreen.Shorts -> if (catalog != null) {
                            val feed = rememberVideoFeed(catalog, catalog::publicShorts)
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                TvAction(stringResource(ViewerR.string.discovery_back), initialFocus = true) { screen = TvScreen.Home }
                                Text(stringResource(ViewerR.string.collection_shorts), style = MaterialTheme.typography.titleLarge)
                            }
                            LazyColumn(Modifier.weight(1f)) {
                                videoFeed(feed, feed.videos, title = null, onVideo = { playVideo(it) }, columns = 3)
                            }
                        }
                        TvScreen.SignIn -> if (account != null) {
                            TvDeviceSignIn(account) { screen = signInOrigin }
                        }
                        TvScreen.ManagePlaylists -> if (accountContent != null && currentUser != null) {
                            TvManagePlaylists(
                                accountContent,
                                currentUser,
                                onBack = { screen = TvScreen.Home },
                                onPlaylist = {
                                    personalPlaylistId = it
                                    screen = TvScreen.ManagePlaylistVideos
                                },
                                onWatchLater = {
                                    personalPlaylistId = null
                                    screen = TvScreen.ManagePlaylistVideos
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        TvScreen.ManagePlaylistVideos -> if (accountContent != null) {
                            val id = personalPlaylistId
                            val feed = rememberVideoFeed(accountContent to id) { cursor ->
                                if (id == null) {
                                    val page = accountContent.viewer.watchLater(cursor)
                                    VideoFeedPage(
                                        page.items.map {
                                            VideoSummary(
                                                it.id, LocalizedText.of(it.title), it.thumbnailUrl, it.durationSeconds,
                                                0, null, it.channelName, null, null
                                            )
                                        },
                                        page.nextCursor
                                    )
                                } else {
                                    accountContent.viewer.personalPlaylistVideos(id)
                                }
                            }
                            TvAction(stringResource(ViewerR.string.discovery_back), initialFocus = true) { screen = TvScreen.ManagePlaylists }
                            LazyColumn(Modifier.weight(1f)) {
                                videoFeed(feed, feed.videos, title = null, onVideo = { playVideo(it) }, columns = 3)
                            }
                        }
                        TvScreen.Subscriptions -> if (accountContent != null) {
                            val feed = rememberVideoFeed(accountContent, accountContent.viewer::subscriptionFeed)
                            TvAction(stringResource(ViewerR.string.discovery_back), initialFocus = true) { screen = TvScreen.Home }
                            Text(stringResource(R.string.tv_subscriptions), style = MaterialTheme.typography.headlineLarge)
                            LazyColumn(Modifier.weight(1f)) {
                                videoFeed(feed, feed.videos, title = null, onVideo = { playVideo(it) }, columns = 3)
                            }
                        }
                        TvScreen.Video -> if (catalog != null) {
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                videoId?.let { id -> TvSearchPlayback(catalog, id, live.takeIf { liveVideo }) { tvPlayer = it } }
                            }
                        }
                        TvScreen.Prayer -> islamic?.let { TvPrayerScreen(it) { screen = TvScreen.Home } }
                        TvScreen.IslamicSettings -> islamic?.let { TvIslamicSettings(it) { screen = TvScreen.Settings } }
                    }
                }
                // "Time for salah" covers the whole screen on TV (UNIFY §4), over the playing video.
                if (screen == TvScreen.Video) {
                    SalahOverlay(islamic, onResumeLater = { tvPlayer?.pause() }, onKeepWatching = { tvPlayer?.play() }, large = true)
                }
            }
        }
    }
}

private enum class TvScreen {
    Home,
    Settings,
    IslamicSettings,
    Support,
    Search,
    Explore,
    Collection,
    Shorts,
    SignIn,
    ManagePlaylists,
    ManagePlaylistVideos,
    Subscriptions,
    Video,
    Prayer
}

private val ACCOUNT_SCREENS = setOf(TvScreen.ManagePlaylists, TvScreen.ManagePlaylistVideos, TvScreen.Subscriptions)
