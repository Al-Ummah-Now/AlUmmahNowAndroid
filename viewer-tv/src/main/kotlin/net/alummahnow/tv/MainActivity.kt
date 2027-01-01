package net.alummahnow.tv

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.AunClient
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.BuildBrand
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.live.HttpLiveRepository
import net.alummahnow.core.bridge.live.LiveRepository
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.safety.ViewerBlockStore
import net.alummahnow.core.bridge.studio.StudioAccount
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.telemetry.CoreTelemetryService
import net.alummahnow.core.bridge.telemetry.TelemetryConsent
import net.alummahnow.core.bridge.theme.HttpSiteThemeService
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.language.AppLanguage
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.PrefsSiteThemeCache
import net.alummahnow.design.theme.SiteThemeStore
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.design.theme.enableThemedEdgeToEdge
import net.alummahnow.design.theme.rememberSiteTheme
import net.alummahnow.fanous.FanousThemeId
import net.alummahnow.feature.account.profile.ProfilePrompt
import net.alummahnow.feature.home.rememberVideoFeed
import net.alummahnow.feature.home.videoFeed
import net.alummahnow.feature.viewer.R as ViewerR
import net.alummahnow.feature.viewer.YourChannels
import net.alummahnow.feature.viewer.discovery.PublicChannelScreen
import net.alummahnow.feature.viewer.discovery.PublicPlaylistScreen
import net.alummahnow.feature.viewer.explore.ExploreScreen
import net.alummahnow.feature.viewer.hideChannelSubscription
import net.alummahnow.feature.viewer.rememberCreatorNavigation
import net.alummahnow.feature.viewer.shorts.ReadVideo
import net.alummahnow.feature.viewer.shorts.ShortsStart
import net.alummahnow.feature.viewer.shorts.opensAsShort

class MainActivity : ComponentActivity() {
    /** The device's main language, or the one picked for the app in Android's settings. */
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLanguage.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableThemedEdgeToEdge()
        val prefs = applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val initialEnabled = prefs.getBoolean(KEY_TELEMETRY, false)
        val telemetry = CoreTelemetryService.createOrNull(
            tenant = ::buildTenant,
            appVersion = BuildConfig.VERSION_NAME,
            deviceClass = "tv",
            videosApiBaseUrl = BuildConfig.API_BASE_URL,
            userAgent = "${BuildBrand.userAgent}-TV-Android/${BuildConfig.VERSION_NAME}",
            clientHeader = AunClient.value("tv", BuildConfig.VERSION_NAME),
            bufferPath = File(applicationContext.noBackupFilesDir, "tv-telemetry-buffer.json").absolutePath,
            initialEnabled = initialEnabled
        )
        CoreTelemetryService.installUncaughtExceptionHandler(telemetry)
        var signedIn: CoreTvViewerAccount? = null
        val viewerToken: suspend () -> String? = { signedIn?.accessToken() }
        val catalog = TemporaryCatalogRepository(BuildConfig.API_BASE_URL, accessToken = viewerToken)
        val siteTheme = siteThemeStore()
        val account = runCatching { CoreTvViewerAccount(applicationContext, catalog) }
            .onFailure { AunLog.w("tv-account", "account storage unavailable", "error" to it.javaClass.simpleName) }
            .getOrNull()
        signedIn = account
        val blocks = ViewerBlockStore(applicationContext.getSharedPreferences(BLOCKS_NAME, Context.MODE_PRIVATE))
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
                live = remember { HttpLiveRepository(BuildConfig.API_BASE_URL, accessToken = viewerToken) },
                blocks = blocks,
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

    /** The site theme an admin picks, the one the websites show (admin-api `GET /public/site-theme`). */
    private fun siteThemeStore() = SiteThemeStore(
        HttpSiteThemeService(BuildConfig.ADMIN_API_BASE_URL)::siteTheme,
        PrefsSiteThemeCache(applicationContext),
        brandTheme = FanousThemeId.fromSite(BuildBrand.siteTheme)
    )

    companion object {
        private const val PREFS_NAME = "aun_tv_prefs"
        private const val BLOCKS_NAME = "aun_viewer_blocks"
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
    blocks: ViewerBlockStore = remember { ViewerBlockStore() }
) {
    var screen by rememberSaveable { mutableStateOf(TvScreen.Home) }
    var videoId by rememberSaveable { mutableStateOf<String?>(null) }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var parentScreen by rememberSaveable { mutableStateOf(TvScreen.Search) }
    var searchParent by rememberSaveable { mutableStateOf(TvScreen.Home) }
    var signInOrigin by rememberSaveable { mutableStateOf(TvScreen.Settings) }
    var collectionParent by rememberSaveable { mutableStateOf(TvScreen.Home) }
    var collections by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var shorts by remember { mutableStateOf<TvShortsSession?>(null) }
    var opening by remember { mutableStateOf<ShortsStart?>(null) }
    var videoRead by remember { mutableStateOf<ReadVideo?>(null) }
    var listId by rememberSaveable { mutableStateOf<String?>(null) }

    // Back from all the Shorts: the remote is on See all again
    var isFromAllShorts by remember { mutableStateOf(false) }
    val blockedEntries by blocks.entries.collectAsStateWithLifecycle()
    val isBlocked: (String?, String?) -> Boolean = remember(blocks, blockedEntries) { { id, name -> blocks.isChannelBlocked(id, name) } }
    var liveVideo by rememberSaveable { mutableStateOf(false) }
    var personalPlaylistId by rememberSaveable { mutableStateOf<String?>(null) }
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
    val channels by produceState(emptyList<StudioChannel>(), accountContent, screen == TvScreen.Home) {
        val content = accountContent
        if (content == null) {
            value = emptyList()
        } else {
            try {
                value = content.channels()
            } catch (error: CoreError) {
                AunLog.w("tv-account", "channels not read", "error" to error.javaClass.simpleName)
            }
        }
    }
    val access = rememberCreatorNavigation(accountContent?.viewer, currentUser)
    val hideSubscription: (String, String?) -> Boolean = { channelId, ownerId ->
        hideChannelSubscription(currentUser, access?.channelIds, channelId, ownerId)
    }
    DisposableEffect(accountContent) {
        onDispose { accountContent?.close?.invoke() }
    }
    DisposableEffect(shorts) {
        val session = shorts
        onDispose { session?.viewModelStore?.clear() }
    }
    LaunchedEffect(screen) { if (screen != TvScreen.Home) isFromAllShorts = screen == TvScreen.Shorts }
    LaunchedEffect(currentUser) { if (currentUser != null) shorts?.isSigningIn = false }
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
    fun showVideo(id: String, isLive: Boolean = false, read: VideoDetail? = null, fromList: String? = null) {
        videoId = id
        videoRead = read?.let(::ReadVideo)
        listId = fromList
        liveVideo = isLive
        parentScreen = screen
        screen = TvScreen.Video
    }
    fun playVideo(id: String, isLive: Boolean = false, listId: String? = null) {
        if (isLive) showVideo(id, isLive = true) else opening = ShortsStart(id, listId = listId)
    }
    fun openShort(id: String?, channelId: String? = null) {
        shorts = TvShortsSession(ShortsStart(id, channelId))
    }
    // A list does not always say which video is a Short: the video itself does, whichever way it was opened
    LaunchedEffect(opening) {
        val start = opening ?: return@LaunchedEffect
        val id = requireNotNull(start.id)
        val video = try {
            catalog?.video(id)
        } catch (_: CoreError) {
            null
        }
        if (video?.opensAsShort == true) shorts = TvShortsSession(start, video) else showVideo(id, read = video, fromList = start.listId)
        opening = null
    }
    fun openItem(type: String, id: String) {
        when (type) {
            "video" -> playVideo(id)
            "short" -> openShort(id)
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
                TvScreen.Support, TvScreen.Blocked -> TvScreen.Settings
                TvScreen.Video -> parentScreen
                TvScreen.Search -> searchParent
                TvScreen.SignIn -> signInOrigin
                TvScreen.ManagePlaylistVideos -> TvScreen.ManagePlaylists
                TvScreen.AllSubscriptions -> TvScreen.Subscriptions
                else -> TvScreen.Home
            }
        }
    }
    AunTheme(mode = mode, site = site) {
        ProfilePrompt(activeAccount, accountContent?.profileSetup)
        Surface(Modifier.fillMaxSize()) {
            Column(
                Modifier.safeDrawingPadding().padding(horizontal = 48.dp, vertical = 32.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                when (screen) {
                    TvScreen.Home -> {
                        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge)
                        if (catalog != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                TvAction(stringResource(R.string.tv_search), initialFocus = !isFromAllShorts) {
                                    category = null
                                    searchParent = TvScreen.Home
                                    screen = TvScreen.Search
                                }
                                TvAction(stringResource(ViewerR.string.collection_shorts)) { openShort(null) }
                                TvAction(stringResource(ViewerR.string.explore_title)) { screen = TvScreen.Explore }
                                TvAction(stringResource(R.string.settings)) { screen = TvScreen.Settings }
                            }
                            if (accountContent != null) {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    TvAction(stringResource(ViewerR.string.viewer_manage_playlists)) { screen = TvScreen.ManagePlaylists }
                                    TvAction(stringResource(R.string.tv_subscriptions)) { screen = TvScreen.Subscriptions }
                                    if (channels.isNotEmpty()) {
                                        TvAction(stringResource(ViewerR.string.your_channels)) { screen = TvScreen.YourChannels }
                                    }
                                }
                            }
                            if (live != null) {
                                TvHomeFeed(
                                    catalog,
                                    Modifier.weight(1f),
                                    blocks,
                                    onAllShorts = { screen = TvScreen.Shorts },
                                    onShort = { openShort(it) },
                                    isOnAllShorts = isFromAllShorts,
                                    onNoShorts = { isFromAllShorts = false }
                                ) { playVideo(it) }
                            }
                        } else {
                            TvAction(stringResource(R.string.settings), initialFocus = true) { screen = TvScreen.Settings }
                        }
                    }
                    TvScreen.Settings -> {
                        // With large text the last rows are below the edge: the focus brings them in.
                        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(24.dp)) {
                            Text(stringResource(R.string.settings), style = MaterialTheme.typography.headlineLarge)
                            TvAction(stringResource(R.string.support_links), initialFocus = true) { screen = TvScreen.Support }
                            TvLanguageRow()
                            TvAction(stringResource(R.string.tv_blocked_channels)) { screen = TvScreen.Blocked }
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
                    }
                    TvScreen.Support -> TvSupportLinks()
                    TvScreen.Blocked -> TvBlockedChannels(blocks, onBack = { screen = TvScreen.Settings }, Modifier.weight(1f))
                    TvScreen.Search -> if (catalog != null) {
                        TvSearch(
                            repository = catalog,
                            category = category,
                            onBack = { screen = searchParent },
                            onOpen = ::openItem,
                            viewer = accountContent?.viewer,
                            onSignIn = discoverySignIn,
                            isOwnChannel = hideSubscription,
                            isBlocked = isBlocked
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
                            modifier = Modifier.weight(1f),
                            isBlocked = isBlocked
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
                                    onSignIn = discoverySignIn,
                                    isOwnChannel = hideSubscription,
                                    live = live,
                                    isBlocked = isBlocked,
                                    onShort = { channelId, short -> openShort(short, channelId) }
                                )
                            } else {
                                PublicPlaylistScreen(
                                    catalog,
                                    id,
                                    onVideo = { playVideo(it, listId = id) },
                                    modifier = Modifier.weight(1f),
                                    isBlocked = isBlocked
                                )
                            }
                        }
                    }
                    TvScreen.Shorts -> if (catalog != null) {
                        val feed = rememberVideoFeed(catalog, load = catalog::publicShorts)
                        val shown = remember(feed.videos, blockedEntries) { blocks.filterVideos(feed.videos) }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            TvAction(stringResource(ViewerR.string.discovery_back), initialFocus = true) { screen = TvScreen.Home }
                            Text(stringResource(ViewerR.string.collection_shorts), style = MaterialTheme.typography.titleLarge)
                        }
                        LazyColumn(Modifier.weight(1f)) {
                            videoFeed(feed, shown, title = null, onVideo = { openShort(it) }, columns = 5, isShorts = true)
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
                                            it.views ?: 0, it.channelId, it.channelName, it.publishedAt, null,
                                            channelAvatarUrl = it.channelAvatarUrl,
                                            collaborators = it.collaborators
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
                        TvSubscriptions(
                            accountContent.viewer,
                            currentUser.orEmpty(),
                            onBack = { screen = TvScreen.Home },
                            onAll = { screen = TvScreen.AllSubscriptions },
                            onFindChannels = { screen = TvScreen.Explore },
                            onChannel = { openCollection("channel", it) },
                            onVideo = { playVideo(it) },
                            modifier = Modifier.weight(1f),
                            blocks = blocks
                        )
                    }
                    TvScreen.AllSubscriptions -> if (accountContent != null) {
                        TvAllSubscriptions(
                            accountContent.viewer,
                            currentUser.orEmpty(),
                            onBack = { screen = TvScreen.Subscriptions },
                            onFindChannels = { screen = TvScreen.Explore },
                            onChannel = { openCollection("channel", it) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    TvScreen.YourChannels -> {
                        TvAction(stringResource(ViewerR.string.discovery_back), initialFocus = true) { screen = TvScreen.Home }
                        YourChannels(
                            channels,
                            onOpen = { openCollection("channel", it) },
                            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())
                        )
                    }
                    TvScreen.Video -> if (catalog != null) {
                        videoId?.let { id ->
                            val viewer = TvCreditViewer(accountContent?.viewer, currentUser, access?.channelIds.orEmpty(), discoverySignIn)
                            TvSearchPlayback(catalog, id, live.takeIf { liveVideo }, viewer, videoRead?.whileGood()) { video ->
                                screen = parentScreen
                                shorts = TvShortsSession(ShortsStart(id, listId = listId), video)
                            }
                        }
                    }
                }
            }
        }
        val session = shorts
        when {
            opening != null -> TvFullScreen(onBack = { opening = null }) { CircularProgressIndicator() }
            session != null && catalog != null && session.isSigningIn && account != null ->
                TvFullScreen(onBack = { session.isSigningIn = false }) {
                    Surface(Modifier.fillMaxSize()) {
                        Column(
                            Modifier.padding(horizontal = 48.dp, vertical = 32.dp),
                            verticalArrangement = Arrangement.spacedBy(24.dp)
                        ) { TvDeviceSignIn(account) { session.isSigningIn = false } }
                    }
                }
            session != null && catalog != null -> TvFullScreen(onBack = { shorts = null }) {
                val signIn: (() -> Unit)? = if (account == null) null else ({ session.isSigningIn = true })
                val viewer = TvCreditViewer(accountContent?.viewer, currentUser, access?.channelIds.orEmpty(), signIn)
                TvShorts(catalog, session, viewer, blocks)
            }
        }
    }
}

private enum class TvScreen {
    Home,
    Settings,
    Support,
    Blocked,
    Search,
    Explore,
    Collection,
    Shorts,
    SignIn,
    ManagePlaylists,
    ManagePlaylistVideos,
    Subscriptions,
    AllSubscriptions,
    YourChannels,
    Video
}

private val ACCOUNT_SCREENS = setOf(
    TvScreen.ManagePlaylists,
    TvScreen.ManagePlaylistVideos,
    TvScreen.Subscriptions,
    TvScreen.AllSubscriptions,
    TvScreen.YourChannels
)
