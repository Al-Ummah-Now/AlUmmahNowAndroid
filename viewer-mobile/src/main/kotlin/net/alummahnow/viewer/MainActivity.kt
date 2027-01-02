package net.alummahnow.viewer

import android.Manifest
import android.app.Activity
import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.filled.GetApp
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoCameraFront
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.Player
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.SafeInput
import net.alummahnow.core.bridge.ads.AdLanguage
import net.alummahnow.core.bridge.ads.AdSurface
import net.alummahnow.core.bridge.auth.AuthState
import net.alummahnow.core.bridge.links.AppLink
import net.alummahnow.core.bridge.links.AppLinkParser
import net.alummahnow.core.bridge.links.StudioHandOff
import net.alummahnow.core.bridge.live.LiveChatMessage
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.anyBlocked
import net.alummahnow.core.bridge.model.blockedChannels
import net.alummahnow.core.bridge.safety.ViewerReportUrls
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.telemetry.TelemetryConsent
import net.alummahnow.core.bridge.viewer.ViewerCreatorNavigation
import net.alummahnow.core.bridge.viewer.ViewerOwnership
import net.alummahnow.core.bridge.viewer.ViewerProfile
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.components.FanousHeaderBar
import net.alummahnow.design.components.FanousHeaderButton
import net.alummahnow.design.components.FullScreenLoading
import net.alummahnow.design.components.ThemeAndLanguageSheet
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.language.AppLanguage
import net.alummahnow.design.language.languageChoiceLabel
import net.alummahnow.design.theme.AppTheme
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.customTab
import net.alummahnow.design.theme.enableThemedEdgeToEdge
import net.alummahnow.feature.account.profile.ProfilePrompt
import net.alummahnow.feature.home.HomeScreen
import net.alummahnow.feature.home.HomeUiState
import net.alummahnow.feature.home.HomeViewModel
import net.alummahnow.feature.home.KeepShortsFresh
import net.alummahnow.feature.home.rememberLatest
import net.alummahnow.feature.home.toCard
import net.alummahnow.feature.live.LiveListScreen
import net.alummahnow.feature.live.LiveListUiState
import net.alummahnow.feature.live.LiveListViewModel
import net.alummahnow.feature.live.LiveRail
import net.alummahnow.feature.live.LiveSafetyActions
import net.alummahnow.feature.live.LiveWatchScreen
import net.alummahnow.feature.live.LiveWatchUiState
import net.alummahnow.feature.live.LiveWatchViewModel
import net.alummahnow.feature.live.RunLive
import net.alummahnow.feature.viewer.R as ViewerR
import net.alummahnow.feature.viewer.YourChannels
import net.alummahnow.feature.viewer.comments.ComposerIdentity
import net.alummahnow.feature.viewer.discovery.AllShortsScreen
import net.alummahnow.feature.viewer.discovery.PublicChannelScreen
import net.alummahnow.feature.viewer.discovery.PublicPlaylistScreen
import net.alummahnow.feature.viewer.explore.ExploreScreen
import net.alummahnow.feature.viewer.library.LibraryHubScreen
import net.alummahnow.feature.viewer.library.LibraryHubViewModel
import net.alummahnow.feature.viewer.library.LibraryList
import net.alummahnow.feature.viewer.notifications.EventsCalendarSheet
import net.alummahnow.feature.viewer.notifications.NotificationsSheet
import net.alummahnow.feature.viewer.rememberCreatorNavigation
import net.alummahnow.feature.viewer.search.ViewerSearchScreen
import net.alummahnow.feature.viewer.shorts.ShortsStart
import net.alummahnow.feature.viewer.shorts.opensAsShort
import net.alummahnow.feature.viewer.subscriptions.AllSubscriptions
import net.alummahnow.feature.viewer.subscriptions.rememberSubscriptions
import net.alummahnow.feature.viewer.terms.ViewerTermsStore
import net.alummahnow.feature.watch.WatchPlayback
import net.alummahnow.feature.watch.WatchPlaylist
import net.alummahnow.feature.watch.WatchSafetyActions
import net.alummahnow.feature.watch.WatchScreen
import net.alummahnow.feature.watch.WatchUiState
import net.alummahnow.feature.watch.WatchViewModel
import net.alummahnow.player.ui.rememberMediaController
import net.alummahnow.push.AppPushNotifications
import net.alummahnow.viewer.ads.adRow
import net.alummahnow.viewer.ads.rememberPageAd

class MainActivity : ComponentActivity() {
    private lateinit var pip: ViewerPictureInPicture

    /** Routes opened from a link (App Links or `<scheme>://watch/{id}`), delivered once each. */
    private val links = Channel<String>(Channel.BUFFERED)

    /** OAuth redirects (`<scheme>://auth/callback?...`), delivered once each. */
    private val redirects = Channel<String>(Channel.BUFFERED)

    /** The picked language, else the device's main one (Android recreates the activity when either changes). */
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLanguage.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableThemedEdgeToEdge()
        setFullscreen(false)
        pip = ViewerPictureInPicture(this)
        val container = (application as AunViewerApp).container
        if (savedInstanceState == null) handle(intent)
        setContent {
            AppTheme(container.displayPrefs, container.siteTheme) {
                val active by container.session.active.collectAsStateWithLifecycle()
                val profileSetup = remember(active?.userId) { active?.userId?.let(container::profileSetupFor) }
                ProfilePrompt(active, profileSetup)
                ViewerNavHost(
                    container,
                    pip.isActive,
                    links.receiveAsFlow(),
                    onFullscreen = ::setFullscreen,
                    openInBrowser = ::openInBrowser,
                    redirects = redirects.receiveAsFlow(),
                    openSignIn = ::openInCustomTab,
                    pip = pip
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /**
     * Site links, short links (with `?t=`) and push taps. The app keeps the person's own language
     * setting; a link's `?lang` only decides which site page a browser fallback shows.
     */
    private fun handle(intent: Intent?) {
        if (intent?.action == MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) {
            playFromSearch(intent.getStringExtra(SearchManager.QUERY))
            return
        }
        val uri = intent?.let { AppPushNotifications.launchUri(BuildConfig.WEB_HOST, it) } ?: return
        if (uri.scheme == BuildConfig.URL_SCHEME && uri.host == "auth" && uri.path == "/callback") {
            redirects.trySend(uri.toString())
            return
        }
        val url = uri.toString()
        val invocation = AppLinkParser.parseInvocation(url, BuildConfig.WEB_HOST, BuildConfig.SHORT_LINK_HOST) ?: return
        val route = linkRoute(invocation.link, invocation.startSeconds)
        when {
            route != null -> links.trySend(route)
            // Sign-in returns on the custom scheme above; an App Link callback (no attempt here) just opens the app.
            invocation.link is AppLink.AuthCallback || invocation.link is AppLink.Studio -> Unit
            // No native screen for these yet: show the page on the site instead of a dead end.
            else -> openInBrowser(url)
        }
    }

    /**
     * "Play X" voice search (only declared in Android Auto builds, E14-D7): opens the best match on the
     * watch page. An empty query or no match just opens the app.
     */
    private fun playFromSearch(query: String?) {
        val needle = query?.trim().orEmpty()
        if (needle.isEmpty()) return
        val catalog = (application as AunViewerApp).container.catalog
        lifecycleScope.launch {
            val match = runCatching { catalog.search(needle, limit = 1).firstOrNull() }
                .onFailure { AunLog.w("links", "voice search failed", "error" to it.message) }
                .getOrNull()
            match?.let { links.trySend(Routes.watch(it.id)) }
        }
    }

    /**
     * Opens [url] in the browser by package, so the verified App Link does not resolve straight back to this app.
     * Returns false when no browser is installed.
     */
    internal fun openInBrowser(url: String): Boolean {
        if (!SafeInput.isSafeBrowserUrl(url)) {
            AunLog.w("links", "refused unsafe browser url")
            return false
        }
        val probe = Intent(Intent.ACTION_VIEW, Uri.parse("https://${BuildConfig.WEB_HOST}/"))
        val browser = packageManager.queryIntentActivities(probe, 0)
            .map { it.activityInfo.packageName }
            .firstOrNull { it != packageName }
            ?: run {
                AunLog.w("links", "no browser for link")
                return false
            }
        return try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(browser))
            true
        } catch (e: ActivityNotFoundException) {
            AunLog.w("links", "browser refused link", "type" to e.javaClass.simpleName)
            false
        }
    }

    /** Sign-in in a Custom Tab (shares the browser's session). False when unsafe or no browser. */
    internal fun openInCustomTab(url: String): Boolean {
        if (!SafeInput.isSafeBrowserUrl(url)) {
            AunLog.w("auth", "refused unsafe custom tab url")
            return false
        }
        return try {
            val tab = customTab((application as AunViewerApp).container.displayPrefs.themeNow())
            tab.intent.putExtra(Intent.EXTRA_REFERRER, Uri.parse("android-app://$packageName"))
            tab.launchUrl(this, Uri.parse(url))
            true
        } catch (e: ActivityNotFoundException) {
            AunLog.w("auth", "no browser", "type" to e.javaClass.simpleName)
            false
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        pip.onUserLeaveHint()
    }
}

internal fun Activity.setFullscreen(fullscreen: Boolean) {
    val controller = WindowCompat.getInsetsController(window, window.decorView)
    if (fullscreen) {
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        requestedOrientation = if (resources.configuration.smallestScreenWidthDp in 1 until LARGE_WINDOW_DP) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    } else {
        controller.show(WindowInsetsCompat.Type.systemBars())
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
}

object Routes {
    const val HOME = "home"
    const val EXPLORE = "explore"
    const val SUBSCRIPTIONS = "subscriptions"
    const val ALL_SUBSCRIPTIONS = "subscriptions/all"
    const val SHORTS = "shorts?start={start}&channel={channel}&t={t}"
    const val ALL_SHORTS = "all-shorts"

    /**
     * The Shorts player at [id]. Opened on a channel's page ([channelId]), it goes on with that channel's Shorts.
     * [startSeconds] is a link's `?t=`.
     */
    fun shorts(id: String? = null, channelId: String? = null, startSeconds: Long? = null): String {
        val query = listOfNotNull(
            id?.let { "start=${Uri.encode(it)}" },
            channelId?.let { "channel=${Uri.encode(it)}" },
            startSeconds?.takeIf { it > 0 }?.let { "t=$it" }
        )
        return "shorts" + if (query.isEmpty()) "" else "?" + query.joinToString("&")
    }
    const val CHANNEL = "channel/{id}?handle={handle}"
    fun channel(id: String, byHandle: Boolean = false) = "channel/${Uri.encode(id)}?handle=$byHandle"
    const val PLAYLIST = "playlist/{id}"
    fun playlist(id: String) = "playlist/${Uri.encode(id)}"
    const val SEARCH = "search?category={category}"
    fun search(category: String? = null) = category?.let { "search?category=${Uri.encode(it)}" } ?: "search"
    const val WATCH = "watch/{id}?t={t}&list={list}"

    /**
     * A video by its id, from any list, link or notification: a Short shows in the Shorts player there. [list] is the
     * public playlist it was opened in, which goes on after it. [startSeconds] is a link's `?t=`: where playback starts.
     */
    fun watch(id: String, startSeconds: Long? = null, list: String? = null): String {
        val query = listOfNotNull(
            startSeconds?.takeIf { it > 0 }?.let { "t=$it" },
            list?.takeIf { it.isNotBlank() }?.let { "list=${Uri.encode(it)}" }
        )
        return "watch/$id" + if (query.isEmpty()) "" else "?" + query.joinToString("&")
    }
    const val LIVE_LIST = "live"
    const val LIVE = "live/{id}"
    fun live(id: String) = "live/$id"

    /** The website's "You": history, Watch later, liked videos, playlists. */
    const val STUDIO_POSTS = "studio/posts"
    const val YOU = "you"
    const val POST = "post/{id}"
    fun post(id: String) = "post/${Uri.encode(id)}"
    const val YOU_LIST = "you/{list}"
    fun youList(list: LibraryList) = "you/${list.route}"
    const val PROFILE = "profile/edit"
    const val PRIVACY = "settings/privacy"
}

@Composable
internal fun BrowsingHeader(
    onBack: () -> Unit,
    onSearch: () -> Unit,
    title: String? = null,
    onNotifications: (() -> Unit)? = null,
    accountControl: @Composable () -> Unit = {}
) {
    // Light: the page surface, as Home's header; Dark: the web header.
    FanousHeaderBar(followMode = true) {
        FanousHeaderButton(onBack, stringResource(ViewerR.string.discovery_back), icon = Icons.AutoMirrored.Filled.ArrowBack)
        androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
            title?.let { net.alummahnow.design.components.FanousHeaderTitle(it) }
        }
        FanousHeaderButton(onSearch, stringResource(ViewerR.string.discovery_search), icon = Icons.Filled.Search)
        if (onNotifications != null) {
            FanousHeaderButton(onNotifications, stringResource(DesignR.string.aun_notifications), icon = Icons.Filled.Notifications)
        }
        accountControl()
    }
}

/** The in-app route for a parsed link, or null when the viewer has no screen for it (it opens on the site). */
internal fun linkRoute(link: AppLink, startSeconds: Long? = null): String? = when (link) {
    is AppLink.Video -> Routes.watch(link.id, startSeconds)
    is AppLink.Short -> Routes.shorts(link.id, startSeconds = startSeconds)
    is AppLink.Live -> Routes.live(link.id)
    is AppLink.Post -> Routes.post(link.id)
    is AppLink.Playlist -> Routes.playlist(link.id)
    is AppLink.Channel -> Routes.channel(link.handle, byHandle = true)
    is AppLink.ChannelId -> Routes.channel(link.id)
    is AppLink.AuthCallback, is AppLink.Studio -> null
}

@Composable
internal fun ViewerNavHost(
    container: ViewerContainer,
    inPip: Boolean,
    links: Flow<String>,
    onFullscreen: (Boolean) -> Unit,
    openInBrowser: (String) -> Boolean,
    rememberPlayer: @Composable () -> Player? = { rememberMediaController().value },
    redirects: Flow<String> = emptyFlow(),
    openSignIn: (String) -> Boolean = openInBrowser,
    pip: ViewerPictureInPicture? = null
) {
    val nav = rememberNavController()
    val playback = rememberPagePlayback(nav, rememberPlayer)
    LaunchedEffect(nav) {
        links.collect { route ->
            // Ids are validated by AppLinkParser; a route that still fails is logged, never a crash.
            runCatching { nav.navigate(route) { launchSingleTop = true } }
                .onFailure { AunLog.w("links", "link not routed", "type" to it.javaClass.simpleName) }
        }
    }
    val context = LocalContext.current
    val locale = currentLocale()
    val scope = rememberCoroutineScope()
    var settingsOpen by remember { mutableStateOf(false) }
    var themeOpen by remember { mutableStateOf(false) }
    var blockedListOpen by remember { mutableStateOf(false) }
    val theme by container.displayPrefs.theme.collectAsState(initial = null)
    val telemetryEnabled by container.displayPrefs.telemetryEnabled.collectAsState(initial = false)
    val blockedEntries by container.blockStore.entries.collectAsStateWithLifecycle()
    LaunchedEffect(telemetryEnabled) {
        container.telemetry.setConsent(if (telemetryEnabled) TelemetryConsent.FULL else TelemetryConsent.OFF)
        if (telemetryEnabled) container.telemetry.flush()
    }
    DisposableEffect(Unit) {
        onDispose { container.telemetry.persist() }
    }
    val openPage: (String) -> Unit = { url ->
        if (!openInBrowser(url)) Toast.makeText(context, R.string.settings_no_browser, Toast.LENGTH_SHORT).show()
    }

    /** A site path from a notification or event: in the app when it has the screen, else on the site. */
    val openSitePath: (String) -> Unit = { path ->
        val url = "${BuildConfig.WEB_BASE_URL}$path"
        val route = AppLinkParser.parseInvocation(url, BuildConfig.WEB_HOST)?.let { linkRoute(it.link, it.startSeconds) }
        if (route != null) nav.navigate(route) { launchSingleTop = true } else openPage(url)
    }
    val accountState by container.authState.collectAsStateWithLifecycle()
    val signedIn = accountState is AuthState.SignedIn
    val userId = (accountState as? AuthState.SignedIn)?.accountId
    // The profile saved in the app this session: the header shows its name and photo at once.
    var savedFace by remember(userId) { mutableStateOf<ViewerProfile?>(null) }
    val identities = remember(container) { container.session?.let(::ViewerIdentitySession) }
    val personal = withProfileFace(accountState, savedFace, locale.language)
    val active = container.session?.active?.collectAsStateWithLifecycle()?.value
    var channels by remember(userId) { mutableStateOf(emptyList<StudioChannel>()) }
    val acting = channels.firstOrNull { it.id == active?.activeChannelId && active.userId == userId }
    val restoringChannel = active?.userId == userId && active?.activeChannelId != null && acting == null
    val authState = if (personal is AuthState.SignedIn && acting != null) {
        personal.copy(displayName = acting.viewerName(locale.language), avatarUrl = acting.avatarUrl)
    } else {
        personal
    }
    val personalRepo = remember(container, userId) { container.viewerFor(userId, null) }
    val viewerRepo = remember(personalRepo, acting?.id, restoringChannel) {
        when {
            restoringChannel -> null
            acting == null -> personalRepo
            else -> container.viewerFor(userId, acting.id)
        }
    }
    val openPageRef = rememberUpdatedState(openPage)
    val community = remember(container, personal, authState) {
        val photo = (personal as? AuthState.SignedIn)?.let { user -> user.avatarUrl?.let { user.accountId to it } }
        val identity = (authState as? AuthState.SignedIn)?.let { ComposerIdentity(it.displayName, it.avatarUrl) }
        val terms = container.viewerTerms ?: ViewerTermsStore()
        CommunityHooks(terms, container.blockStore, photo, identity, container.commentReviews) { url -> openPageRef.value(url) }
    }
    // What was answered about ads does not outlive a visit: the person may become a member on the website meanwhile
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { container.ads?.forget() }
    val accountBefore = remember { arrayOf(accountState) }
    LaunchedEffect(accountState) {
        if (accountBefore[0] != accountState) container.ads?.forget()
        accountBefore[0] = accountState
    }
    val account = rememberViewerAccount(container, redirects, openSignIn)
    LaunchedEffect(userId, personalRepo) {
        if (userId != null) runCatching { personalRepo?.profile() }.onSuccess { if (savedFace == null) savedFace = it }
    }
    LaunchedEffect(userId, account.sheetOpen) {
        if (userId != null) {
            runCatching { container.accessibleChannels() }.onSuccess { available ->
                if (container.session?.active?.value?.userId == userId) {
                    channels = available
                    identities?.reconcile(userId, available)
                }
            }
        }
    }
    var notificationsOpen by remember { mutableStateOf(false) }
    var eventsOpen by remember { mutableStateOf(false) }
    var badgeCount by remember { mutableIntStateOf(0) }
    var eventCalendarEnabled by remember(userId) { mutableStateOf(false) }
    var uploadEnabled by remember(userId) { mutableStateOf(false) }
    val access = rememberCreatorNavigation(personalRepo, userId, account.sheetOpen)
    val creatorNavigation = access ?: ViewerCreatorNavigation()
    // What the account's channels (the "Acting as" ones and any other it manages) wrote is its own: no Report or Block
    SideEffect {
        community.channelsLoaded = access != null
        community.ownChannels = if (userId != null) creatorNavigation.channelIds + channels.map { it.id } else emptySet()
    }
    val hideSubscription: (String, String?) -> Boolean = { channelId, ownerId ->
        community.hidesSubscription(userId, channelId, ownerId)
    }
    var playerCredits by remember { mutableStateOf(true) }
    var captionDownload by remember(userId) { mutableStateOf(false) }
    var offlineDownloads by remember(userId) { mutableStateOf(false) }
    var quietHoursEnabled by remember { mutableStateOf(false) }
    var duplicatesEnabled by remember(userId) { mutableStateOf(false) }
    val push = container.pushRegistration
    val pushPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && push != null) scope.launch { push.register(container.pushLocale()) }
    }
    fun refreshViewerFeatures() {
        scope.launch {
            container.events?.let { events ->
                runCatching { events.viewerFeatures() }.onSuccess {
                    eventCalendarEnabled = it.eventCalendar
                    uploadEnabled = signedIn && it.upload
                    quietHoursEnabled = it.quietHours
                    duplicatesEnabled = signedIn && it.duplicates
                    playerCredits = it.playerCredits
                    captionDownload = it.viewerCaptionDownload
                    offlineDownloads = signedIn && it.offlineDownloads
                }
            }
        }
    }
    LaunchedEffect(container, userId) {
        container.events?.let { events ->
            runCatching { events.viewerFeatures() }.onSuccess {
                eventCalendarEnabled = it.eventCalendar
                uploadEnabled = signedIn && it.upload
                quietHoursEnabled = it.quietHours
                duplicatesEnabled = signedIn && it.duplicates
                playerCredits = it.playerCredits
                captionDownload = it.viewerCaptionDownload
                offlineDownloads = signedIn && it.offlineDownloads
            }
        }
        if (!signedIn) {
            duplicatesEnabled = false
        }
        val notifications = container.notifications
        if (signedIn && notifications != null) {
            runCatching { badgeCount = notifications.badge().visibleCount }
            when {
                push == null -> Unit
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ->
                    pushPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                else -> push.register(container.pushLocale())
            }
        } else {
            badgeCount = 0
            notificationsOpen = false
        }
    }

    val openSearch: () -> Unit = { nav.navigate(Routes.search()) { launchSingleTop = true } }
    val openExplore: () -> Unit = { nav.navigate(Routes.EXPLORE) { launchSingleTop = true } }
    val openHome: () -> Unit = { nav.popBackStack(Routes.HOME, inclusive = false) }
    var moreOpen by remember { mutableStateOf<MoreMenu?>(null) }
    val openMore: (MoreMenu) -> Unit = { moreOpen = it }
    // Pressing Shorts again goes back to the newest
    var shortsRound by rememberSaveable { mutableIntStateOf(0) }
    val openTab: (BrowseTab) -> Unit = { tab ->
        when (tab) {
            BrowseTab.HOME -> openHome()
            BrowseTab.SHORTS -> nav.navigate(Routes.shorts()) { launchSingleTop = true }
            BrowseTab.EXPLORE -> openExplore()
            BrowseTab.SUBSCRIPTIONS -> nav.navigate(Routes.SUBSCRIPTIONS) { launchSingleTop = true }
            BrowseTab.YOU -> nav.navigate(Routes.YOU) { launchSingleTop = true }
        }
    }
    val siteRoot = "${BuildConfig.WEB_BASE_URL}/${locale.language}"

    /** Studio, or its upload page: in the Studio app when it is here, else on the website, for the channel acted as. */
    val openStudio: (Boolean) -> Unit = { upload ->
        val channel = acting?.id?.let(Uri::encode)
        val page = "$siteRoot/studio" + channel?.let { "/$it" }.orEmpty()
        // Without a channel the website offers to create one, or says who may
        val studio = container.studioApp?.takeIf { channels.isNotEmpty() }
        if (studio?.open(StudioHandOff(page, userId, upload)) != true) {
            openPage(if (upload) "$siteRoot/upload" + channel?.let { "?channel=$it" }.orEmpty() else page)
        }
    }
    // Also when Studio was installed a moment ago, in the store
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { container.studioApp?.let { scope.launch { it.prepare() } } }
    val openDiscoveryItem: (String, String) -> Unit = { type, id ->
        val route = when (type) {
            "video" -> Routes.watch(Uri.encode(id))
            "short" -> Routes.shorts(id)
            "post" -> Routes.post(id)
            "channel" -> Routes.channel(id)
            "playlist" -> Routes.playlist(id)
            "live" -> Routes.live(Uri.encode(id))
            else -> null
        }
        route?.let { nav.navigate(it) { launchSingleTop = true } }
    }
    val browsingHeader: @Composable (String?) -> Unit = { title ->
        BrowsingHeader(
            onBack = { nav.popBackStack() },
            onSearch = openSearch,
            title = title,
            onNotifications = if (signedIn && container.notifications != null) ({ notificationsOpen = true }) else null,
            accountControl = {
                ViewerAccountControl(authState, account.available, account.signingIn, account::signIn, account::openSheet)
            }
        )
    }

    /** Subscriptions and You for a guest: their own page, with the way in. While an account comes back, a spinner. */
    val signInPage: @Composable (BrowseTab, Int, Int) -> Unit = { tab, title, body ->
        BrowsingNavigation(tab, openTab, openMore) { modifier ->
            Surface(modifier, color = MaterialTheme.colorScheme.background) {
                Column {
                    browsingHeader(stringResource(title))
                    if (signedIn) {
                        FullScreenLoading()
                    } else {
                        SignInPage(stringResource(title), stringResource(body), account.available, account.signingIn, account::signIn)
                    }
                }
            }
        }
    }
    var composingPost by remember(userId, acting?.id) { mutableStateOf(false) }

    // The Shorts player, for its own address and for every video opened by id that is a Short
    val shortsPage: @Composable (NavBackStackEntry, ShortsStart, VideoDetail?) -> Unit = { entry, start, first ->
        val player = playback.playerFor(entry)
        // The newest takes the place of the Short that is open: Back does not lead to it again
        val onTab: (BrowseTab) -> Unit = { tab ->
            when {
                tab != BrowseTab.SHORTS -> openTab(tab)
                start.id == null -> shortsRound++
                else -> nav.navigate(Routes.shorts()) { popUpTo(entry.destination.id) { inclusive = true } }
            }
        }
        BrowsingNavigation(BrowseTab.SHORTS, onTab, openMore, isBare = inPip) { modifier ->
            Box(modifier) {
                // Another start is another player: its first Short is on screen, not the page the last one was at
                key(start) {
                    ShortsRoute(
                        repository = container.catalog,
                        start = start,
                        first = first,
                        player = player,
                        blocks = container.blockStore,
                        people = ShortPeople(viewerRepo, userId, community, account::signIn) { nav.navigate(Routes.channel(it)) },
                        onBack = if (start.id == null) null else ({ nav.popBackStack() }),
                        onSearch = openSearch,
                        hooks = ShortsHooks(
                            credits = playerCredits,
                            // A guest's report is the website's page; with an account it is a sheet here
                            onReport = { openPage(ViewerReportUrls.videoUrl(it.id, locale.language, BuildConfig.WEB_HOST)) },
                            takePlace = { playback.takePlace(entry, it) },
                            window = ShortWindow(inPip, rememberPlayerPictureInPicture(pip, player)) {
                                pip?.decidesPlayback ?: inPip
                            },
                            onOpenUrl = { url ->
                                val link = AppLinkParser.parseInvocation(url, BuildConfig.WEB_HOST)
                                val route = link?.let { linkRoute(it.link, it.startSeconds) }
                                if (route != null) nav.navigate(route) else openExternal(context, url)
                            },
                            onEdit = { openPage("$siteRoot/studio/video/${Uri.encode(it.id)}/edit") },
                            download = watchActions(
                                context,
                                viewerRepo,
                                userId.takeIf { signedIn },
                                offlineDownloads,
                                locale.language,
                                openPage,
                                openPage
                            ).download,
                            onOtherVideo = { id ->
                                nav.navigate(Routes.watch(Uri.encode(id))) { popUpTo(entry.destination.id) { inclusive = true } }
                            },
                            record = { video ->
                                RecordWatchProgress(
                                    viewerRepo,
                                    signedIn,
                                    container.watchProgress,
                                    player,
                                    video.id,
                                    resumable = false,
                                    appScope = container.appScope
                                )
                            }
                        )
                    )
                }
            }
        }
    }
    NavHost(navController = nav, startDestination = Routes.HOME) {
        composable(
            Routes.SEARCH,
            arguments = listOf(
                navArgument("category") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) { entry ->
            BrowsingNavigation(null, openTab, openMore) { modifier ->
                Column(modifier) {
                    browsingHeader(null)
                    ViewerSearchScreen(
                        repository = container.catalog,
                        initialCategory = entry.arguments?.getString("category"),
                        onBack = null,
                        onOpen = openDiscoveryItem,
                        isBlocked = { channelId, name ->
                            container.blockStore.isChannelBlocked(channelId, name)
                        },
                        viewer = viewerRepo.takeIf { signedIn },
                        onSignIn = account::signIn,
                        isOwnChannel = hideSubscription,
                        start = { ExploreLink(openExplore) }
                    )
                }
            }
        }
        composable(Routes.EXPLORE) {
            BrowsingNavigation(BrowseTab.EXPLORE, openTab, openMore) { modifier ->
                Column(modifier) {
                    browsingHeader(stringResource(R.string.browse_explore))
                    ExploreScreen(
                        catalog = container.catalog,
                        live = container.live,
                        onCategory = { nav.navigate(Routes.search(it)) },
                        onVideo = { nav.navigate(Routes.watch(Uri.encode(it))) },
                        onChannel = { openDiscoveryItem("channel", it) },
                        onLive = { nav.navigate(Routes.live(Uri.encode(it))) },
                        isBlocked = container.blockStore::isChannelBlocked
                    )
                }
            }
        }
        composable(
            Routes.CHANNEL,
            arguments = listOf(
                navArgument("id") { type = NavType.StringType },
                navArgument("handle") {
                    type = NavType.BoolType
                    defaultValue = false
                }
            )
        ) { entry ->
            BrowsingNavigation(null, openTab, openMore) { modifier ->
                Column(modifier) {
                    browsingHeader(null)
                    PublicChannelScreen(
                        repository = container.catalog,
                        id = entry.arguments?.getString("id").orEmpty(),
                        byHandle = entry.arguments?.getBoolean("handle") ?: false,
                        onOpen = openDiscoveryItem,
                        isBlocked = container.blockStore::isChannelBlocked,
                        viewer = viewerRepo.takeIf { signedIn },
                        onSignIn = account::signIn,
                        isOwnChannel = hideSubscription,
                        live = container.live,
                        onShort = { channel, id -> nav.navigate(Routes.shorts(id, channel)) { launchSingleTop = true } }
                    )
                }
            }
        }
        composable(Routes.PLAYLIST, arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
            // The bottom navigation stays, as on Channel and Subscriptions.
            BrowsingNavigation(null, openTab, openMore) { modifier ->
                Column(modifier) {
                    browsingHeader(null)
                    val listId = entry.arguments?.getString("id").orEmpty()
                    PublicPlaylistScreen(
                        repository = container.catalog,
                        id = listId,
                        // A video opened from the list plays with the list's pane, and the list plays on (as on the web).
                        onVideo = { nav.navigate(Routes.watch(it, list = listId)) },
                        isBlocked = container.blockStore::isChannelBlocked
                    )
                }
            }
        }
        composable(
            Routes.SHORTS,
            arguments = listOf("start", "channel").map { name ->
                navArgument(name) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            } + navArgument("t") {
                type = NavType.LongType
                defaultValue = 0L
            }
        ) { entry ->
            val id = entry.arguments?.getString("start")
            shortsPage(entry, ShortsStart(id, entry.arguments?.getString("channel"), round = if (id == null) shortsRound else 0), null)
        }
        composable(Routes.ALL_SHORTS) {
            BrowsingNavigation(null, openTab, openMore) { modifier ->
                Column(modifier) {
                    browsingHeader(stringResource(ViewerR.string.collection_shorts))
                    AllShortsScreen(
                        container.catalog,
                        card = { it.toCard(locale) },
                        onShort = { nav.navigate(Routes.shorts(it)) },
                        isBlocked = container.blockStore::isChannelBlocked
                    )
                }
            }
        }
        composable(Routes.HOME) {
            val vm: HomeViewModel = viewModel(factory = HomeViewModel.Factory(container.catalog, locale.language))
            val timeline = rememberLatest(container.catalog, isKept = true)
            val timelineVideos = remember(timeline.videos, blockedEntries) { container.blockStore.filterVideos(timeline.videos) }
            val state by vm.state.collectAsStateWithLifecycle()
            val shorts by vm.shorts.collectAsStateWithLifecycle()
            KeepShortsFresh(shorts, vm::loadShorts)
            val liveVm: LiveListViewModel = viewModel(factory = LiveListViewModel.Factory(container.live))
            val live by liveVm.state.collectAsStateWithLifecycle()
            val filteredState = remember(state, blockedEntries) {
                when (val s = state) {
                    is HomeUiState.Content -> s.copy(rails = container.blockStore.filterRails(s.rails))
                    else -> s
                }
            }
            val ad = rememberPageAd(
                container.ads,
                AdSurface.HOME,
                AdLanguage.of(locale.language),
                accountState,
                container.appScope,
                allowed = filteredState is HomeUiState.Content,
                ready = !shorts.isLoading
            )
            val allLive = (live as? LiveListUiState.Content)?.list?.all.orEmpty()
            val filteredLive = remember(live, blockedEntries) { container.blockStore.filterLiveStreams(allLive) }
            BrowsingNavigation(BrowseTab.HOME, openTab, openMore) { modifier ->
                HomeScreen(
                    filteredState,
                    modifier = modifier,
                    onVideoClick = { nav.navigate(Routes.watch(it)) },
                    onRetry = {
                        vm.load()
                        liveVm.load()
                    },
                    // Settings, events and You are in More, as on the website: the header keeps search, notifications
                    // and the account, so the app name stays one line beside them on a phone.
                    onOpenSettings = null,
                    onOpenSearch = openSearch,
                    onOpenUpload = if (uploadEnabled) ({ openStudio(true) }) else null,
                    timeline = timeline,
                    timelineVideos = timelineVideos,
                    shorts = remember(shorts, blockedEntries) {
                        shorts.copy(videos = container.blockStore.filterVideos(shorts.videos))
                    },
                    onShort = { nav.navigate(Routes.shorts(it)) },
                    onAllShorts = { nav.navigate(Routes.ALL_SHORTS) },
                    ad = adRow(ad, openPage),
                    exploreLink = { ExploreLink(openExplore) },
                    yourLibrary = if (signedIn && viewerRepo != null) {
                        {
                            HomeLibraryLinks { nav.navigate(Routes.youList(it)) }
                        }
                    } else {
                        null
                    },
                    liveRail = { width ->
                        LiveRail(
                            filteredLive,
                            onOpen = { nav.navigate(Routes.live(it)) },
                            onSeeAll = { nav.navigate(Routes.LIVE_LIST) },
                            cardWidth = width
                        )
                    },
                    hasLive = filteredLive.isNotEmpty(),
                    allBlocked = allLive.isNotEmpty() ||
                        (state as? HomeUiState.Content)?.rails?.any { it.videos.isNotEmpty() } == true ||
                        (timeline.videos.isNotEmpty() && timelineVideos.isEmpty()),
                    notificationBadgeCount = badgeCount,
                    onOpenNotifications = if (signedIn && container.notifications != null) ({ notificationsOpen = true }) else null,
                    accountControl = {
                        ViewerAccountControl(
                            state = authState,
                            signInAvailable = account.available,
                            signingIn = account.signingIn,
                            onSignIn = account::signIn,
                            onOpenAccount = account::openSheet
                        )
                    }
                )
            }
        }
        composable(
            Routes.WATCH,
            arguments = listOf(
                navArgument("id") { type = NavType.StringType },
                navArgument("t") {
                    type = NavType.LongType
                    defaultValue = 0L
                },
                navArgument("list") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) { entry ->
            val id = entry.arguments?.getString("id").orEmpty()
            val startSeconds = entry.arguments?.getLong("t") ?: 0L
            val listId = entry.arguments?.getString("list")?.takeIf { it.isNotBlank() }
            val device = container.watchProgress
            val positions = remember(viewerRepo, signedIn, device) { savedPositions(viewerRepo, signedIn, device) }
            val vm: WatchViewModel = viewModel(
                key = id + listId.orEmpty(),
                factory = WatchViewModel.Factory(container.catalog, id, positions, listId)
            )
            val state by vm.state.collectAsStateWithLifecycle()
            val filteredState = remember(state, blockedEntries) {
                when (val s = state) {
                    is WatchUiState.Content -> s.copy(related = container.blockStore.filterVideos(s.related))
                    else -> s
                }
            }
            val currentVideo = (filteredState as? WatchUiState.Content)?.video
            if (currentVideo?.opensAsShort == true) {
                shortsPage(entry, ShortsStart(id, listId = listId), currentVideo)
                return@composable
            }
            // The channel, or one credited on the video
            val blockedHere = remember(currentVideo, blockedEntries) {
                currentVideo?.summary?.let {
                    blockedChannels(it.channelId, it.channelName, it.collaborators, container.blockStore::isChannelBlocked)
                }.orEmpty()
            }
            val isChannelBlocked = blockedHere.isNotEmpty()
            val ad = rememberPageAd(
                container.ads,
                AdSurface.WATCH,
                AdLanguage.of(locale.language),
                accountState,
                container.appScope,
                allowed = currentVideo?.adsAllowed == true && !isChannelBlocked,
                // In picture-in-picture there is only the player: no card could show
                ready = currentVideo != null && !inPip,
                page = id
            )
            val player = playback.playerFor(entry)
            var fullscreen by rememberFullscreen(inPip, onFullscreen)
            if (currentVideo != null && !isChannelBlocked) {
                RecordWatchProgress(
                    viewerRepo,
                    signedIn,
                    device,
                    player,
                    currentVideo.id,
                    resumable = !currentVideo.isShort && !currentVideo.isLive,
                    appScope = container.appScope
                )
            }
            val autoplayPref = container.autoplay
            LaunchedEffect(autoplayPref, viewerRepo, signedIn) { autoplayPref?.attach(viewerRepo.takeIf { signedIn }) }
            val autoplayOn = autoplayPref?.on?.collectAsStateWithLifecycle()?.value ?: true

            var reportVideo by remember { mutableStateOf<VideoDetail?>(null) }
            val safety = remember(player, userId) {
                WatchSafetyActions(
                    onReportVideo = { reportVideo = it },
                    onBlockChannel = {
                        player?.stop()
                        player?.clearMediaItems()
                        container.blockStore.blockChannel(it.summary.channelId, it.summary.channelName)
                        nav.popBackStack()
                    },
                    // The account's channels' videos are its own: no Report or Block
                    isOwn = { video -> ViewerOwnership(userId, community.ownChannels).ownsChannel(video.summary.channelId) }
                )
            }
            val reportFor = reportVideo.takeUnless { inPip }
            if (reportFor != null && viewerRepo != null && signedIn) {
                VideoReportSheet(viewerRepo, reportFor, context) { reportVideo = null }
            }
            // Links in a description: the app's own screens open here, any other page outside.
            val openLink: (String) -> Unit = { url ->
                val route = AppLinkParser.parseInvocation(url, BuildConfig.WEB_HOST)?.let { linkRoute(it.link, it.startSeconds) }
                if (route != null) nav.navigate(route) else openExternal(context, url)
            }
            val watchActions = watchActions(
                context,
                viewerRepo,
                userId.takeIf { signedIn },
                downloadsOn = offlineDownloads,
                language = locale.language,
                openLink = openLink,
                openPage = openPage
            )
            WatchScreen(
                state = filteredState,
                player = player,
                isFullscreen = fullscreen,
                isInPictureInPicture = inPip,
                onToggleFullscreen = { fullscreen = !fullscreen },
                onVideoClick = { nav.navigate(Routes.watch(it)) },
                onRetry = vm::load,
                safety = safety,
                isChannelBlocked = isChannelBlocked,
                blockedChannelName = blockedHere.firstOrNull()?.let { (id, _) ->
                    currentVideo?.summary?.collaborators?.firstOrNull { it.id == id }?.label(locale.language)
                },
                onUnblockChannel = blockedHere.firstOrNull()?.let { (id, name) -> { container.blockStore.unblockChannel(id, name) } },
                startPositionMs = playback.startMsFor(entry) ?: (startSeconds * MILLIS_PER_SECOND),
                engagement = remember(viewerRepo, userId, community) {
                    viewerRepo?.let {
                        watchEngagementSlots(it, userId, onSignIn = account::signIn, community = community) { channel ->
                            nav.navigate(Routes.channel(channel))
                        }
                    }
                },
                onChannelClick = { nav.navigate(Routes.channel(it)) },
                playback = WatchPlayback(
                    autoplay = autoplayOn,
                    onAutoplayChange = autoplayPref?.let { pref -> pref::set },
                    credits = playerCredits,
                    captionDownload = captionDownload,
                    // "Report a problem" is the in-app report, so only a signed-in viewer gets it (the website's rule).
                    onReportProblem = safety.onReportVideo.takeIf { signedIn && viewerRepo != null },
                    onOpenUrl = openPage
                ),
                actions = watchActions,
                playlist = listId?.let { list ->
                    WatchPlaylist(
                        listId = list,
                        onRetry = vm::retryPlaylist,
                        onPlay = { video, _ ->
                            nav.navigate(Routes.watch(video.id, list = list)) {
                                // Moving through a list replaces the page, so Back leaves the list instead of stepping back through it.
                                popUpTo(entry.destination.id) { inclusive = true }
                            }
                        }
                    )
                },
                onRetryRelated = vm::retryRelated,
                ad = adRow(ad, openPage),
                belowAdWaits = ad?.isHolding == true,
                pip = rememberPlayerPictureInPicture(pip, player)
            )
        }
        composable(Routes.LIVE_LIST) {
            val vm: LiveListViewModel = viewModel(factory = LiveListViewModel.Factory(container.live))
            val state by vm.state.collectAsStateWithLifecycle()
            val filteredState = remember(state, blockedEntries) {
                when (val s = state) {
                    is LiveListUiState.Content -> s.copy(
                        list = s.list.copy(
                            onAir = container.blockStore.filterLiveStreams(s.list.onAir),
                            coming = container.blockStore.filterLiveStreams(s.list.coming)
                        )
                    )
                    else -> s
                }
            }
            Column(Modifier.fillMaxSize()) {
                BrowsingHeader(onBack = { nav.popBackStack() }, onSearch = openSearch)
                LiveListScreen(filteredState, onOpen = { nav.navigate(Routes.live(it)) }, onEvent = vm::choose, onRetry = vm::load)
            }
        }
        composable(Routes.LIVE, arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
            LiveWatchRoute(
                container = container,
                id = entry.arguments?.getString("id").orEmpty(),
                inPip = inPip,
                pip = pip,
                onFullscreen = onFullscreen,
                openPage = openPage,
                player = playback.playerFor(entry),
                onNavigateBack = { nav.popBackStack() },
                chat = viewerRepo?.let { repo -> LiveChatHooks(repo, userId, community, account::signIn) },
                credits = CreditHooks(viewerRepo, userId, community::ownChannels, account::signIn) { nav.navigate(Routes.channel(it)) }
            )
        }
        composable(Routes.POST, arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
            val id = entry.arguments?.getString("id").orEmpty()
            if (viewerRepo == null) {
                LaunchedEffect(id) {
                    openPage(postSiteUrl(id, locale.language))
                    nav.popBackStack()
                }
            } else {
                PostRoute(
                    repository = viewerRepo,
                    userId = userId,
                    postId = id,
                    canManage = acting?.can("post.manage") == true,
                    community = community,
                    onSignIn = account::signIn,
                    onBack = { nav.popBackStack() },
                    onOpenVideo = { nav.navigate(Routes.watch(it)) },
                    onOpenOnSite = { openPage(postSiteUrl(id, locale.language)) }
                )
            }
        }
        composable(Routes.SUBSCRIPTIONS) {
            if (viewerRepo == null || userId == null) {
                signInPage(BrowseTab.SUBSCRIPTIONS, R.string.browse_subscriptions, R.string.browse_subscriptions_guest)
            } else {
                BrowsingNavigation(BrowseTab.SUBSCRIPTIONS, openTab, openMore) { modifier ->
                    Column(modifier) {
                        SubscriptionFeed(
                            repository = viewerRepo,
                            userId = userId,
                            onAllSubscriptions = { nav.navigate(Routes.ALL_SUBSCRIPTIONS) { launchSingleTop = true } },
                            onFindChannels = openExplore,
                            onVideo = { nav.navigate(Routes.watch(Uri.encode(it))) },
                            filter = { videos -> container.blockStore.filterVideos(videos) },
                            onChannel = { openDiscoveryItem("channel", it) },
                            channelBlocked = container.blockStore::isChannelBlocked,
                            header = { browsingHeader(stringResource(R.string.browse_subscriptions)) }
                        )
                    }
                }
            }
        }
        composable(Routes.ALL_SUBSCRIPTIONS) {
            if (viewerRepo == null || userId == null) {
                LaunchedEffect(Unit) { nav.popBackStack() }
            } else {
                BrowsingNavigation(BrowseTab.SUBSCRIPTIONS, openTab, openMore) { modifier ->
                    Column(modifier) {
                        browsingHeader(stringResource(ViewerR.string.subs_all))
                        AllSubscriptions(
                            rememberSubscriptions(viewerRepo, userId),
                            onChannel = { openDiscoveryItem("channel", it.id) },
                            onFindChannels = openExplore,
                            isBlocked = container.blockStore::isChannelBlocked
                        )
                    }
                }
            }
        }
        composable(Routes.STUDIO_POSTS) {
            if (acting == null || !acting.can("post.manage") || viewerRepo == null) {
                LaunchedEffect(Unit) { nav.popBackStack() }
            } else {
                StudioPostsScreen(
                    repository = viewerRepo,
                    channelId = acting.id,
                    onBack = { nav.popBackStack() },
                    onCreate = { composingPost = true },
                    onPost = { nav.navigate(Routes.post(it)) }
                )
            }
        }
        composable(Routes.YOU) {
            if (!signedIn || viewerRepo == null) {
                signInPage(BrowseTab.YOU, R.string.browse_nav_library, R.string.browse_library_guest)
            } else {
                val hub: LibraryHubViewModel = viewModel(key = "you-hub-$userId") { LibraryHubViewModel(viewerRepo) }
                val hubState by hub.state.collectAsStateWithLifecycle()
                BrowsingNavigation(BrowseTab.YOU, openTab, openMore) { modifier ->
                    Column(modifier) {
                        browsingHeader(stringResource(ViewerR.string.viewer_library))
                        LibraryHubScreen(
                            state = hubState,
                            onOpen = { nav.navigate(Routes.youList(it)) { launchSingleTop = true } },
                            onVideo = { nav.navigate(Routes.watch(Uri.encode(it))) },
                            onPlaylist = { openPage("${BuildConfig.WEB_BASE_URL}/${locale.language}/playlist/${Uri.encode(it.id)}") },
                            onRetry = hub::load
                        )
                    }
                }
            }
        }
        composable(Routes.YOU_LIST, arguments = listOf(navArgument("list") { type = NavType.StringType })) { entry ->
            val list = LibraryList.from(entry.arguments?.getString("list"))
            // A signed-in account has a user id: no id is a guest.
            if (viewerRepo == null || list == null || userId == null) {
                LaunchedEffect(Unit) { nav.popBackStack() }
            } else {
                LibraryRoute(
                    repository = viewerRepo,
                    list = list,
                    userId = userId,
                    onBack = { nav.popBackStack() },
                    onVideo = { nav.navigate(Routes.watch(it)) },
                    openPage = openPage,
                    onSignIn = account::signIn,
                    onSearch = openSearch,
                    onWatchLater = { nav.navigate(Routes.youList(LibraryList.WATCH_LATER)) },
                    duplicates = container.duplicates.takeIf { duplicatesEnabled && list == LibraryList.PLAYLISTS },
                    onDuplicatesOff = {
                        duplicatesEnabled = false
                        refreshViewerFeatures()
                    }
                )
            }
        }
        composable(Routes.PROFILE) {
            if (personalRepo == null || userId == null) {
                LaunchedEffect(Unit) { nav.popBackStack() }
            } else {
                ProfileRoute(
                    repository = personalRepo,
                    userId = userId,
                    locale = locale,
                    onBack = { nav.popBackStack() },
                    openPage = openPage,
                    onSaved = { savedFace = it },
                    onSignIn = account::signIn
                )
            }
        }
        composable(Routes.PRIVACY) {
            if (personalRepo == null || userId == null) {
                LaunchedEffect(Unit) { nav.popBackStack() }
            } else {
                PrivacyRoute(
                    repository = personalRepo,
                    userId = userId,
                    locale = locale,
                    usageData = telemetryEnabled,
                    onUsageData = { enabled -> scope.launch { setUsageData(container, enabled) } },
                    onBack = { nav.popBackStack() },
                    openPage = openPage,
                    onDeleteAccount = account::deleteAccount,
                    onSignIn = account::signIn
                )
            }
        }
    }
    moreOpen?.let { menu ->
        val actions = buildList<Pair<Int, () -> Unit>> {
            if (menu.hasExplore) add(R.string.browse_explore to openExplore)
            if (signedIn && viewerRepo != null) {
                add(R.string.browse_subscriptions to { nav.navigate(Routes.SUBSCRIPTIONS) })
                add(R.string.browse_library to { nav.navigate(Routes.YOU) })
                add(ViewerR.string.viewer_manage_playlists to { nav.navigate(Routes.youList(LibraryList.PLAYLISTS)) })
                add(R.string.browse_history to { nav.navigate(Routes.youList(LibraryList.HISTORY)) })
                add(R.string.browse_watch_later to { nav.navigate(Routes.youList(LibraryList.WATCH_LATER)) })
                add(R.string.browse_liked to { nav.navigate(Routes.youList(LibraryList.LIKED)) })
                add(R.string.browse_privacy to { nav.navigate(Routes.PRIVACY) })
            }
            if (eventCalendarEnabled && container.events != null) {
                add(R.string.browse_events to { eventsOpen = true })
            }
            add(DesignR.string.aun_theme_and_language to { themeOpen = true })
            add(R.string.browse_settings to { settingsOpen = true })
            add(R.string.browse_about to { openPage("$siteRoot/about") })
            add(R.string.browse_guidelines to { openPage("$siteRoot/community-guidelines") })
            add(R.string.browse_contact to { openPage("$siteRoot/contact") })
        }
        BrowsingMore(actions, menu.current) { moreOpen = null }
    }
    val notifications = container.notifications
    if (notificationsOpen && signedIn && notifications != null) {
        NotificationsSheet(
            repository = notifications,
            quietHoursEnabled = quietHoursEnabled,
            onBadgeChange = { badgeCount = it },
            onOpenAction = { path, _ ->
                notificationsOpen = false
                openSitePath(path)
            },
            onDismiss = { notificationsOpen = false }
        )
    }
    val events = container.events
    if (eventsOpen && eventCalendarEnabled && events != null) {
        EventsCalendarSheet(
            repository = events,
            onSearch = {
                eventsOpen = false
                openSearch()
            },
            onOpenEvent = { event ->
                eventsOpen = false
                openSitePath(event.watchPath)
            },
            onDismiss = { eventsOpen = false }
        )
    }
    if (settingsOpen) {
        DisplaySettingsSheet(
            theme = theme,
            language = AppLanguage.current(context),
            deviceLanguage = AppLanguage.device(context),
            onTheme = { scope.launch { container.displayPrefs.setTheme(it) } },
            onLanguage = { AppLanguage.set(context, it) },
            onDismiss = { settingsOpen = false },
            onOpenUrl = openPage,
            webHost = BuildConfig.WEB_HOST,
            telemetryEnabled = telemetryEnabled,
            onTelemetryChanged = { enabled -> scope.launch { setUsageData(container, enabled) } },
            onOpenBlockedList = {
                settingsOpen = false
                blockedListOpen = true
            }
        )
    }
    if (themeOpen) ThemeAndLanguageSheet(container.displayPrefs, onDismiss = { themeOpen = false })
    val accountDestinations = mutableListOf(
        ViewerAccountDestination(
            stringResource(DesignR.string.aun_theme_and_language),
            Icons.Filled.Palette,
            "account-theme-language",
            languageChoiceLabel()
        ) { themeOpen = true },
        ViewerAccountDestination(stringResource(R.string.browse_settings), Icons.Filled.Settings, "account-settings") {
            settingsOpen = true
        }
    )
    if (creatorNavigation.studio || channels.isNotEmpty()) {
        accountDestinations.add(
            ViewerAccountDestination(stringResource(R.string.browse_studio), Icons.Filled.VideoCameraFront, "account-studio") {
                openStudio(false)
            }
        )
        container.studioApp?.takeIf { !it.isInstalled }?.storeUrl?.let { store ->
            accountDestinations.add(
                ViewerAccountDestination(stringResource(R.string.browse_get_studio), Icons.Filled.GetApp, "account-get-studio") {
                    openPage(store)
                }
            )
        }
    }
    if (acting?.can("post.manage") == true) {
        accountDestinations.add(
            ViewerAccountDestination(stringResource(R.string.browse_channel_posts), Icons.AutoMirrored.Filled.Article, "account-posts") {
                nav.navigate(Routes.STUDIO_POSTS)
            }
        )
    }
    if (creatorNavigation.pendingInvites > 0) {
        val label = aunString(R.string.browse_channel_invites, creatorNavigation.pendingInvites)
        accountDestinations.add(
            ViewerAccountDestination(label, Icons.Filled.PersonAdd, "account-invites") {
                openPage("$siteRoot/settings/channel-invites")
            }
        )
    }
    if (composingPost && viewerRepo != null && userId != null) {
        var agreed by remember { mutableStateOf(community.terms.isAccepted(userId)) }
        if (agreed) {
            var postedId by remember { mutableStateOf("") }
            ViewerPostDialog(R.string.post_create, "", { composingPost = false }, { text ->
                postedId = viewerRepo.createTextPost(text)
            }, {
                composingPost = false
                nav.navigate(Routes.post(postedId))
            }, community.identity)
        } else {
            CommunityTerms(community, {
                community.terms.accept(userId)
                agreed = true
            }, { composingPost = false })
        }
    }
    ViewerAccountDialogs(
        account,
        personal,
        sheetIdentity = authState as? AuthState.SignedIn,
        identities = {
            if (personal is AuthState.SignedIn && (channels.isNotEmpty() || restoringChannel)) {
                IdentityRows(personal, channels, active?.activeChannelId, locale.language) {
                    identities?.select(personal.accountId, it, channels)
                }
                HorizontalDivider(Modifier.padding(vertical = FanousTokens.Spacing.xs))
                YourChannels(channels, onOpen = {
                    account.sheetOpen = false
                    openDiscoveryItem("channel", it)
                })
                HorizontalDivider(Modifier.padding(vertical = FanousTokens.Spacing.xs))
            }
        },
        onEditProfile = { nav.navigate(Routes.PROFILE) { launchSingleTop = true } },
        onPrivacy = { nav.navigate(Routes.PRIVACY) { launchSingleTop = true } },
        destinations = accountDestinations
    )
    if (blockedListOpen) {
        BlockedListDialog(
            entries = blockedEntries,
            onUnblock = container.blockStore::unblock,
            onDismiss = { blockedListOpen = false }
        )
    }
}

/** The usage-data switch (settings sheet and Privacy & data): on only when the telemetry service takes it. */
internal suspend fun setUsageData(container: ViewerContainer, enabled: Boolean) {
    val on = enabled && container.telemetry.setConsent(TelemetryConsent.FULL)
    if (!on) container.telemetry.setConsent(TelemetryConsent.OFF)
    container.displayPrefs.setTelemetryEnabled(on)
}

@Composable
private fun LiveWatchRoute(
    container: ViewerContainer,
    id: String,
    inPip: Boolean,
    pip: ViewerPictureInPicture?,
    onFullscreen: (Boolean) -> Unit,
    openPage: (String) -> Unit,
    player: Player?,
    onNavigateBack: () -> Unit,
    chat: LiveChatHooks? = null,
    credits: CreditHooks
) {
    val factory = LiveWatchViewModel.Factory(id, container.live, container.catalog) {
        anyBlocked(it.channelId, it.channelName, it.collaborators, container.blockStore::isChannelBlocked)
    }
    val vm: LiveWatchViewModel = viewModel(key = id, factory = factory)
    val state by vm.state.collectAsStateWithLifecycle()
    val blockedEntries by container.blockStore.entries.collectAsStateWithLifecycle()
    val filteredState = remember(state, blockedEntries) {
        when (val s = state) {
            is LiveWatchUiState.Content -> s.copy(
                content = s.content.copy(
                    messages = container.blockStore.filterMessages(s.content.messages),
                    pinned = s.content.pinned?.takeUnless { container.blockStore.isChatUserBlocked(it.userId, it.authorName) }
                )
            )
            else -> s
        }
    }
    val currentStream = (filteredState as? LiveWatchUiState.Content)?.content?.stream
    val blockedHere = remember(currentStream, blockedEntries) {
        currentStream?.let {
            blockedChannels(it.channelId, it.channelName, it.collaborators, container.blockStore::isChannelBlocked)
        }.orEmpty()
    }
    var fullscreen by rememberFullscreen(inPip, onFullscreen)
    val locale = currentLocale()

    RunLive(vm, player)
    var reportMessage by remember { mutableStateOf<LiveChatMessage?>(null) }
    val chatControls = chat?.let { LiveChatControlsFor(it, id, vm, reportMessage) { reportMessage = null } }
    val safety = remember(locale.language, player, chat?.userId) {
        LiveSafetyActions(
            onReportStream = {
                openPage(ViewerReportUrls.liveStreamUrl(it.id, locale.language, BuildConfig.WEB_HOST))
            },
            onReportChannel = {
                val channelId = it.channelId?.takeIf { id -> id.isNotBlank() }
                if (channelId != null) {
                    openPage(ViewerReportUrls.channelUrl(channelId, locale.language, BuildConfig.WEB_HOST))
                }
            },
            onBlockChannel = {
                player?.stop()
                player?.clearMediaItems()
                container.blockStore.blockChannel(it.channelId, it.channelName)
                onNavigateBack()
            },
            onReportMessage = { stream, msg ->
                if (chat?.userId != null) {
                    reportMessage = msg
                } else {
                    openPage(ViewerReportUrls.liveChatUrl(stream.id, msg.id, locale.language, BuildConfig.WEB_HOST))
                }
            },
            onBlockUser = { container.blockStore.blockChatUser(it.userId, it.authorName) },
            isOwnStream = { stream ->
                chat != null && ViewerOwnership(chat.userId, chat.community.ownChannels).ownsChannel(stream.channelId)
            },
            isOwnMessage = { msg -> chat != null && ViewerOwnership(chat.userId).wrote(msg.userId, null) }
        )
    }
    LiveWatchScreen(
        state = filteredState,
        player = player,
        isFullscreen = fullscreen,
        isInPictureInPicture = inPip,
        onToggleFullscreen = { fullscreen = !fullscreen },
        onReturnToLive = {
            val moment = vm.returnToLive()
            player?.let { if (moment == null) it.seekToDefaultPosition() else it.seekTo(moment) }
            player?.play()
        },
        onRetry = vm::load,
        safety = safety,
        isChannelBlocked = blockedHere.isNotEmpty(),
        blockedChannelName = blockedHere.firstOrNull()?.let { (id, _) ->
            currentStream?.collaborators?.firstOrNull { it.id == id }?.label(locale.language)
        },
        onUnblockChannel = blockedHere.firstOrNull()?.let { (id, name) -> { container.blockStore.unblockChannel(id, name) } },
        credit = { stream, credit -> VideoCreditBlock(stream.id, credit, credits) },
        chatControls = chatControls,
        pip = rememberPlayerPictureInPicture(pip, player)
    )
}

private const val MILLIS_PER_SECOND = 1_000L

private const val LARGE_WINDOW_DP = 600

@Composable
internal fun rememberFullscreen(inPip: Boolean, onFullscreen: (Boolean) -> Unit): MutableState<Boolean> {
    // Folding crosses this boundary. Rotating a phone to play video retains its smallest width.
    val large = LocalConfiguration.current.smallestScreenWidthDp >= LARGE_WINDOW_DP
    val fullscreen = remember(large, inPip) { mutableStateOf(false) }
    val applyFullscreen by rememberUpdatedState(onFullscreen)
    if (fullscreen.value) {
        LifecycleResumeEffect(fullscreen) {
            applyFullscreen(true)
            onPauseOrDispose {
                fullscreen.value = false
                applyFullscreen(false)
            }
        }
    }
    BackHandler(enabled = fullscreen.value) { fullscreen.value = false }
    return fullscreen
}
