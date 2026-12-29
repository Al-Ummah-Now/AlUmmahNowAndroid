package net.alummahnow.admin.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.alummahnow.admin.AdminLocale
import net.alummahnow.admin.AdminServices
import net.alummahnow.admin.R
import net.alummahnow.admin.board.AdminFailure
import net.alummahnow.admin.board.BoardPage
import net.alummahnow.admin.board.BoardSection
import net.alummahnow.admin.board.BoardState
import net.alummahnow.admin.board.Refreshable
import net.alummahnow.admin.push.AdminNotifications
import net.alummahnow.admin.push.AdminPush
import net.alummahnow.admin.push.PushState
import net.alummahnow.admin.queue.QueueRows
import net.alummahnow.admin.queue.QueueScreen
import net.alummahnow.admin.queue.QueueViewModel
import net.alummahnow.admin.review.DecisionRequest
import net.alummahnow.admin.review.ReviewScreen
import net.alummahnow.admin.review.ReviewViewModel
import net.alummahnow.admin.widgets.AdminTap
import net.alummahnow.admin.widgets.AdminWidgets
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.admin.AdminDecision
import net.alummahnow.core.bridge.admin.CaptureEvent
import net.alummahnow.core.bridge.admin.ReviewDecision
import net.alummahnow.core.bridge.admin.ReviewError
import net.alummahnow.core.bridge.admin.ReviewItem
import net.alummahnow.core.bridge.admin.ReviewTab
import net.alummahnow.core.bridge.admin.StaffProfile
import net.alummahnow.core.bridge.telemetry.TelemetryConsent
import net.alummahnow.design.format.LocalBrandText
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.language.AppLanguage
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.SystemBarsFollowTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.design.theme.rememberSiteTheme
import net.alummahnow.feature.passkey.PasskeyHost
import net.alummahnow.feature.passkey.PasskeyUiState
import net.alummahnow.feature.passkey.PasskeyViewModel
import net.alummahnow.feature.passkey.rememberPasskeyAuthenticator

/** What to open once the device is unlocked. */
sealed interface OpenTarget {
    /** An item from a notification; [claim] when the reviewer tapped Claim. */
    data class Review(val reviewId: String, val claim: Boolean) : OpenTarget

    /** The page a widget or an alert was tapped for. */
    data class Page(val tap: AdminTap) : OpenTarget
}

/** How long the undo toast stays (AD8). After that, History has "Reverse decision" while the server allows it. */
const val UNDO_TOAST_MS = 10_000L

/** A revealed item blurs again after this long without interaction. */
const val REVEAL_IDLE_MS = 60_000L

/**
 * The Admin app: sign-in (staff only), device unlock, the review queue and the review screen. Light or Dark only: the
 * first launch follows the device, then the reviewer's explicit choice.
 */
@Composable
fun AdminApp(
    services: AdminServices,
    redirects: Flow<String>,
    openTargets: MutableStateFlow<OpenTarget?>,
    captures: Flow<Unit>,
    deviceSecure: () -> Boolean,
    openInBrowser: (String) -> Boolean,
    requestUnlock: () -> Unit,
    onLanguageChanged: () -> Unit,
    widgets: AdminWidgets? = null,
    clock: () -> Instant = Instant::now
) {
    var dark by remember { mutableStateOf(services.prefs.dark) }
    val systemDark = isSystemInDarkTheme()
    val isDark = dark ?: systemDark
    val context = LocalContext.current
    AunTheme(mode = if (isDark) ThemeMode.DARK else ThemeMode.LIGHT, site = rememberSiteTheme(services.siteTheme)) {
        SystemBarsFollowTheme()
        CompositionLocalProvider(LocalBrandText provides services.brandText(currentLocale().language)) {
            AdminContent(
                services, redirects, openTargets, captures, deviceSecure, openInBrowser, requestUnlock, clock, widgets,
                dark = isDark,
                onDark = {
                    services.prefs.dark = it
                    dark = it
                },
                onLanguage = {
                    if (it != AdminLocale.choice(context, services.prefs)) {
                        AdminLocale.choose(context, services.prefs, it)
                        onLanguageChanged()
                    }
                }
            )
        }
    }
}

@Composable
private fun rememberNow(clock: () -> Instant): Instant {
    var now by remember { mutableStateOf(clock()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(TICK_MS)
            now = clock()
        }
    }
    return now
}

private const val TICK_MS = 60_000L

@Composable
private fun AdminContent(
    services: AdminServices,
    redirects: Flow<String>,
    openTargets: MutableStateFlow<OpenTarget?>,
    captures: Flow<Unit>,
    deviceSecure: () -> Boolean,
    openInBrowser: (String) -> Boolean,
    requestUnlock: () -> Unit,
    clock: () -> Instant,
    widgets: AdminWidgets?,
    dark: Boolean,
    onDark: (Boolean) -> Unit,
    onLanguage: (String?) -> Unit
) {
    val session: SessionViewModel = viewModel { SessionViewModel(services) }
    val signIn by session.signIn.collectAsStateWithLifecycle()
    val profile by session.profile.collectAsStateWithLifecycle()
    val active by services.session.active.collectAsStateWithLifecycle()
    val locked by services.lock.locked.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var secure by remember { mutableStateOf(deviceSecure()) }

    LaunchedEffect(Unit) { redirects.collect { session.complete(it) } }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        session.browserClosed()
        secure = deviceSecure()
        scope.launch { services.telemetry.flush() }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { services.telemetry.persist() }

    fun open(url: String?) {
        if (url != null && !openInBrowser(url)) session.noBrowser()
    }

    val alerts = remember(services) { AdminPush(services.pushDevice, services.push, services.prefs) }
    val signOut: () -> Unit = {
        scope.launch {
            // The push device first (it needs the token), then the session.
            alerts.signOut(keepToken = services.othersSignedIn())
            session.signOut()?.let { openInBrowser(it) }
        }
    }

    val passkeys: PasskeyViewModel = viewModel { PasskeyViewModel(services.session, services.telemetry) }
    val passkeyState by passkeys.state.collectAsStateWithLifecycle()
    val passkeyAddHidden by passkeys.addHidden.collectAsStateWithLifecycle()
    val authenticator = rememberPasskeyAuthenticator()
    PasskeyHost(
        passkeys,
        onOtherWay = { open(session.beginSignIn()) },
        // A fresh browser sign-in of the same person; then the add runs again by itself.
        onSignInAgain = { open(session.requireStepUp(force = true) { passkeys.signedIn(services.session.active.value) }) },
        onSignedIn = session::passkeySignedIn
    )

    val account = active
    val board: BoardViewModel? = services.board?.let { viewModel(key = "board") { BoardViewModel(it, clock) } }
    SideEffect {
        board?.onFailure = { why ->
            when (why) {
                AdminFailure.SIGNED_OUT -> scope.launch {
                    alerts.signOut(keepToken = services.othersSignedIn())
                    session.signInEnded()
                }
                AdminFailure.PASSKEY -> session.passkeyIsNeeded()
                else -> Unit
            }
        }
    }
    // What one account read never waits for the next.
    val hasEnded = account == null || profile == ProfileState.NotStaff || profile == ProfileState.PasskeyRequired
    LaunchedEffect(hasEnded) { if (hasEnded) board?.forget() }
    when {
        account == null || !secure -> {
            AdminSignInScreen(
                signIn,
                deviceSecure = secure,
                onSignIn = { open(session.beginSignIn()) },
                onLanguage = onLanguage,
                passkeySupported = authenticator.isSupported,
                passkeyWorking = passkeyState == PasskeyUiState.Working(adding = false),
                onPasskey = { passkeys.signIn(authenticator) { session.passkeySignedIn() } }
            )
            return
        }
        locked -> {
            LockScreen(onUnlock = requestUnlock)
            return
        }
    }
    LaunchedEffect(account.userId) { session.loadProfile() }
    val onAddPasskey = if (authenticator.isSupported && account.userId !in passkeyAddHidden) {
        { passkeys.add(authenticator) }
    } else {
        null
    }
    when (val p = profile) {
        ProfileState.Loading -> LoadingScreen()
        ProfileState.PasskeyRequired -> PasskeyNeededScreen(
            working = passkeyState is PasskeyUiState.Working,
            onPasskey = { passkeys.signIn(authenticator) { session.passkeySignedIn() } }.takeIf { authenticator.isSupported },
            onAdd = onAddPasskey,
            onSignOut = signOut
        )
        ProfileState.NotStaff -> NotStaffScreen(onSignOut = signOut)
        ProfileState.Offline, ProfileState.Failed -> ProfileErrorScreen(p == ProfileState.Offline, session::loadProfile, signOut)
        is ProfileState.Ready -> StaffHome(
            services, session, alerts, board, p.profile, openTargets, captures, clock, widgets, dark, onDark, onLanguage, signOut,
            requireStepUp = { force, action -> open(session.requireStepUp(force, action)) },
            open = ::open,
            onAddPasskey = onAddPasskey
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StaffHome(
    services: AdminServices,
    session: SessionViewModel,
    alerts: AdminPush,
    board: BoardViewModel?,
    profile: StaffProfile,
    openTargets: MutableStateFlow<OpenTarget?>,
    captures: Flow<Unit>,
    clock: () -> Instant,
    widgets: AdminWidgets?,
    dark: Boolean,
    onDark: (Boolean) -> Unit,
    onLanguage: (String?) -> Unit,
    onSignOut: () -> Unit,
    requireStepUp: (Boolean, () -> Unit) -> Unit,
    open: (String?) -> Unit,
    onAddPasskey: (() -> Unit)?
) {
    val context = LocalContext.current
    val language = currentLocale().language
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val now = rememberNow(clock)
    val online = rememberOnline()
    val push by session.push.collectAsStateWithLifecycle()
    val notice by session.notice.collectAsStateWithLifecycle()
    val account by services.session.active.collectAsStateWithLifecycle()
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var telemetryEnabled by remember { mutableStateOf(services.prefs.telemetryEnabled) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var reblurTick by remember { mutableLongStateOf(0L) }
    var boardState by remember { mutableStateOf<BoardState?>(null) }
    var isWide by remember { mutableStateOf(false) }

    // Alerts: ask for notification permission (Android 13+), then register this install with app "admin".
    suspend fun syncAlerts() {
        session.push.value = alerts.sync(language)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { scope.launch { syncAlerts() } }
    LaunchedEffect(profile.userId) {
        val mustAsk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (mustAsk && services.pushDevice.isConfigured && !services.prefs.alertsOff) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            syncAlerts()
        }
    }
    // Back from the system's settings, where this app's notifications may have been allowed or blocked.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val shown = push
        if (shown != null && (shown == PushState.BLOCKED) == services.pushDevice.isAllowed) scope.launch { syncAlerts() }
    }
    LaunchedEffect(notice) {
        notice?.let {
            snackbar.showSnackbar(resources.getString(it))
            session.notice.value = null
        }
    }
    // A notification's Open or Claim, or a widget's page (the device unlock has already happened to get here).
    val target by openTargets.collectAsStateWithLifecycle()
    LaunchedEffect(target, board == null, boardState) {
        val wanted = target ?: return@LaunchedEffect
        if (wanted is OpenTarget.Page) {
            if (board != null) (boardState ?: return@LaunchedEffect).open(wanted.tap)
            openTargets.value = null
            return@LaunchedEffect
        }
        val item = wanted as OpenTarget.Review
        if (board != null) {
            val state = boardState ?: return@LaunchedEffect
            state.go(BoardSection.DECISIONS, BoardPage.Decision("${AdminDecision.Kind.VIDEOS.name.lowercase()}-${item.reviewId}"))
        } else {
            openId = item.reviewId
        }
        AdminNotifications.clear(context, services.brandId, item.reviewId)
        openTargets.value = null
    }
    // Screenshot attempts (Android 14+): already black thanks to FLAG_SECURE; the item blurs and the attempt is audited.
    LaunchedEffect(Unit) {
        captures.collect {
            reblurTick++
            boardState?.decisions?.stopWatching()
            val shown = if (board != null) boardState?.openReviewId(isWide) else openId
            runCatching { services.review.recordCapture(CaptureEvent.SCREENSHOT, shown, services.prefs.installId) }
                .onFailure { AunLog.w("audit", "capture not recorded", "type" to it.javaClass.simpleName) }
        }
    }

    fun undoToast(item: ReviewItem, decision: ReviewDecision, onUndone: (ReviewItem) -> Unit) {
        scope.launch {
            val message = resources.getString(
                when (decision) {
                    ReviewDecision.APPROVE -> R.string.toast_approved
                    ReviewDecision.REJECT -> R.string.toast_rejected
                    else -> R.string.toast_escalated
                }
            )
            val result = withTimeoutOrNull(UNDO_TOAST_MS) {
                snackbar.showSnackbar(message, actionLabel = resources.getString(R.string.undo), duration = SnackbarDuration.Indefinite)
            }
            if (result == SnackbarResult.ActionPerformed) undo(services, item, snackbar, resources, onUndone)
        }
    }

    fun markedWrong(count: Int, takeBack: suspend () -> Boolean) {
        scope.launch {
            val message = resources.aunPlural(R.plurals.answers_marked_wrong, count, count)
            val result = withTimeoutOrNull(UNDO_TOAST_MS) {
                snackbar.showSnackbar(message, actionLabel = resources.getString(R.string.undo), duration = SnackbarDuration.Indefinite)
            }
            if (result != SnackbarResult.ActionPerformed) return@launch
            snackbar.showSnackbar(resources.getString(if (takeBack()) R.string.answers_taken_back else R.string.error_generic))
        }
    }

    if (board != null) {
        val host = BoardHost(
            snackbar,
            push,
            online,
            signInAgain = { session.signInAgain(open) },
            openInBrowser = open,
            openSettings = { settingsOpen = true },
            language = AdminLocale.choice(context, services.prefs),
            turnAlerts = { on -> session.push.value = alerts.turn(on, language) },
            onWide = { isWide = it },
            widgets = widgets
        )
        BoardHome(
            board,
            profile,
            host,
            onState = { boardState = it },
            reviews = { state, tab, modifier -> ReviewListRoute(services, tab, profile, clock, now, state, modifier) }
        ) { state, id, modifier ->
            fun readAgain() = state.launch {
                state.decisions.load(AdminDecision.Kind.VIDEOS)
                state.loadOverview()
            }
            ReviewRoute(services, id, profile, clock, now, online, reblurTick, requireStepUp, ::markedWrong, modifier) { item, decision ->
                state.pages.removeAll { it is BoardPage.Decision }
                readAgain()
                if (decision != ReviewDecision.ESCALATE || profile.isSeniorReviewer) undoToast(item, decision) { readAgain() }
            }
        }
    } else {
        BackHandler(enabled = openId != null) { openId = null }
        val queue: QueueViewModel =
            viewModel(key = "queue-${profile.userId}") { QueueViewModel(services.review, profile.isSeniorReviewer, clock) }
        val queueState by queue.state.collectAsStateWithLifecycle()
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            stringResource(if (openId == null) R.string.queue_title else R.string.review_title),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        if (openId != null) {
                            IconButton(onClick = { openId = null }, modifier = Modifier.testTag("back")) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                            }
                        }
                    },
                    actions = {
                        if (openId == null) {
                            IconButton(onClick = queue::refresh, modifier = Modifier.testTag("refresh")) {
                                Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.refresh))
                            }
                        }
                        IconButton(onClick = { settingsOpen = true }, modifier = Modifier.testTag("settings")) {
                            Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.settings))
                        }
                    }
                )
            },
            snackbarHost = { SnackbarHost(snackbar) }
        ) { padding ->
            val body = Modifier.fillMaxSize().padding(padding)
            val id = openId
            if (id == null) {
                QueueScreen(
                    queueState, profile.userId, now,
                    onTab = queue::setTab,
                    onQuery = queue::setQuery,
                    onOpen = { openId = it.id },
                    onReverse = { item -> scope.launch { undo(services, item, snackbar, resources, queue::replace) } },
                    onRefresh = queue::refresh,
                    onLoadMore = queue::loadMore,
                    modifier = body
                )
            } else {
                ReviewRoute(services, id, profile, clock, now, online, reblurTick, requireStepUp, ::markedWrong, body) { item, decision ->
                    openId = null
                    queue.replace(item)
                    if (decision != ReviewDecision.ESCALATE || profile.isSeniorReviewer) undoToast(item, decision, queue::replace)
                }
            }
        }
    }
    if (settingsOpen) {
        SettingsSheet(
            name = profile.displayName ?: account?.displayName,
            dark = dark,
            language = AdminLocale.choice(context, services.prefs),
            deviceLanguage = AppLanguage.device(context),
            push = push,
            onDark = onDark,
            onLanguage = onLanguage,
            onSignOut = {
                settingsOpen = false
                onSignOut()
            },
            onDismiss = { settingsOpen = false },
            onAddPasskey = onAddPasskey?.let { add ->
                {
                    settingsOpen = false
                    add()
                }
            },
            telemetryEnabled = telemetryEnabled,
            onTelemetryChanged = { enabled ->
                if (enabled) {
                    if (services.telemetry.setConsent(TelemetryConsent.FULL)) {
                        services.prefs.telemetryEnabled = true
                        telemetryEnabled = true
                    } else {
                        services.telemetry.setConsent(TelemetryConsent.OFF)
                        services.prefs.telemetryEnabled = false
                        telemetryEnabled = false
                    }
                } else {
                    services.telemetry.setConsent(TelemetryConsent.OFF)
                    services.prefs.telemetryEnabled = false
                    telemetryEnabled = false
                }
            }
        )
    }
}

private suspend fun undo(
    services: AdminServices,
    item: ReviewItem,
    snackbar: SnackbarHostState,
    resources: android.content.res.Resources,
    onUndone: (ReviewItem) -> Unit
) {
    val message = try {
        onUndone(services.review.decide(item.id, ReviewDecision.UNDO, null, null, item.version))
        R.string.toast_undone
    } catch (_: ReviewError.UndoExpired) {
        R.string.undo_expired
    } catch (_: ReviewError.Offline) {
        R.string.error_offline
    } catch (e: ReviewError) {
        AunLog.e("review", "undo refused", e)
        R.string.error_generic
    } catch (e: net.alummahnow.core.bridge.CoreError) {
        AunLog.e("review", "undo failed", e)
        if (e is net.alummahnow.core.bridge.CoreError.Network) R.string.error_offline else R.string.error_generic
    }
    snackbar.showSnackbar(resources.getString(message))
}

/** The videos the check only recorded, or let through: nothing waits here, but what the check said can be answered. */
@Composable
private fun ReviewListRoute(
    services: AdminServices,
    tab: ReviewTab,
    profile: StaffProfile,
    clock: () -> Instant,
    now: Instant,
    board: BoardState,
    modifier: Modifier
) {
    val vm: QueueViewModel = viewModel(key = "reviews-${tab.wire}-${profile.userId}") {
        QueueViewModel(services.review, profile.isSeniorReviewer, clock, tab)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(vm) { vm.refreshIfOld() }
    Refreshable({ vm.refresh() }, modifier) {
        QueueRows(
            state,
            profile.userId,
            now,
            onOpen = { board.show(BoardPage.Decision("${AdminDecision.Kind.VIDEOS.name.lowercase()}-${it.id}")) },
            onReverse = {},
            onRefresh = vm::refresh,
            onLoadMore = vm::loadMore
        )
    }
}

@Composable
private fun ReviewRoute(
    services: AdminServices,
    id: String,
    profile: StaffProfile,
    clock: () -> Instant,
    now: Instant,
    online: Boolean,
    reblurTick: Long,
    requireStepUp: (Boolean, () -> Unit) -> Unit,
    onMarkedWrong: (Int, suspend () -> Boolean) -> Unit,
    modifier: Modifier,
    onDecided: (ReviewItem, ReviewDecision) -> Unit
) {
    val context = LocalContext.current
    val vm: ReviewViewModel = viewModel(key = "review-$id") {
        ReviewViewModel(services.review, id, profile.userId, clock, onClaimed = {
            AdminNotifications.clear(context.applicationContext, services.brandId, it)
        })
    }
    val state by vm.state.collectAsStateWithLifecycle()
    var lastTouch by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // Blur again: on leaving the item, in the background, after a capture attempt and after 60 s idle.
    DisposableEffect(id) { onDispose { vm.reblur() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.reblur() }
    LaunchedEffect(reblurTick) { if (reblurTick > 0) vm.reblur() }
    LaunchedEffect(state.revealed, lastTouch) {
        if (state.revealed) {
            delay(REVEAL_IDLE_MS)
            vm.reblur()
        }
    }
    LaunchedEffect(vm) { vm.answers.markedWrong.collect { flags -> onMarkedWrong(flags.size) { vm.answers.takeBack(flags) } } }
    val item = state.detail?.item
    ReviewScreen(
        state = state,
        now = now,
        online = online,
        onShow = {
            // Minor items: a sign-in within 15 minutes before every reveal (AD13).
            if (item?.minor == true) requireStepUp(false) { vm.reveal() } else vm.reveal()
        },
        onDecide = { request ->
            val reason = (request as? DecisionRequest.Reject)?.reason
            val note = (request as? DecisionRequest.Reject)?.note
            val done: (ReviewItem) -> Unit = { onDecided(it, request.decision) }
            val run = {
                vm.decide(
                    request.decision,
                    reason,
                    note,
                    // The server asked for a fresh sign-in: sign in again, then send the same decision once.
                    onStepUp = { requireStepUp(true) { vm.decide(request.decision, reason, note, onStepUp = {}, onDone = done) } },
                    onDone = done
                )
            }
            // Approving an escalated item needs a recent sign-in (AD5).
            if (request == DecisionRequest.Approve && item?.escalate == true) requireStepUp(false, run) else run()
        },
        onDismissMessage = vm::dismissMessage,
        onRetry = vm::load,
        answering = vm.answers,
        modifier = modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    awaitPointerEvent(PointerEventPass.Initial)
                    lastTouch = System.currentTimeMillis()
                }
            }
        }
    )
}
