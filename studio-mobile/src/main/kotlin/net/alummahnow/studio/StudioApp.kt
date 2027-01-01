package net.alummahnow.studio

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.duplicates.DuplicatePlaylistCollectionType
import net.alummahnow.core.bridge.duplicates.DuplicatesRepository
import net.alummahnow.core.bridge.links.AppLink
import net.alummahnow.core.bridge.links.AppLinkParser
import net.alummahnow.core.bridge.links.StudioHandOff
import net.alummahnow.core.bridge.links.StudioSection
import net.alummahnow.core.bridge.playlistsuggest.PlaylistSuggestRepository
import net.alummahnow.core.bridge.studio.AnalyticsRange
import net.alummahnow.core.bridge.studio.ChannelRole
import net.alummahnow.core.bridge.studio.CollaborationsRepository
import net.alummahnow.core.bridge.studio.ContentQuery
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.LiveStreamStatus
import net.alummahnow.core.bridge.studio.SignInMode
import net.alummahnow.core.bridge.studio.StudioAccount
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.StudioLiveRepository
import net.alummahnow.core.bridge.studio.StudioPlaylist
import net.alummahnow.core.bridge.studio.StudioRepository
import net.alummahnow.core.bridge.studio.StudioShareLinks
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.core.bridge.studio.UploadItem
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.core.bridge.studio.canLeave
import net.alummahnow.core.bridge.studio.deletion.DeletionStage
import net.alummahnow.core.bridge.studio.managesCollaborations
import net.alummahnow.core.bridge.studio.showsPermissions
import net.alummahnow.core.bridge.studio.widgets.WidgetPeriod
import net.alummahnow.design.components.FanousHeaderBar
import net.alummahnow.design.components.FanousHeaderButton
import net.alummahnow.design.components.FanousHeaderTitle
import net.alummahnow.design.components.FanousTabRow
import net.alummahnow.design.components.ThemeAndLanguageSheet
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.isolate
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.feature.account.R as AccountR
import net.alummahnow.feature.account.deletion.AccountDeletionViewModel
import net.alummahnow.feature.account.deletion.DeleteAccountDialog
import net.alummahnow.feature.account.deletion.DeletionBanner
import net.alummahnow.feature.account.deletion.DeletionNotice
import net.alummahnow.feature.account.deletion.PURGE_DAYS
import net.alummahnow.feature.account.signin.SignInViewModel
import net.alummahnow.feature.collaborations.R as CollaborationsR
import net.alummahnow.feature.duplicates.PlaylistDuplicatesRoute
import net.alummahnow.feature.duplicates.PlaylistDuplicatesViewModel
import net.alummahnow.feature.duplicates.R as DupR
import net.alummahnow.feature.duplicates.StudioDuplicatesRoute
import net.alummahnow.feature.duplicates.StudioDuplicatesViewModel
import net.alummahnow.feature.duplicates.StudioPlaylistsScreen
import net.alummahnow.feature.duplicates.duplicateErrorMessageRes
import net.alummahnow.feature.editor.EditorRoute
import net.alummahnow.feature.editor.EditorViewModel
import net.alummahnow.feature.editor.RetrieverDurationProbe
import net.alummahnow.feature.editor.TransformerExport
import net.alummahnow.feature.passkey.PasskeyHost
import net.alummahnow.feature.passkey.PasskeyUiState
import net.alummahnow.feature.passkey.PasskeyViewModel
import net.alummahnow.feature.passkey.rememberPasskeyAuthenticator
import net.alummahnow.feature.playlistsuggest.R as SuggestR
import net.alummahnow.feature.playlistsuggest.SuggestedPlaylistsBanner
import net.alummahnow.feature.playlistsuggest.SuggestedPlaylistsRoute
import net.alummahnow.feature.playlistsuggest.SuggestedPlaylistsViewModel
import net.alummahnow.feature.playlistsuggest.VideoPickerRoute
import net.alummahnow.feature.playlistsuggest.VideoPickerViewModel
import net.alummahnow.feature.studio.R as StudioR
import net.alummahnow.feature.studio.analytics.AnalyticsScreen
import net.alummahnow.feature.studio.analytics.AnalyticsViewModel
import net.alummahnow.feature.studio.attempt
import net.alummahnow.feature.studio.channels.AccountSheet
import net.alummahnow.feature.studio.channels.ChannelAvatar
import net.alummahnow.feature.studio.channels.ChannelPickerScreen
import net.alummahnow.feature.studio.channels.ChannelsUiState
import net.alummahnow.feature.studio.channels.ChannelsViewModel
import net.alummahnow.feature.studio.channels.FirstChannelRoute
import net.alummahnow.feature.studio.channels.FirstChannelViewModel
import net.alummahnow.feature.studio.channels.TeamRows
import net.alummahnow.feature.studio.content.ContentRoute
import net.alummahnow.feature.studio.content.ContentViewModel
import net.alummahnow.feature.studio.create.CreateActions
import net.alummahnow.feature.studio.dashboard.DashboardScreen
import net.alummahnow.feature.studio.dashboard.DashboardUiState
import net.alummahnow.feature.studio.dashboard.DashboardViewModel
import net.alummahnow.feature.studio.edit.CollaboratorsActions
import net.alummahnow.feature.studio.edit.EditRights
import net.alummahnow.feature.studio.edit.PlaylistsActions
import net.alummahnow.feature.studio.edit.PublishTimeActions
import net.alummahnow.feature.studio.edit.VideoEditScreen
import net.alummahnow.feature.studio.edit.VideoEditViewModel
import net.alummahnow.feature.studio.features.StudioFeaturesViewModel
import net.alummahnow.feature.studio.live.LiveEncoderViewModel
import net.alummahnow.feature.studio.live.LiveOwner
import net.alummahnow.feature.studio.live.LiveSessionState
import net.alummahnow.feature.studio.live.LiveStep
import net.alummahnow.feature.studio.reupload.ReuploadRoute
import net.alummahnow.feature.studio.reupload.ReuploadViewModel
import net.alummahnow.feature.studio.signin.SignInNotice
import net.alummahnow.feature.studio.signin.SignInScreen
import net.alummahnow.feature.studio.studioMessage
import net.alummahnow.feature.studio.studioText
import net.alummahnow.feature.studio.team.InvitationsRoute
import net.alummahnow.feature.studio.team.LeaveChannelDialog
import net.alummahnow.feature.studio.terms.CreatorTermsError
import net.alummahnow.feature.studio.terms.CreatorTermsGate
import net.alummahnow.feature.studio.terms.CreatorTermsLoading
import net.alummahnow.feature.studio.terms.CreatorTermsUiState
import net.alummahnow.feature.studio.terms.CreatorTermsViewModel
import net.alummahnow.feature.studio.widgets.WidgetChoice
import net.alummahnow.feature.tags.WithTagHelp
import net.alummahnow.feature.upload.PickedFile
import net.alummahnow.feature.upload.UploadRoute
import net.alummahnow.feature.upload.UploadViewModel
import net.alummahnow.feature.viewer.notifications.NotificationsSheet
import net.alummahnow.push.AppPushNotifications

/** Studio's top level: sign-in, then the channel picker, then the channel's Studio. */
@Composable
fun StudioApp(
    container: StudioContainer,
    redirects: Flow<String>,
    openInBrowser: (String) -> Boolean,
    links: Flow<String> = emptyFlow(),
    /** The viewer app opened Studio here, for the account and the channel used there. */
    handOffs: Flow<StudioHandOff> = emptyFlow(),
    /** Creating a channel needs a profile, and this account has none: offers to create it. */
    onCreateProfile: () -> Unit = {},
    /** Opens "Home screen widgets"; a widget added there starts with this channel and period. */
    onWidgets: ((WidgetChoice) -> Unit)? = null
) {
    val session = container.session
    val active by session.active.collectAsStateWithLifecycle()
    val accounts by session.accounts.collectAsStateWithLifecycle()
    val signIn: SignInViewModel = viewModel { SignInViewModel(session) }
    val signInState by signIn.state.collectAsStateWithLifecycle()

    val passkeys: PasskeyViewModel = viewModel { PasskeyViewModel(session, container.telemetry) }
    val passkeyState by passkeys.state.collectAsStateWithLifecycle()
    val passkeyAddHidden by passkeys.addHidden.collectAsStateWithLifecycle()
    val authenticator = rememberPasskeyAuthenticator()

    val deletion: AccountDeletionViewModel = viewModel {
        AccountDeletionViewModel(session, container.deletion, forgetClient = container::forget)
    }
    val scopeStore: StudioScopeStore = viewModel()
    val deletionState by deletion.state.collectAsStateWithLifecycle()
    val deletionRecords by container.deletionRecords.records.collectAsStateWithLifecycle()
    val openDeletions = deletionRecords.filter { it.stage != DeletionStage.DELETED }

    // A redirect may also be the re-sign-in "Add a passkey" or a deletion asked for; each only takes its own.
    LaunchedEffect(Unit) {
        redirects.collect { url ->
            signIn.complete(url, onError = deletion::signInFailed) {
                val signedIn = session.active.value
                passkeys.signedIn(signedIn)
                deletion.signInCompleted(url, signedIn)
                // Uploads that waited for it go on.
                container.appScope.launch { container.uploads.goOn() }
            }
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { signIn.browserClosed() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { deletion.settle() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        container.appScope.launch(Dispatchers.IO) { container.telemetry.flush() }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { container.telemetry.persist() }
    // An App Link waits here until the person is signed in and the link's channel is loaded.
    var pendingLink by remember { mutableStateOf<AppLink.Studio?>(null) }
    var pendingLinkUrl by remember { mutableStateOf<String?>(null) }
    var invitationsWanted by remember { mutableStateOf(false) }
    val notificationLanguage = currentLocale().language
    fun openTarget(url: String) {
        if (!isStudioWebTarget(url)) return
        val data = Uri.parse(url)
        val path = buildString {
            append(data.encodedPath.orEmpty().ifEmpty { "/" })
            data.encodedQuery?.let { append('?').append(it) }
            data.encodedFragment?.let { append('#').append(it) }
        }
        val target = AppPushNotifications.openUri(BuildConfig.WEB_HOST, localizeStudioNotificationPath(path, notificationLanguage))
            ?.toString() ?: return
        val team = teamDestination(Uri.parse(target).path.orEmpty())
        if (team == TeamDestination.Invitations) {
            invitationsWanted = true
            return
        }
        val link = (team as? TeamDestination.Permissions)?.link ?: AppLinkParser.parse(target, BuildConfig.WEB_HOST)
        if (link is AppLink.Studio && (team != null || hasNativeStudioDestination(Uri.parse(target).path.orEmpty()))) {
            pendingLinkUrl = target
            pendingLink = link
        } else {
            openInBrowser(target)
        }
    }
    val latestOpenTarget by rememberUpdatedState(::openTarget)
    // What the viewer app asked for waits as its link does. Any other link after it is for the account active here.
    var handOff by remember { mutableStateOf<StudioHandOff?>(null) }
    var uploadWanted by remember { mutableStateOf(false) }
    var isOtherAccount by remember { mutableStateOf(false) }
    var isSwitchAgreed by remember { mutableStateOf(false) }
    // Of the open page, which closes whatever arrives
    var unsaved by remember { mutableStateOf<UnsavedWork?>(null) }
    LaunchedEffect(links) {
        links.collect {
            handOff = null
            uploadWanted = false
            isOtherAccount = false
            latestOpenTarget(it)
        }
    }
    LaunchedEffect(handOffs) {
        handOffs.collect {
            handOff = it
            uploadWanted = it.upload
            isSwitchAgreed = false
            isOtherAccount = false
            latestOpenTarget(it.url)
        }
    }

    fun startSignIn(mode: SignInMode) {
        signIn.start(mode)?.let { url -> if (!openInBrowser(url)) signIn.noBrowser() }
    }

    PasskeyHost(
        passkeys,
        onOtherWay = { startSignIn(SignInMode.DEFAULT) },
        onSignInAgain = {
            // A fresh sign-in of the same person (prompt=login, max_age=900): the server checks auth_time.
            runCatching { session.beginStepUp(STEP_UP_MAX_AGE_S) }
                .onSuccess { url -> if (!openInBrowser(url)) signIn.noBrowser() }
                .onFailure { e -> AunLog.e("auth", "step-up could not start", e) }
        }
    )

    val current = active
    if (current == null) {
        SignInScreen(
            state = signInState,
            onSignIn = {
                deletion.noticeShown()
                startSignIn(SignInMode.DEFAULT)
            },
            onAddAccount = null,
            onBack = null,
            passkeySupported = authenticator.isSupported,
            passkeyWorking = passkeyState == PasskeyUiState.Working(adding = false),
            onPasskey = {
                deletion.noticeShown()
                passkeys.signIn(authenticator)
            },
            notices = listOfNotNull(
                deletionState.notice?.let { SignInNotice(deletionNoticeText(it)) },
                openDeletions.firstOrNull { !it.dismissed }?.let {
                    val text =
                        if (it.unsure) AccountR.string.studio_delete_unsure_signed_out else AccountR.string.studio_delete_open_signed_out
                    SignInNotice(aunString(text, isolate(it.label)), if (it.unsure) ({ deletion.dismiss(it.userId) }) else null)
                }
            )
        )
        return
    }

    val accountStoreOwner = rememberRetainedScopeOwner(scopeStore, SCOPE_ACCOUNT, current.userId)
    val pinnedRepo = remember(container, current.userId) { container.repositoryFor(current.userId) }
    val notifications = remember(container, current.userId) { container.notificationsFor(current.userId) }
    val inbox = rememberStudioInbox(notifications, pinnedRepo)
    val pinnedDuplicates = remember(container, current.userId) { container.duplicatesFor(current.userId) }
    val pinnedSuggest = remember(container, current.userId) { container.playlistSuggestFor(current.userId) }
    val channels: ChannelsViewModel = viewModel(viewModelStoreOwner = accountStoreOwner, key = "channels-${current.userId}") {
        ChannelsViewModel(session, pinnedRepo, current.userId)
    }
    val channelsState by channels.state.collectAsStateWithLifecycle()
    val teamRepository = remember(container, current.userId) { container.teamRepositoryFor(current.userId) }
    val invitations = teamRepository?.let { rememberInvitations(it, accountStoreOwner, current.userId, channels::refresh) }
    val invitationsState = invitations?.state?.collectAsStateWithLifecycle()?.value
    val collaborations = remember(container, current.userId) { container.collaborationsFor(current.userId) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    var sheetOpen by remember { mutableStateOf(false) }
    var themeOpen by rememberSaveable { mutableStateOf(false) }
    var telemetryEnabled by remember { mutableStateOf(container.isTelemetryEnabled()) }
    val termsModel: CreatorTermsViewModel = viewModel(viewModelStoreOwner = accountStoreOwner, key = "terms-${current.userId}") {
        // Pinned to this account: an acceptance can never be recorded for another one after a switch.
        CreatorTermsViewModel(pinnedRepo)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { termsModel.refresh() }
    val termsState by termsModel.state.collectAsStateWithLifecycle()
    val appContext = LocalContext.current.applicationContext
    // The queue belongs to the active account: read it again on a switch, so no other account's rows are shown.
    val queueOf by produceState<String?>(null, current.userId) {
        withContext(Dispatchers.IO) { container.uploads.refresh() }
        value = current.userId
    }
    val uploadItems by container.uploads.items.collectAsStateWithLifecycle()
    LaunchedEffect(termsModel, queueOf, uploadItems) {
        if (queueOf == current.userId) termsModel.uploadsRefused(uploadItems.filter { it.isRefused }.map { it.id }.toSet())
    }
    val termsRefused by termsModel.refusedForTerms.collectAsStateWithLifecycle()
    // Agreeing to the Terms is what starts an upload that was refused for them.
    var termsWereMissing by remember(current.userId) { mutableStateOf(false) }
    LaunchedEffect(termsState) {
        if (termsState is CreatorTermsUiState.Required) termsWereMissing = true
        if (termsState == CreatorTermsUiState.Accepted && termsWereMissing) {
            termsWereMissing = false
            termsRefused.forEach(container.uploads::retry)
        }
    }
    val exportsWaiting by container.exports.waiting.collectAsStateWithLifecycle()
    // E22 push follows the active account: registering again on a switch moves this install to it.
    val push = container.push
    val pushPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && push != null) scope.launch { push.register(container.pushLocale()) }
    }
    LaunchedEffect(push, current.userId) {
        when {
            push == null -> Unit
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                appContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ->
                pushPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else -> push.register(container.pushLocale())
        }
    }

    fun openExternalLink(url: String) {
        if (!openInBrowser(url)) {
            scope.launch {
                snackbar.showSnackbar(resources.getString(AccountR.string.studio_signin_no_browser))
            }
        }
    }
    val selected = (channelsState as? ChannelsUiState.Content)?.selected
    // Unknown when the list is not there, or may be cut off at the server's page size.
    val ownedChannels = (channelsState as? ChannelsUiState.Content)?.channels
        ?.takeIf { it.size < CHANNEL_PAGE }?.count { it.role == ChannelRole.OWNER }
    val openDeletion = openDeletions.firstOrNull { it.userId == current.userId && !it.dismissed }
    val notice = deletionState.notice
    val noticeText = notice?.let { deletionNoticeText(it) }
    LaunchedEffect(notice?.serial) {
        if (noticeText == null) return@LaunchedEffect
        snackbar.showSnackbar(noticeText, withDismissAction = true, duration = SnackbarDuration.Indefinite)
        deletion.noticeShown()
    }
    val accountAsked = handOff?.accountId?.takeIf { it != current.userId }
    val accountToOpen = accounts.firstOrNull { it.userId == accountAsked }

    fun stayOnThisAccount() {
        handOff = null
        isOtherAccount = true
        val text = resources.aunString(R.string.studio_other_account, isolate(current.label))
        scope.launch { snackbar.showSnackbar(text, withDismissAction = true, duration = SnackbarDuration.Long) }
    }
    LaunchedEffect(handOff, accountAsked, accountToOpen, unsaved) {
        if (handOff == null || unsaved != null || accountToOpen != null) return@LaunchedEffect
        if (accountAsked == null) handOff = null else stayOnThisAccount()
    }
    val channelStoreOwner = selected?.let { rememberRetainedScopeOwner(scopeStore, SCOPE_CHANNEL, "${current.userId}:${it.id}") }
    val drafts = channelStoreOwner?.let { owner -> viewModel(viewModelStoreOwner = owner, key = "drafts") { ChannelDrafts() } }
    // Not before Studio is on the account it is for
    val arrivedLink = pendingLink.takeIf { handOff == null }
    // A link for another of this account's channels closes the one that is open, with its upload form and its editor
    val channelToOpen = arrivedLink?.channelId?.takeIf { id ->
        id != selected?.id && (channelsState as? ChannelsUiState.Content)?.channels.orEmpty().any { it.id == id }
    }
    val isLeavingChannel = accountToOpen != null || channelToOpen != null
    val drafted = drafts?.unsavedWork().orEmpty()
    val lost = listOfNotNull(unsaved) + drafted.filter { isLeavingChannel }
    // Nor over changes that are not saved
    val linkToOpen = arrivedLink.takeIf { lost.isEmpty() }
    // Whose channel it is for is asked at once: that closes nothing
    LaunchedEffect(arrivedLink, pinnedRepo) {
        val link = arrivedLink ?: return@LaunchedEffect
        val video = link.videoId ?: return@LaunchedEffect
        if (link.channelId != null) return@LaunchedEffect
        try {
            val channelId = pinnedRepo.video(video).channelId
            pendingLink = channelId?.let { link.copy(channelId = it) }
            if (channelId == null) pendingLinkUrl?.let(::openExternalLink)
        } catch (error: CancellationException) {
            throw error
        } catch (error: CoreError.Network) {
            // Nothing opens without internet, the website neither: stay, and say why. Launched apart: clearing the link ends this.
            pendingLink = null
            scope.launch { snackbar.showSnackbar(resources.studioText(error.studioMessage())) }
        } catch (_: Exception) {
            pendingLink = null
            pendingLinkUrl?.let(::openExternalLink)
        }
    }
    // An invitation's link doesn't name the channel it is for.
    LaunchedEffect(arrivedLink, collaborations) {
        val link = arrivedLink ?: return@LaunchedEffect
        val id = link.collaborationId?.takeIf { link.channelId == null } ?: return@LaunchedEffect
        val found = collaborations?.let { attempt("collaborations", "linked invitation") { it.collaboration(id) }.getOrNull() }
        pendingLink = found?.let { link.copy(channelId = it.channel.id) }
        // Launched apart: clearing the link ends this effect.
        if (found == null) scope.launch { snackbar.showSnackbar(resources.getString(CollaborationsR.string.collab_invitation_closed)) }
    }
    LaunchedEffect(linkToOpen, channelsState) {
        val link = linkToOpen ?: return@LaunchedEffect
        // Nothing stays open over what was tapped.
        inbox.open = false
        sheetOpen = false
        val loaded = channelsState as? ChannelsUiState.Content ?: return@LaunchedEffect
        val wanted = link.channelId ?: return@LaunchedEffect
        when {
            loaded.channels.none { it.id == wanted } -> {
                // The other account's channel: Studio stays on this account's own, and has said whose it is
                pendingLink = if (isOtherAccount) link.copy(channelId = null) else null
                if (!isOtherAccount) pendingLinkUrl?.let(::openExternalLink)
            }
            loaded.selectedId != wanted -> channels.select(wanted)
        }
    }

    var tab by rememberSaveable(current.userId, selected?.id) { mutableStateOf(StudioTab.DASHBOARD) }
    var editing by rememberSaveable(current.userId, selected?.id) { mutableStateOf<String?>(null) }
    var createPage by rememberSaveable(current.userId, selected?.id) { mutableStateOf(CreatePage.HOME) }
    val teamPages = rememberTeamPages(current.userId, selected?.id)
    LaunchedEffect(invitationsWanted, unsaved) {
        if (unsaved != null) return@LaunchedEffect
        if (invitationsWanted) {
            inbox.open = false
            sheetOpen = false
            teamPages.invitations = true
        }
        invitationsWanted = false
    }
    fun openUpload() {
        createPage = CreatePage.UPLOAD
        tab = StudioTab.CREATE
    }

    fun dropArrived() {
        pendingLink = null
        handOff = null
        uploadWanted = false
        invitationsWanted = false
    }

    fun switchTo(account: StudioAccount) {
        // It can fail, as when the other account's keys cannot be read: Studio stays, and says on whose account
        runCatching { session.switchTo(account.userId) }.onFailure { e ->
            AunLog.e("auth", "switch failed", e)
            stayOnThisAccount()
        }
    }
    var leaving by remember(current.userId, selected?.id) { mutableStateOf<Leaving?>(null) }

    /** What the person chose closes this channel, with its upload form and its editor: [go] waits for the answer when they hold work. */
    fun leaveChannel(go: () -> Unit) {
        val work = listOfNotNull(unsaved) + drafted
        if (work.isEmpty()) go() else leaving = Leaving(work, go)
    }
    // A video's or an invitation's link is known to go somewhere only once its channel is found
    val isLinkReady = pendingLink?.let { it.channelId != null || (it.videoId ?: it.collaborationId) == null } == true
    val hasArrived = isLinkReady || handOff != null || invitationsWanted
    if (accountToOpen != null && !isSwitchAgreed) {
        // Before what would be lost by it: who stays on this account loses nothing
        SwitchAccountDialog(
            from = current,
            to = accountToOpen,
            onSwitch = { if (lost.isEmpty()) switchTo(accountToOpen) else isSwitchAgreed = true },
            onStay = ::dropArrived
        )
    } else if (lost.isNotEmpty() && hasArrived) {
        DiscardWorkDialog(
            lost,
            onDiscard = {
                // The page closes, with the channel where it is for another one, and what waited goes on
                accountToOpen?.let(::switchTo)
                channelToOpen?.let(channels::select)
                editing = null
                teamPages.close()
                unsaved = null
            },
            onStay = ::dropArrived
        )
    } else {
        leaving?.let { asked ->
            DiscardWorkDialog(
                asked.work,
                onDiscard = {
                    leaving = null
                    asked.go()
                },
                onStay = { leaving = null }
            )
        }
    }

    // The stream belongs to the app: this only says which page is open, on air it opens by itself with the app.
    val live = container.live
    val liveState by remember(live) { live?.state ?: MutableStateFlow(LiveSessionState()) }.collectAsStateWithLifecycle()
    val liveRepository = remember(container, current.userId) { container.liveRepositoryFor(current.userId) }
    var livePage by rememberSaveable(current.userId) { mutableStateOf(if (liveState.isOpen) LivePage.DEVICE else null) }
    var encoderStream by rememberSaveable(current.userId) { mutableStateOf<String?>(null) }
    // Each visit is a new page model, so an ended stream is not shown for the next one.
    var encoderVisit by rememberSaveable(current.userId) { mutableIntStateOf(0) }
    LaunchedEffect(live, current.userId) { live?.restore(current.userId) }
    LaunchedEffect(liveState.step) { if (liveState.step == LiveStep.LEFT_OVER) livePage = LivePage.DEVICE }
    // "Upload again" on a failed video: open over the list or the editor, for this account and channel only.
    var reuploading by remember(current.userId, selected?.id) { mutableStateOf<StudioVideo?>(null) }
    // The live stream a notification is about, then the planned one whose choices Create opens.
    var linkedStream by remember(current.userId) { mutableStateOf<AppLink.Studio?>(null) }
    var choosingStream by remember(current.userId, selected?.id) { mutableStateOf<String?>(null) }
    var linkedCollaboration by remember(current.userId, selected?.id) { mutableStateOf<LinkedCollaborations?>(null) }
    var linkedRange by remember(current.userId, selected?.id) { mutableStateOf<AnalyticsRange?>(null) }
    val channelScope = if (selected != null && channelStoreOwner != null) {
        val key = "${current.userId}-${selected.id}"
        val canUpload = selected.can(StudioChannel.VIDEO_UPLOAD)
        val canEdit = selected.can(StudioChannel.VIDEO_EDIT)
        val canDelete = selected.can(StudioChannel.VIDEO_DELETE)
        val canViewAnalytics = selected.can(StudioChannel.ANALYTICS_VIEW)
        val canModerateComments = selected.can(StudioChannel.COMMENT_MODERATE)
        val canViewDuplicates = selected.can(StudioChannel.VIDEO_VIEW_PRIVATE)
        val canManagePlaylists = selected.can(StudioChannel.PLAYLIST_MANAGE)
        val accessibleDuplicateChannels = (channelsState as? ChannelsUiState.Content)?.channels
            ?.filter { it.can(StudioChannel.VIDEO_VIEW_PRIVATE) }
            .orEmpty()
        LaunchedEffect(linkToOpen, selected.id, canEdit) {
            val link = linkToOpen ?: return@LaunchedEffect
            if (link.channelId != null && link.channelId != selected.id) return@LaunchedEffect
            if ((link.videoId ?: link.collaborationId) != null && link.channelId == null) return@LaunchedEffect
            if (link.streamId != null) {
                linkedStream = link
                pendingLink = null
                return@LaunchedEffect
            }
            val video = link.videoId
            reuploading = null
            tab = link.section?.toTab() ?: if (video == null) StudioTab.DASHBOARD else StudioTab.CONTENT
            editing = video?.takeIf { canEdit }
            livePage = null
            teamPages.close()
            when (link.section) {
                StudioSection.PERMISSIONS -> teamPages.openPermissions()
                StudioSection.COLLABORATION_SETTINGS -> teamPages.openCollaborations()
                StudioSection.COLLABORATIONS -> linkedCollaboration = LinkedCollaborations(link.collaborationId)
                else -> Unit
            }
            if (video != null && !canEdit) pendingLinkUrl?.let(::openExternalLink)
            linkedRange = link.range
            pendingLink = null
            if (uploadWanted) openUpload()
            uploadWanted = false
        }
        val content: ContentViewModel = viewModel(viewModelStoreOwner = channelStoreOwner, key = "content-$key") {
            ContentViewModel(
                pinnedRepo,
                selected.id,
                canEdit = canEdit,
                canDelete = canDelete,
                canUpload = canUpload,
                canPublish = selected.can(StudioChannel.VIDEO_SCHEDULE)
            )
        }
        // Per account and channel, so a switch reads features again; re-read whenever the app is back in front.
        val featuresModel: StudioFeaturesViewModel =
            viewModel(viewModelStoreOwner = channelStoreOwner, key = "features-$key") {
                StudioFeaturesViewModel(pinnedRepo, selected.id)
            }
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { featuresModel.refresh() }
        val features by featuresModel.state.collectAsStateWithLifecycle()
        // Made with the channel, so a "not here" answer removes the tab before anyone taps it.
        val analytics: AnalyticsViewModel =
            viewModel(viewModelStoreOwner = channelStoreOwner, key = "analytics-$key") {
                AnalyticsViewModel(pinnedRepo, selected.id, canView = canViewAnalytics)
            }
        // A widget opens the period it shows.
        LaunchedEffect(linkedRange, selected.id) {
            linkedRange?.let(analytics::setRange)
            linkedRange = null
        }
        val analyticsState by analytics.state.collectAsStateWithLifecycle()
        val dashboard: DashboardViewModel =
            viewModel(viewModelStoreOwner = channelStoreOwner, key = "dashboard-$key") {
                DashboardViewModel(pinnedRepo, selected.id, canModerateComments = canModerateComments)
            }
        ReadAgainAfterUploads(uploadItems.takeIf { queueOf == current.userId }, content, dashboard)
        val dashboardState by dashboard.state.collectAsStateWithLifecycle()
        val dashboardVisible = (dashboardState as? DashboardUiState.Content)?.nothingLeft != true
        val hasUpload = features.upload && canUpload
        val liveStreams = liveRepository.takeIf { live != null && features.live && selected.can(StudioChannel.LIVE_MANAGE) }
        val tabs = studioTabs(
            features,
            analyticsState.visible,
            dashboardVisible,
            canUpload = canUpload,
            canViewAnalytics = canViewAnalytics,
            canGoLive = liveStreams != null
        )
        // A tab that went away (or a link to one) falls back to the first one there: Content when the Dashboard is gone.
        val shown = if (tab in tabs) tab else tabs.first()
        ChannelScopeState(
            channel = selected,
            storeOwner = channelStoreOwner,
            content = content,
            analytics = analytics,
            dashboard = dashboard,
            featuresModel = featuresModel,
            features = features,
            accessibleDuplicateChannels = accessibleDuplicateChannels,
            tabs = tabs,
            shown = shown,
            hasUpload = hasUpload,
            liveStreams = liveStreams,
            canEdit = canEdit,
            canDelete = canDelete,
            canViewDuplicates = canViewDuplicates,
            canManagePlaylists = canManagePlaylists
        )
    } else {
        null
    }
    fun openEncoder(streamId: String?) {
        encoderStream = streamId
        encoderVisit++
        livePage = LivePage.ENCODER
    }
    LaunchedEffect(linkedStream, selected?.id) {
        val link = linkedStream ?: return@LaunchedEffect
        if (selected == null || link.channelId != selected.id) return@LaunchedEffect
        val repository = liveRepository.takeIf { live != null && selected.can(StudioChannel.LIVE_MANAGE) }
        val stream = linkedLiveStream(pinnedRepo, repository, selected.id, link.streamId)
        when (stream?.status) {
            LiveStreamStatus.LIVE, LiveStreamStatus.SCHEDULED -> {
                tab = StudioTab.CREATE
                createPage = CreatePage.HOME
                editing = null
                reuploading = null
                teamPages.close()
                livePage = null
                when {
                    stream.status == LiveStreamStatus.SCHEDULED -> choosingStream = stream.id
                    liveState.isOpen && liveState.streamId == stream.id -> livePage = LivePage.DEVICE
                    else -> openEncoder(stream.id)
                }
            }
            // Over, a premiere, or not this person's to manage: the website has its page.
            else -> pendingLinkUrl?.let(::openExternalLink)
        }
        linkedStream = null
    }
    // Without live streaming, Create is the upload page itself.
    val isUploadShown = channelScope != null &&
        channelScope.shown == StudioTab.CREATE &&
        channelScope.hasUpload &&
        (createPage == CreatePage.UPLOAD || channelScope.liveStreams == null)
    // A count opens the videos behind it, and Back returns to the page it was on.
    var countedOn by rememberSaveable(current.userId, selected?.id) { mutableStateOf<StudioTab?>(null) }
    val onOpenStatus: ((ContentStatus) -> Unit)? = channelScope?.takeIf { StudioTab.CONTENT in it.tabs }?.let { scoped ->
        { status ->
            countedOn = scoped.shown
            scoped.content.showList(status)
            tab = StudioTab.CONTENT
        }
    }
    val openVideo = editing?.takeIf { channelScope?.canEdit == true }
    val onUploadAgain: ((StudioVideo) -> Unit)? = if (channelScope != null && channelScope.hasUpload) {
        { video ->
            if (termsState == CreatorTermsUiState.Accepted) {
                reuploading = video
            } else {
                // The Terms gate is on the upload page: agreeing comes first, as for any upload.
                editing = null
                openUpload()
            }
        }
    } else {
        null
    }
    val reuploadOf: (String) -> UploadItem? = { id -> ReuploadViewModel.uploadOf(uploadItems, id, includeDone = false) }
    // The refusal is explained on the upload page, by the gate; anywhere else, say where to go.
    val refusedGate = (termsState as? CreatorTermsUiState.Required)?.uploadRefused == true
    LaunchedEffect(refusedGate) {
        if (refusedGate && !isUploadShown) {
            snackbar.showSnackbar(resources.getString(R.string.studio_upload_refused_terms))
        }
    }
    if (inbox.open && notifications != null) {
        NotificationsSheet(
            repository = notifications,
            quietHoursEnabled = inbox.quietHoursEnabled,
            onBadgeChange = { inbox.badgeCount = it },
            onOpenAction = { path, key ->
                inbox.open = false
                AppPushNotifications.openUri(BuildConfig.WEB_HOST, studioNotificationTarget(path, key))?.let { openTarget(it.toString()) }
            },
            onDismiss = { inbox.open = false }
        )
    }
    val language = currentLocale().language
    val liveTerms = LiveTerms(
        areAccepted = termsState == CreatorTermsUiState.Accepted,
        onRefused = termsModel::load,
        gate = {
            StudioUploadTab(
                termsState = termsState,
                onRetryTerms = termsModel::load,
                onAgreeTerms = termsModel::accept,
                onOpenUrl = ::openExternalLink,
                webHost = BuildConfig.WEB_HOST
            ) { }
        }
    )
    if (live != null && livePage == LivePage.DEVICE && liveState.step != LiveStep.CLOSED) {
        // Whoever started the stream, which can be another account than the one shown
        val startedBy = liveState.owner
        val ownersRepo = remember(container, startedBy?.userId) {
            container.repositoryFor(startedBy?.userId ?: current.userId)
        }
        WithTagHelp(ownersRepo, startedBy?.channelId.orEmpty()) {
            StudioGoLivePage(
                live,
                liveState,
                liveTerms,
                onClose = { livePage = null },
                onChannel = { owner ->
                    (channelsState as? ChannelsUiState.Content)?.channels?.firstOrNull { it.id == owner.channelId }
                        ?.let { openExternalLink(StudioShareLinks.channel(it, BuildConfig.WEB_HOST, language)) }
                }
            )
        }
        return
    }
    val encoderStreams = channelScope?.liveStreams
    if (livePage == LivePage.ENCODER && channelScope != null && encoderStreams != null) {
        val channel = channelScope.channel
        val encoder: LiveEncoderViewModel = viewModel(
            viewModelStoreOwner = channelScope.storeOwner,
            key = "encoder-${current.userId}-${channel.id}-$encoderVisit"
        ) {
            LiveEncoderViewModel(encoderStreams, channel.id, encoderStream, onStream = { encoderStream = it })
        }
        WithTagHelp(pinnedRepo, channel.id) {
            StudioEncoderPage(
                encoder,
                liveTerms,
                onClose = { livePage = null },
                onChannel = {
                    livePage = null
                    openExternalLink(StudioShareLinks.channel(channel, BuildConfig.WEB_HOST, language))
                }
            )
        }
        return
    }
    val permissionsOf = channelScope?.takeIf { teamPages.permissions }
    val collaborationsOf = channelScope?.takeIf { it.features.collaborations && it.channel.managesCollaborations }
    val isCollaborationSettings = collaborations != null && collaborationsOf != null && teamPages.collaborations
    val isTeamPage = invitations != null && (teamPages.invitations || permissionsOf != null)
    if (isCollaborationSettings || isTeamPage) {
        if (isCollaborationSettings) {
            StudioCollaborationSettingsPage(
                collaborations,
                collaborationsOf.channel.id,
                current.userId,
                teamPages,
                collaborationsOf.storeOwner,
                onUnsaved = { unsaved = it }
            )
        } else if (invitations != null && teamPages.invitations) {
            InvitationsRoute(
                invitations,
                channels = (channelsState as? ChannelsUiState.Content)?.channels.orEmpty(),
                onOpenChannel = { id ->
                    leaveChannel {
                        teamPages.invitations = false
                        channels.select(id)
                    }
                },
                onBack = { teamPages.invitations = false }
            )
        } else if (permissionsOf != null && teamRepository != null) {
            StudioPermissionsPage(teamRepository, permissionsOf.channel, current.userId, teamPages, permissionsOf.storeOwner, channels)
        }
        return
    }
    val leaveUpload: (() -> Unit)? = if (isUploadShown && channelScope?.liveStreams != null && openVideo == null) {
        { createPage = CreatePage.HOME }
    } else {
        null
    }
    // Before the pages below, so whatever they open goes back first.
    BackHandler(enabled = leaveUpload != null) { leaveUpload?.invoke() }
    val wide = LocalConfiguration.current.screenWidthDp.dp >= RAIL_BREAKPOINT
    Scaffold(
        topBar = {
            if (openVideo == null) {
                StudioTopBar(
                    title = stringResource(
                        when {
                            channelScope == null -> R.string.app_name
                            isUploadShown -> StudioR.string.studio_tab_upload
                            else -> channelScope.shown.label
                        }
                    ),
                    identity = selected,
                    railAligned = wide && selected != null,
                    onAccount = { sheetOpen = true },
                    notificationBadgeCount = inbox.badgeCount,
                    onNotifications = { inbox.open = true },
                    onBack = leaveUpload
                )
            }
        },
        snackbarHost = { StudioSnackbar(snackbar, aboveBar = !wide && selected != null && openVideo == null) }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (openDeletion != null) {
                DeletionBanner(
                    openDeletion,
                    onFinish = { deletion.open(current, ownedChannels) },
                    onDismiss = { deletion.dismiss(current.userId) }
                )
            }
            if (liveState.isOpen) StudioLiveBanner(liveState) { livePage = LivePage.DEVICE }
            val body = Modifier.fillMaxWidth().weight(1f)
            val reuploadVideo = reuploading?.takeIf { onUploadAgain != null }
            if (channelScope == null) {
                ChannelPickerScreen(
                    channelsState,
                    onSelect = channels::select,
                    onRetry = channels::load,
                    noChannel = {
                        val firstChannel: FirstChannelViewModel =
                            viewModel(viewModelStoreOwner = accountStoreOwner, key = "first-channel-${current.userId}") {
                                FirstChannelViewModel(session, pinnedRepo, current.userId, channels::show, termsModel::recheck)
                            }
                        FirstChannelRoute(
                            firstChannel,
                            termsModel,
                            onOpenUrl = ::openExternalLink,
                            onCreateProfile = onCreateProfile,
                            webHost = BuildConfig.WEB_HOST,
                            invitations = invitationsState?.count ?: 0,
                            onInvitations = { teamPages.invitations = true }
                        )
                    },
                    modifier = body.consumeWindowInsets(padding)
                )
            } else if (reuploadVideo != null) {
                val reupload: ReuploadViewModel = viewModel(
                    viewModelStoreOwner = channelScope.storeOwner,
                    key = "reupload-${current.userId}-${channelScope.channel.id}-${reuploadVideo.id}"
                ) {
                    ReuploadViewModel(container.uploads, reuploadVideo, channelScope.channel.id, language)
                }
                ReuploadRoute(
                    reupload,
                    onClose = {
                        reuploading = null
                        channelScope.content.load()
                    },
                    modifier = body
                )
            } else if (openVideo != null) {
                val editKey = "${current.userId}-${channelScope.channel.id}"
                val editStoreOwner = rememberRetainedScopeOwner(
                    scopeStore,
                    SCOPE_EDIT,
                    "${current.userId}:${channelScope.channel.id}:$openVideo"
                )
                val edit: VideoEditViewModel =
                    viewModel(viewModelStoreOwner = editStoreOwner, key = "edit-$editKey-$openVideo") {
                        VideoEditViewModel(
                            pinnedRepo,
                            channelScope.channel.id,
                            openVideo,
                            canEdit = channelScope.canEdit,
                            collaborations,
                            EditRights(
                                schedule = channelScope.channel.can(StudioChannel.VIDEO_SCHEDULE),
                                playlists = channelScope.canManagePlaylists
                            )
                        )
                    }
                val canCollaborate = collaborations != null && channelScope.features.collaborations
                LaunchedEffect(edit, canCollaborate) { edit.showCollaborators(canCollaborate) }
                val editState by edit.state.collectAsStateWithLifecycle()
                TellUnsaved(UnsavedWork.VIDEO.takeIf { editState.hasUnsent }, tell = { unsaved = it })
                var agreeing by rememberSaveable(editKey, openVideo) { mutableStateOf(false) }
                if (agreeing) {
                    // The server refused to schedule or publish before the Terms are accepted; then it is asked again.
                    LaunchedEffect(termsState) {
                        if (termsState == CreatorTermsUiState.Accepted) {
                            agreeing = false
                            edit.publishTime?.termsAccepted()
                        }
                    }
                    EditTermsPage(onBack = { agreeing = false }, modifier = body, gate = liveTerms.gate)
                } else {
                    val contentState = channelScope.content.state.collectAsStateWithLifecycle()
                    WithTagHelp(pinnedRepo, channelScope.channel.id) {
                        VideoEditScreen(
                            editState,
                            edit::update,
                            edit::save,
                            edit::load,
                            onClose = {
                                editing = null
                                channelScope.content.load()
                            },
                            modifier = body,
                            canEdit = channelScope.canEdit,
                            onUploadAgain = onUploadAgain,
                            reupload = editState.video?.id?.let(reuploadOf),
                            retryOf = contentState.value::retryOffered,
                            onRetryFailed = { video ->
                                // The list says what came of it.
                                editing = null
                                tab = StudioTab.CONTENT
                                channelScope.content.retry(video)
                            },
                            collaborators = collaborations?.let {
                                CollaboratorsActions(
                                    edit::updateCollaborators,
                                    channelScope.channel.id,
                                    it::search,
                                    edit::loadCollaborators
                                )
                            },
                            publishTime = edit.publishTime?.let {
                                PublishTimeActions.of(it) {
                                    termsModel.recheck()
                                    agreeing = true
                                }
                            },
                            playlists = edit.playlists?.let(PlaylistsActions::of)
                        )
                    }
                }
            } else {
                val activeChannel = channelScope.channel
                val channelKey = "${current.userId}-${activeChannel.id}"
                val channelDisplayName = activeChannel.localizedName(currentLocale().language)
                BackHandler(countedOn != null && channelScope.shown == StudioTab.CONTENT) {
                    countedOn?.let { tab = it }
                    countedOn = null
                }
                StudioHome(
                    channelScope.tabs,
                    channelScope.shown,
                    onSelect = {
                        // Create always opens on its choices, also when it is the open tab already.
                        createPage = CreatePage.HOME
                        countedOn = null
                        tab = it
                    },
                    modifier = body
                ) { t ->
                    when (t) {
                        StudioTab.CONTENT -> WithTagHelp(pinnedRepo, activeChannel.id) {
                            val content = channelScope.content
                            KeepCurrent(content, content::refresh) { content.state.value.isProcessing }
                            StudioContentTab(
                                scopeState = channelScope,
                                channelKey = channelKey,
                                repository = pinnedRepo,
                                duplicatesRepository = pinnedDuplicates,
                                suggestRepository = pinnedSuggest,
                                onEditVideo = { if (channelScope.canEdit) editing = it },
                                onUploadAgain = onUploadAgain,
                                reuploadOf = reuploadOf,
                                collaborations = collaborations.takeIf { channelScope.features.collaborations },
                                linkedCollaboration = linkedCollaboration,
                                onLinkedOpened = { linkedCollaboration = null }
                            )
                        }
                        StudioTab.CREATE -> if (!isUploadShown && channelScope.liveStreams != null) {
                            StudioCreateTab(
                                channelScope.liveStreams,
                                activeChannel.id,
                                channelScope.storeOwner,
                                CreateActions(
                                    onUpload = if (channelScope.hasUpload) ({ createPage = CreatePage.UPLOAD }) else null,
                                    onGoLive = {
                                        live?.open(LiveOwner(current.userId, activeChannel.id))
                                        livePage = LivePage.DEVICE
                                    },
                                    onEncoder = { openEncoder(null) },
                                    onGoLiveWith = { stream ->
                                        live?.open(LiveOwner(current.userId, activeChannel.id), stream)
                                        livePage = LivePage.DEVICE
                                    },
                                    onOpenEncoder = { openEncoder(it.id) },
                                    onOpenLive = {
                                        if (liveState.isOpen &&
                                            liveState.streamId == it.id
                                        ) {
                                            livePage = LivePage.DEVICE
                                        } else {
                                            openEncoder(it.id)
                                        }
                                    },
                                    choosing = choosingStream,
                                    onChoosing = { choosingStream = null },
                                    onWatch = { openExternalLink("https://${BuildConfig.WEB_HOST}/$language/live/${Uri.encode(it.id)}") }
                                )
                            )
                        } else {
                            StudioUploadTab(
                                termsState = termsState,
                                onRetryTerms = termsModel::load,
                                onAgreeTerms = termsModel::accept,
                                onOpenUrl = ::openExternalLink,
                                webHost = BuildConfig.WEB_HOST
                            ) {
                                val upload: UploadViewModel =
                                    viewModel(viewModelStoreOwner = channelScope.storeOwner, key = "upload-$channelKey") {
                                        UploadViewModel(container.uploads, pinnedRepo, activeChannel.id, channelDisplayName)
                                            .also { drafts?.upload = it }
                                    }
                                val mine = current.userId to activeChannel.id
                                LaunchedEffect(mine, mine in exportsWaiting) {
                                    if (mine !in exportsWaiting) return@LaunchedEffect
                                    val taken = container.exports.take(current.userId, activeChannel.id)
                                    if (taken.files.isNotEmpty()) upload.addFiles(taken.files)
                                    if (taken.missing > 0) {
                                        scope.launch { snackbar.showSnackbar(resources.getString(R.string.studio_export_gone)) }
                                    }
                                }
                                WithTagHelp(pinnedRepo, activeChannel.id) {
                                    UploadRoute(
                                        upload,
                                        termsRefused = termsRefused,
                                        snackbarHostState = snackbar,
                                        searchChannels = collaborations
                                            ?.takeIf { channelScope.features.collaborations }
                                            ?.let { it::search },
                                        onSignIn = { startSignIn(SignInMode.DEFAULT) },
                                        // Agreed meanwhile: it can start. If not, the refusal brings the Terms up here.
                                        onTerms = container.uploads::retry,
                                        // The queue is the account's: the link finds the video's own channel first.
                                        onEdit = if (channelScope.canEdit) {
                                            { id ->
                                                openTarget("https://${BuildConfig.WEB_HOST}/$language/studio/video/${Uri.encode(id)}/edit")
                                            }
                                        } else {
                                            null
                                        }
                                    )
                                }
                            }
                        }
                        StudioTab.ANALYTICS -> {
                            val analyticsState by channelScope.analytics.state.collectAsStateWithLifecycle()
                            AnalyticsScreen(
                                analyticsState,
                                channelScope.analytics::setRange,
                                channelScope.analytics::load,
                                onWidgets = onWidgets?.let { open ->
                                    { open(WidgetChoice(activeChannel.id, WidgetPeriod.ofDays(analyticsState.range.days))) }
                                },
                                onVideos = onOpenStatus?.let { open -> { open(ContentStatus.ALL) } }
                            )
                        }
                        StudioTab.EDITOR -> {
                            val editor: EditorViewModel =
                                viewModel(viewModelStoreOwner = channelScope.storeOwner, key = "editor-$channelKey") {
                                    EditorViewModel(
                                        RetrieverDurationProbe(appContext),
                                        TransformerExport(appContext),
                                        exportDir = { container.exports.dir(current.userId) }
                                    ).also { drafts?.editor = it }
                                }
                            // The same view model the upload page uses, so the export joins its queue.
                            val upload: UploadViewModel =
                                viewModel(viewModelStoreOwner = channelScope.storeOwner, key = "upload-$channelKey") {
                                    UploadViewModel(container.uploads, pinnedRepo, activeChannel.id, channelDisplayName)
                                        .also { drafts?.upload = it }
                                }
                            // Until the Terms are accepted, an export waits for this account and channel.
                            val send: ((String, String, Long) -> Unit)? = if (channelScope.hasUpload) {
                                { uri, name, size ->
                                    val file = PickedFile(uri, name, size, "video/mp4")
                                    if (termsState == CreatorTermsUiState.Accepted) {
                                        upload.addFiles(listOf(file))
                                    } else {
                                        container.exports.add(current.userId, activeChannel.id, file)
                                    }
                                    openUpload()
                                }
                            } else {
                                null
                            }
                            EditorRoute(editor, onSendToUpload = send)
                        }
                        StudioTab.DASHBOARD -> {
                            val dashboard = channelScope.dashboard
                            val dashboardState by dashboard.state.collectAsStateWithLifecycle()
                            KeepCurrent(dashboard, dashboard::refresh) {
                                (dashboard.state.value as? DashboardUiState.Content)?.isProcessing == true
                            }
                            DashboardScreen(
                                dashboardState,
                                onRetry = dashboard::load,
                                onCommentAction = dashboard::actOnComment,
                                onMoreComments = dashboard::loadMoreComments,
                                onOpenVideo = if (channelScope.canEdit) ({ editing = it }) else null,
                                onOpenStatus = onOpenStatus,
                                onPull = {
                                    dashboard.pull()?.let { message ->
                                        scope.launch { snackbar.showSnackbar(resources.studioText(message)) }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    fun signOut(userId: String) {
        // Signing out the last account removes this screen: the rest must still run.
        container.appScope.launch {
            // Their stream ends first, and the server is told while the account's token still works.
            live?.leave(userId)
            // While the account's token still works: the server row goes and the install id rotates.
            if (userId == current.userId) push?.unregisterBeforeSignOut()
            attempt("auth", "sign-out") { session.signOut(userId) }.fold(
                onSuccess = { logoutUrl ->
                    container.forget(userId)
                    // End the browser session too, so the next sign-in asks for credentials.
                    openInBrowser(logoutUrl)
                },
                onFailure = { snackbar.showSnackbar(resources.studioText(it.studioMessage())) }
            )
        }
    }
    if (sheetOpen) {
        AccountSheet(
            accounts = accounts,
            activeUserId = current.userId,
            channel = selected,
            onSwitchAccount = {
                sheetOpen = false
                leaveChannel {
                    runCatching { session.switchTo(it) }.onFailure { e -> AunLog.e("auth", "switch failed", e) }
                }
            },
            onAddAccount = {
                sheetOpen = false
                // Studio goes to the added account as soon as it is signed in
                leaveChannel { startSignIn(SignInMode.ADD_ACCOUNT) }
            },
            onSignOut = { userId ->
                sheetOpen = false
                // Another account's sign-out closes nothing here
                if (userId == current.userId) leaveChannel { signOut(userId) } else signOut(userId)
            },
            onSwitchChannel = {
                sheetOpen = false
                leaveChannel(channels::clearSelection)
            },
            onDismiss = { sheetOpen = false },
            onAddPasskey = if (authenticator.isSupported && current.userId !in passkeyAddHidden) {
                {
                    sheetOpen = false
                    passkeys.add(authenticator)
                }
            } else {
                null
            },
            onOpenUrl = ::openExternalLink,
            webHost = BuildConfig.WEB_HOST,
            onDeleteAccount = {
                sheetOpen = false
                deletion.open(current, ownedChannels)
            },
            deletionStarted = openDeletions.map { it.userId }.toSet(),
            onWidgets = onWidgets?.let { open ->
                {
                    sheetOpen = false
                    open(WidgetChoice())
                }
            },
            onThemeAndLanguage = {
                sheetOpen = false
                themeOpen = true
            },
            telemetryEnabled = telemetryEnabled,
            onTelemetryChanged = { enabled ->
                val ok = container.setTelemetryEnabled(enabled)
                telemetryEnabled = if (ok) enabled else container.isTelemetryEnabled()
            },
            team = run {
                fun closing(open: () -> Unit): () -> Unit = {
                    sheetOpen = false
                    open()
                }
                val hasTeam = teamRepository != null
                val hasCollaborationSettings = collaborations != null && collaborationsOf != null
                TeamRows(
                    onPermissions = if (hasTeam && selected?.showsPermissions == true) closing(teamPages::openPermissions) else null,
                    onLeave = if (hasTeam && selected?.canLeave == true) closing { leaveChannel { teamPages.leaving = true } } else null,
                    invitations = invitationsState?.count ?: 0,
                    onInvitations = closing { teamPages.invitations = true },
                    onCollaborations = closing(teamPages::openCollaborations).takeIf { hasCollaborationSettings }
                )
            }
        )
    }
    if (themeOpen) ThemeAndLanguageSheet(container.displayPrefs, onDismiss = { themeOpen = false })
    if (teamRepository != null && selected != null && teamPages.leaving) {
        LeaveChannelDialog(
            selected,
            onLeave = {
                attempt("team", "leave") { teamRepository.removeMember(selected.id, current.userId) }
                    .onSuccess { channels.left(selected.id) }.isSuccess
            },
            onDismiss = { teamPages.leaving = false }
        )
    }
    if (deletionState.target != null) {
        DeleteAccountDialog(deletionState, onConfirm = { deletion.confirm(openInBrowser) }, onClose = deletion::close)
    }
}

/** The server's page of `GET /api/channels?scope=mine`. */
private const val CHANNEL_PAGE = 100

@Composable
private fun deletionNoticeText(notice: DeletionNotice): String {
    val text = stringResource(notice.text)
    return if (notice.withPurge) text + " " + aunString(AccountR.string.studio_delete_done_purge, PURGE_DAYS) else text
}

private fun StudioSection.toTab(): StudioTab? = when (this) {
    StudioSection.DASHBOARD -> StudioTab.DASHBOARD
    StudioSection.CONTENT -> StudioTab.CONTENT
    StudioSection.ANALYTICS -> StudioTab.ANALYTICS
    StudioSection.LIVE -> StudioTab.CREATE
    StudioSection.COLLABORATIONS -> StudioTab.CONTENT
    StudioSection.PERMISSIONS, StudioSection.COLLABORATION_SETTINGS -> null
}

/** Content opens on Collaborations, at the invitation [id] when a notice was about one. */
private data class LinkedCollaborations(val id: String?)

/** Shell of the pages that publish: renders the fail-closed Terms gate until [termsState] is [CreatorTermsUiState.Accepted]. */
@Composable
internal fun StudioUploadTab(
    termsState: CreatorTermsUiState,
    onRetryTerms: () -> Unit,
    onAgreeTerms: () -> Unit,
    onOpenUrl: (String) -> Unit,
    webHost: String,
    uploadContent: @Composable () -> Unit
) {
    val resources = LocalResources.current
    when (termsState) {
        CreatorTermsUiState.Loading -> CreatorTermsLoading()
        CreatorTermsUiState.Failed -> CreatorTermsError(onRetry = onRetryTerms)
        is CreatorTermsUiState.Required -> CreatorTermsGate(
            saving = termsState.saving,
            error = termsState.errorRes?.let { resources.getString(it) },
            uploadRefused = termsState.uploadRefused,
            agreement = termsState.agreement,
            onOpenUrl = onOpenUrl,
            onAgree = onAgreeTerms,
            webHost = webHost
        )
        CreatorTermsUiState.Accepted -> uploadContent()
    }
}

/** "Add a passkey" needs a sign-in within 15 minutes (the server's step_up_required window). */
private const val STEP_UP_MAX_AGE_S = 900

/**
 * The web header: the title, notifications, and the channel identity that opens the account sheet.
 * On large screens the title aligns with the rail's inner edge.
 */
@Composable
internal fun StudioTopBar(
    title: String,
    identity: StudioChannel?,
    railAligned: Boolean,
    onAccount: () -> Unit,
    notificationBadgeCount: Int? = null,
    onNotifications: () -> Unit = {},
    /** Set on a page inside a tab. */
    onBack: (() -> Unit)? = null
) {
    FanousHeaderBar {
        if (railAligned) Spacer(Modifier.width(RAIL_WIDTH - 12.dp))
        if (onBack != null) {
            FanousHeaderButton(
                onClick = onBack,
                contentDescription = stringResource(StudioR.string.studio_back_cd),
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                outlined = false,
                modifier = Modifier.testTag("studio-back")
            )
        }
        FanousHeaderTitle(title, Modifier.weight(1f), large = true)
        if (notificationBadgeCount != null) StudioNotificationBell(notificationBadgeCount, onNotifications)
        when {
            identity != null -> IdentityButton(identity, onClick = onAccount)
            // No channel chosen yet (the channel picker): the account menu stays reachable, to switch or sign out.
            !railAligned -> FanousHeaderButton(
                onClick = onAccount,
                contentDescription = stringResource(net.alummahnow.feature.studio.R.string.studio_account_menu_cd),
                icon = Icons.Filled.AccountCircle,
                outlined = false,
                modifier = Modifier.testTag("account-button")
            )
        }
    }
}

/** The identity control: the channel's avatar, no ring (as the web header). Opens the account sheet. */
@Composable
internal fun IdentityButton(channel: StudioChannel, onClick: () -> Unit) {
    val name = channel.localizedName(currentLocale().language)
    val label = stringResource(StudioR.string.studio_account_menu_cd)
    val description = aunString(StudioR.string.studio_account_menu_channel_cd, label, AunFormat.isolate(name))
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = description }
            .testTag("account-button"),
        contentAlignment = Alignment.Center
    ) { ChannelAvatar(channel, 36) }
}

private class ChannelScopeState(
    val channel: StudioChannel,
    val storeOwner: ViewModelStoreOwner,
    val content: ContentViewModel,
    val analytics: AnalyticsViewModel,
    val dashboard: DashboardViewModel,
    val featuresModel: StudioFeaturesViewModel,
    val features: UserFeatures,
    val accessibleDuplicateChannels: List<StudioChannel>,
    val tabs: List<StudioTab>,
    val shown: StudioTab,
    val hasUpload: Boolean,
    /** Null: this person cannot go live here. */
    val liveStreams: StudioLiveRepository?,
    val canEdit: Boolean,
    val canDelete: Boolean,
    val canViewDuplicates: Boolean,
    val canManagePlaylists: Boolean
)

private enum class ContentSubSection { VIDEOS, COLLABORATIONS, DUPLICATES, PLAYLISTS }

/**
 * Studio Content tab: Videos (always), Collaborations where the feature is on, plus Duplicates and Playlists when
 * `studioDuplicates` is enabled for this creator and the channel role grants the corresponding capability.
 */
@Composable
private fun StudioContentTab(
    scopeState: ChannelScopeState,
    channelKey: String,
    repository: StudioRepository,
    duplicatesRepository: DuplicatesRepository,
    suggestRepository: PlaylistSuggestRepository,
    onEditVideo: (String) -> Unit,
    onUploadAgain: ((StudioVideo) -> Unit)? = null,
    reuploadOf: (String) -> UploadItem? = { null },
    /** Null hides Collaborations. */
    collaborations: CollaborationsRepository? = null,
    linkedCollaboration: LinkedCollaborations? = null,
    onLinkedOpened: () -> Unit = {}
) {
    val duplicatesFeatureOn = scopeState.features.studioDuplicates
    val suggestOn = scopeState.features.playlistSuggestions
    val sections = buildList {
        add(ContentSubSection.VIDEOS)
        if (collaborations != null) add(ContentSubSection.COLLABORATIONS)
        if (duplicatesFeatureOn && scopeState.canViewDuplicates) add(ContentSubSection.DUPLICATES)
        if ((duplicatesFeatureOn || suggestOn) && scopeState.canManagePlaylists) add(ContentSubSection.PLAYLISTS)
    }
    var section by rememberSaveable(channelKey) { mutableStateOf(ContentSubSection.VIDEOS) }
    // The joined video whose shared numbers are open.
    var analyticsOf by rememberSaveable(channelKey) { mutableStateOf<String?>(null) }
    LaunchedEffect(linkedCollaboration) {
        if (linkedCollaboration == null) return@LaunchedEffect
        section = ContentSubSection.COLLABORATIONS
        analyticsOf = null
        if (linkedCollaboration.id == null) onLinkedOpened()
    }
    val activeSection = if (section in sections) section else ContentSubSection.VIDEOS
    var inspectingPlaylist by rememberSaveable(channelKey) { mutableStateOf<Pair<String, String>?>(null) }
    var showingSuggested by rememberSaveable(channelKey) { mutableStateOf(false) }
    var picking by rememberSaveable(channelKey) { mutableStateOf<Pair<String, String>?>(null) }
    var addedTo by rememberSaveable(channelKey) { mutableStateOf<String?>(null) }

    // A Possible duplicate chip on a video opens the duplicates review at its group.
    var openDuplicateGroup by rememberSaveable(channelKey) { mutableStateOf<String?>(null) }
    val onOpenDuplicates: ((String?) -> Unit)? = if (ContentSubSection.DUPLICATES in sections) {
        { groupId ->
            openDuplicateGroup = groupId
            section = ContentSubSection.DUPLICATES
        }
    } else {
        null
    }

    // Each visit to Choose videos starts fresh (a new key), so a finished pick is never replayed.
    var pickVisit by rememberSaveable(channelKey) { mutableStateOf(0) }

    val sharedAnalytics = analyticsOf.takeIf { activeSection == ContentSubSection.COLLABORATIONS }
    if (sections.size <= 1 || sharedAnalytics != null) {
        if (collaborations != null && sharedAnalytics != null) {
            StudioSharedAnalyticsPage(collaborations, sharedAnalytics, channelKey, scopeState.storeOwner, onBack = { analyticsOf = null })
        } else {
            ContentRoute(
                scopeState.content,
                onEdit = onEditVideo,
                onOpenDuplicates = onOpenDuplicates,
                onUploadAgain = onUploadAgain,
                reuploadOf = reuploadOf
            )
        }
        return
    }

    val pickingPlaylist = picking
    if (activeSection == ContentSubSection.PLAYLISTS && pickingPlaylist != null) {
        val (playlistId, playlistTitle) = pickingPlaylist
        val vm: VideoPickerViewModel = viewModel(
            viewModelStoreOwner = scopeState.storeOwner,
            key = "pl-pick-$channelKey-$playlistId-$pickVisit"
        ) {
            VideoPickerViewModel(
                repository = suggestRepository,
                channelId = scopeState.channel.id,
                playlistId = playlistId,
                playlistTitle = playlistTitle,
                suggestionsEnabled = suggestOn,
                channelVideos = { cursor -> repository.content(ContentQuery(scopeState.channel.id, cursor = cursor)) }
            )
        }
        VideoPickerRoute(viewModel = vm) { added ->
            picking = null
            addedTo = added
        }
        return
    }
    if (activeSection == ContentSubSection.PLAYLISTS && showingSuggested && suggestOn) {
        val vm: SuggestedPlaylistsViewModel = viewModel(
            viewModelStoreOwner = scopeState.storeOwner,
            key = "pl-suggest-$channelKey"
        ) {
            SuggestedPlaylistsViewModel(
                repository = suggestRepository,
                channelId = scopeState.channel.id,
                onFeatureOff = {
                    showingSuggested = false
                    scopeState.featuresModel.refresh()
                }
            )
        }
        SuggestedPlaylistsRoute(
            viewModel = vm,
            onBack = { showingSuggested = false },
            onOpenPlaylist = { id, name ->
                showingSuggested = false
                addedTo = null
                pickVisit++
                picking = id to name
            }
        )
        return
    }

    val openPlaylist = inspectingPlaylist
    if (activeSection == ContentSubSection.PLAYLISTS && openPlaylist != null) {
        val (playlistId, playlistTitle) = openPlaylist
        val vm: PlaylistDuplicatesViewModel = viewModel(
            viewModelStoreOwner = scopeState.storeOwner,
            key = "pl-dup-$channelKey-$playlistId"
        ) {
            PlaylistDuplicatesViewModel(
                repository = duplicatesRepository,
                collectionType = DuplicatePlaylistCollectionType.CHANNEL,
                collectionId = playlistId,
                collectionTitle = playlistTitle,
                featureEnabled = duplicatesFeatureOn,
                onFeatureOff = {
                    inspectingPlaylist = null
                    scopeState.featuresModel.refresh()
                }
            )
        }
        LaunchedEffect(duplicatesFeatureOn) { vm.setFeatureEnabled(duplicatesFeatureOn) }
        PlaylistDuplicatesRoute(viewModel = vm, onBack = { inspectingPlaylist = null })
        return
    }

    Column(Modifier.fillMaxSize()) {
        FanousTabRow(
            labels = sections.map {
                stringResource(
                    when (it) {
                        ContentSubSection.VIDEOS -> DupR.string.dup_videos_tab
                        ContentSubSection.COLLABORATIONS -> CollaborationsR.string.collab_tab
                        ContentSubSection.DUPLICATES -> DupR.string.dup_title
                        ContentSubSection.PLAYLISTS -> DupR.string.dup_playlists_tab
                    }
                )
            },
            selected = sections.indexOf(activeSection),
            onSelect = { idx ->
                inspectingPlaylist = null
                showingSuggested = false
                picking = null
                addedTo = null
                section = sections[idx]
            },
            tag = { i ->
                if (i == null) "content-section-more" else "content-section-${sections[i].name.lowercase()}"
            }
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (activeSection) {
                ContentSubSection.VIDEOS -> ContentRoute(
                    scopeState.content,
                    onEdit = onEditVideo,
                    onOpenDuplicates = onOpenDuplicates,
                    onUploadAgain = onUploadAgain,
                    reuploadOf = reuploadOf
                )
                ContentSubSection.COLLABORATIONS -> if (collaborations != null) {
                    StudioCollaborationsTab(
                        collaborations,
                        scopeState.channel.id,
                        channelKey,
                        scopeState.storeOwner,
                        linked = linkedCollaboration?.id,
                        onLinkedOpened = onLinkedOpened,
                        onAnalytics = { analyticsOf = it }
                    )
                }
                ContentSubSection.DUPLICATES -> {
                    val vm: StudioDuplicatesViewModel = viewModel(
                        viewModelStoreOwner = scopeState.storeOwner,
                        key = "duplicates-$channelKey"
                    ) {
                        StudioDuplicatesViewModel(
                            repository = duplicatesRepository,
                            availableChannels = scopeState.accessibleDuplicateChannels,
                            initialChannelId = scopeState.channel.id,
                            featureEnabled = duplicatesFeatureOn,
                            canEdit = scopeState.canEdit,
                            canDelete = scopeState.canDelete,
                            onFeatureOff = scopeState.featuresModel::refresh
                        )
                    }
                    LaunchedEffect(duplicatesFeatureOn) { vm.setFeatureEnabled(duplicatesFeatureOn) }
                    LaunchedEffect(openDuplicateGroup) {
                        openDuplicateGroup?.let { vm.openGroup(it) }
                        openDuplicateGroup = null
                    }
                    StudioDuplicatesRoute(viewModel = vm)
                }
                ContentSubSection.PLAYLISTS -> {
                    StudioPlaylistsTab(
                        channelId = scopeState.channel.id,
                        repository = repository,
                        duplicatesEnabled = duplicatesFeatureOn,
                        onFindDuplicates = { pl, title -> inspectingPlaylist = pl.id to title },
                        suggest = suggestRepository.takeIf { suggestOn },
                        addedTo = addedTo,
                        onOpenSuggested = {
                            addedTo = null
                            showingSuggested = true
                        },
                        onAddVideos = { pl, title ->
                            addedTo = null
                            pickVisit++
                            picking = pl.id to title
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun StudioPlaylistsTab(
    channelId: String,
    repository: StudioRepository,
    duplicatesEnabled: Boolean,
    onFindDuplicates: (StudioPlaylist, String) -> Unit,
    suggest: PlaylistSuggestRepository?,
    addedTo: String?,
    onOpenSuggested: () -> Unit,
    onAddVideos: (StudioPlaylist, String) -> Unit
) {
    var playlists by remember(channelId) { mutableStateOf<List<StudioPlaylist>>(emptyList()) }
    var loading by remember(channelId) { mutableStateOf(true) }
    var errorRes by remember(channelId) { mutableStateOf<Int?>(null) }
    var attempt by remember(channelId) { mutableStateOf(0) }
    val language = currentLocale().language

    LaunchedEffect(channelId, repository, attempt) {
        loading = true
        errorRes = null
        runCatching { repository.playlists(channelId) }.fold(
            onSuccess = {
                playlists = it
                loading = false
            },
            onFailure = { e ->
                loading = false
                errorRes = e.duplicateErrorMessageRes()
            }
        )
    }

    StudioPlaylistsScreen(
        playlists = playlists,
        loading = loading,
        errorRes = errorRes,
        duplicatesEnabled = duplicatesEnabled,
        onRetry = { attempt++ },
        onFindDuplicates = { pl -> onFindDuplicates(pl, pl.localizedTitle(language)) },
        header = if (suggest != null || addedTo != null) {
            {
                PlaylistsHeader(suggest = suggest, channelId = channelId, addedTo = addedTo, onOpenSuggested = onOpenSuggested)
            }
        } else {
            null
        },
        onAddVideos = suggest?.let { { pl -> onAddVideos(pl, pl.localizedTitle(language)) } },
        addVideosLabel = stringResource(SuggestR.string.pls_add_videos)
    )
}

/** Above Studio › Playlists: "Videos added to …" after a pick, and the Suggested banner when there are suggestions. */
@Composable
private fun PlaylistsHeader(suggest: PlaylistSuggestRepository?, channelId: String, addedTo: String?, onOpenSuggested: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
        if (addedTo != null) {
            Text(
                text = aunString(SuggestR.string.pls_picker_added, isolate(addedTo)),
                style = MaterialTheme.typography.bodyMedium,
                color = LocalFanous.current.colors.successText.color,
                modifier = Modifier.testTag("playlists-added-notice")
            )
        }
        if (suggest != null) SuggestedPlaylistsBanner(repository = suggest, channelId = channelId, onReview = onOpenSuggested)
    }
}

private const val SCOPE_ACCOUNT = "account"
private const val SCOPE_CHANNEL = "channel"
private const val SCOPE_EDIT = "edit"

/**
 * Retains per-scope [ViewModelStore]s inside the Activity's [ViewModelStore] so configuration changes (rotation,
 * dark mode, locale) preserve active ViewModels while account/channel switches, sign-out, closing edit, or Activity
 * destruction clear the replaced scope immediately.
 */
internal class StudioScopeStore : ViewModel() {
    private class Entry(val key: String, val owner: ScopedViewModelStoreOwner)

    private class ScopedViewModelStoreOwner : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }

    private val slots = mutableMapOf<String, Entry>()

    fun ownerFor(slot: String, key: String): ViewModelStoreOwner {
        val existing = slots[slot]
        if (existing != null && existing.key == key) return existing.owner
        existing?.owner?.viewModelStore?.clear()
        val created = Entry(key, ScopedViewModelStoreOwner())
        slots[slot] = created
        return created.owner
    }

    fun clearIfMatching(slot: String, key: String) {
        val existing = slots[slot] ?: return
        if (existing.key == key) {
            slots.remove(slot)
            existing.owner.viewModelStore.clear()
        }
    }

    override fun onCleared() {
        slots.values.forEach { it.owner.viewModelStore.clear() }
        slots.clear()
    }
}

/**
 * Returns a [ViewModelStoreOwner] retained in [store] under [slot] + [key]. Changing [key] clears the old store;
 * leaving composition clears it only when the Activity is not undergoing a configuration change.
 */
@Composable
internal fun rememberRetainedScopeOwner(
    store: StudioScopeStore,
    slot: String,
    key: String,
    isChangingConfigurations: () -> Boolean = defaultIsChangingConfigurations()
): ViewModelStoreOwner {
    val owner = remember(store, slot, key) { store.ownerFor(slot, key) }
    DisposableEffect(store, slot, key) {
        onDispose {
            if (!isChangingConfigurations()) {
                store.clearIfMatching(slot, key)
            }
        }
    }
    return owner
}

@Composable
private fun defaultIsChangingConfigurations(): () -> Boolean {
    val activity = LocalContext.current.findActivity()
    return remember(activity) {
        { activity?.isChangingConfigurations == true }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
