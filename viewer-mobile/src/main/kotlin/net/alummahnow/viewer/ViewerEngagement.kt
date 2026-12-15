package net.alummahnow.viewer

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.SupportLinks
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.safety.ViewerBlockStore
import net.alummahnow.core.bridge.viewer.CommentAuthor
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.design.components.ConfirmDialog
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.feature.viewer.R as ViewerR
import net.alummahnow.feature.viewer.ViewerNotice
import net.alummahnow.feature.viewer.comments.CommentThread
import net.alummahnow.feature.viewer.comments.CommentsActions
import net.alummahnow.feature.viewer.comments.CommentsEntry
import net.alummahnow.feature.viewer.comments.CommentsSheet
import net.alummahnow.feature.viewer.comments.CommentsViewModel
import net.alummahnow.feature.viewer.engage.EngagementActions
import net.alummahnow.feature.viewer.engage.EngagementBar
import net.alummahnow.feature.viewer.engage.EngagementViewModel
import net.alummahnow.feature.viewer.engage.SavePlaylistSheet
import net.alummahnow.feature.viewer.library.LibraryList
import net.alummahnow.feature.viewer.library.LibraryListScreen
import net.alummahnow.feature.viewer.library.LibraryNavigation
import net.alummahnow.feature.viewer.library.LibraryViewModel
import net.alummahnow.feature.viewer.terms.TermsDialog
import net.alummahnow.feature.viewer.terms.ViewerTermsStore

/**
 * The watch page's action bar for [video]. A guest sees the same buttons; any of them offers sign-in, as on the
 * website. [userId] keys the view model, so signing in or out loads the account's own state.
 */
@Composable
internal fun WatchEngagement(
    repository: ViewerRepository?,
    userId: String?,
    video: VideoDetail,
    onSignIn: () -> Unit,
    community: CommunityHooks? = null
) {
    val vm: EngagementViewModel = viewModel(key = "engage-${video.id}-${userId.orEmpty()}") {
        EngagementViewModel(
            repository = repository.takeIf { userId != null },
            userId = userId,
            videoId = video.id,
            channelId = video.summary.channelId,
            likes = video.likes
        )
    }
    val state by vm.state.collectAsStateWithLifecycle()
    var saveOpen by remember { mutableStateOf(false) }
    val askSignIn = rememberNotices(vm.notices, onSignIn)
    Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)) {
        EngagementBar(
            state = state,
            channelName = video.summary.channelName,
            actions = EngagementActions(
                onSubscribe = vm::toggleSubscribe,
                onBell = vm::setBell,
                onLike = vm::toggleLike,
                onSave = { if (vm.openSave()) saveOpen = true },
                onWatchLater = vm::toggleWatchLater
            )
        )
        if (repository != null && community != null) {
            VideoComments(repository, userId, CommentThread.Video(video.id), community, onSignIn)
        }
    }
    if (saveOpen) {
        SavePlaylistSheet(
            videoId = video.id,
            playlists = state.playlists,
            failed = state.playlistsFailed,
            onToggle = vm::togglePlaylist,
            onCreate = vm::createPlaylist,
            onRetry = { vm.openSave() },
            onDismiss = { saveOpen = false }
        )
    }
    askSignIn()
}

/** What comments, chat and posts share from the app: the terms store, the device's blocks and a page opener. */
internal class CommunityHooks(val terms: ViewerTermsStore, val blocks: ViewerBlockStore, val openUrl: (String) -> Unit)

/**
 * The comments entry and sheet for [thread]. A guest reads them; writing asks for sign-in, and the first comment of an
 * account asks for the Terms and Community Guidelines.
 */
@Composable
internal fun VideoComments(
    repository: ViewerRepository,
    userId: String?,
    thread: CommentThread,
    community: CommunityHooks,
    onSignIn: () -> Unit
) {
    val key = when (thread) {
        is CommentThread.Video -> thread.videoId
        is CommentThread.Post -> thread.postId
    }
    val vm: CommentsViewModel = viewModel(key = "comments-$key-${userId.orEmpty()}") {
        CommentsViewModel(repository, thread, userId, community.terms)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val blocked by community.blocks.entries.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf(false) }
    val askSignIn = rememberNotices(vm.notices, onSignIn)
    val isBlocked: (CommentAuthor) -> Boolean = remember(blocked) {
        { author -> community.blocks.isChatUserBlocked(author.userId, author.displayName) }
    }
    CommentsEntry(
        count = state.total,
        first = state.comments.firstOrNull { !isBlocked(it.author) },
        onOpen = { open = true }
    )
    if (open) {
        CommentsSheet(
            state = state,
            userId = userId,
            isBlocked = isBlocked,
            actions = commentsActions(vm, community, onSignIn),
            onDismiss = { open = false }
        )
    }
    state.pendingTerms?.let {
        val language = currentLocale().language.let { l -> if (l == "ar") "ar" else "en" }
        TermsDialog(
            onOpenTerms = { community.openUrl(SupportLinks.termsUrl(language, BuildConfig.WEB_HOST)) },
            onOpenGuidelines = { community.openUrl(SupportLinks.communityGuidelinesUrl(language, BuildConfig.WEB_HOST)) },
            onAccept = vm::acceptTerms,
            onDismiss = vm::declineTerms
        )
    }
    askSignIn()
}

private fun commentsActions(vm: CommentsViewModel, community: CommunityHooks, onSignIn: () -> Unit) = CommentsActions(
    onSort = { vm.load(it) },
    onMore = vm::loadMore,
    onRetry = { vm.load() },
    onReplies = vm::toggleReplies,
    onMoreReplies = vm::moreReplies,
    onPost = vm::post,
    onEdit = vm::edit,
    onDelete = vm::delete,
    onLike = vm::toggleLike,
    onReport = vm::report,
    onBlock = { community.blocks.blockChatUser(it.userId, it.displayName) },
    onSignIn = onSignIn
)

/**
 * Shows [notices] as toasts; a [ViewerNotice.SignInNeeded] opens a prompt with Sign in. Returns the prompt, drawn by
 * the caller.
 */
@Composable
internal fun rememberNotices(notices: Flow<ViewerNotice>, onSignIn: () -> Unit): @Composable () -> Unit {
    val context = LocalContext.current
    var prompt by remember { mutableStateOf(false) }
    val resources = context.resources
    LaunchedEffect(notices) {
        notices.collect { notice ->
            when (notice) {
                ViewerNotice.SignInNeeded -> prompt = true
                is ViewerNotice.Plain -> {
                    val text = notice.arg?.let { resources.aunString(notice.text, it) } ?: resources.getString(notice.text)
                    Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    return {
        if (prompt) {
            ConfirmDialog(
                title = stringResource(ViewerR.string.viewer_sign_in_needed),
                message = stringResource(R.string.account_sign_in_body),
                confirmLabel = stringResource(ViewerR.string.viewer_sign_in),
                onConfirm = {
                    prompt = false
                    onSignIn()
                },
                onDismiss = { prompt = false },
                destructive = false
            )
        }
    }
}

/**
 * Records how far the signed-in viewer got in [videoId] (the website's watch history): every
 * [PROGRESS_INTERVAL_MS] while it plays, and when it pauses. A paused history is skipped by the server.
 */
@Composable
internal fun RecordWatchProgress(
    repository: ViewerRepository?,
    signedIn: Boolean,
    player: Player?,
    videoId: String,
    appScope: CoroutineScope?
) {
    if (!signedIn || repository == null || player == null) return
    // The last record runs as the page closes: on the app's scope, which outlives this screen.
    val scope = appScope ?: rememberCoroutineScope()
    fun record() {
        if (player.currentMediaItem?.mediaId != videoId) return
        val position = player.currentPosition / MS_PER_S
        val duration = player.duration.takeIf { it > 0 }?.div(MS_PER_S) ?: return
        if (position < MIN_SECONDS) return
        scope.launch {
            runCatching { repository.recordProgress(videoId, position, duration) }
                .onFailure { AunLog.w("viewer", "progress not recorded", "type" to it.javaClass.simpleName) }
        }
    }
    DisposableEffect(player, videoId) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isPlaying) record()
            }
        }
        player.addListener(listener)
        onDispose {
            record()
            player.removeListener(listener)
        }
    }
    LaunchedEffect(player, videoId) {
        while (true) {
            delay(PROGRESS_INTERVAL_MS)
            if (player.isPlaying) record()
        }
    }
}

private const val PROGRESS_INTERVAL_MS = 15_000L
private const val MS_PER_S = 1_000L

/** Opening a video is not watching it: nothing is recorded before this. */
private const val MIN_SECONDS = 5L

/** One library list. Videos open in the app; playlists and channels open on the site (no native screen yet). */
@Composable
internal fun LibraryRoute(
    repository: ViewerRepository,
    list: LibraryList,
    userId: String,
    onBack: () -> Unit,
    onVideo: (String) -> Unit,
    openPage: (String) -> Unit,
    onSignIn: () -> Unit
) {
    val vm: LibraryViewModel = viewModel(key = "you-${list.route}-$userId") { LibraryViewModel(repository, list) }
    val state by vm.state.collectAsStateWithLifecycle()
    val language = currentLocale().language
    val askSignIn = rememberNotices(vm.notices, onSignIn)
    LibraryListScreen(
        state = state,
        onBack = onBack,
        navigation = LibraryNavigation(
            onVideo = onVideo,
            onPlaylist = { openPage("${BuildConfig.WEB_BASE_URL}/$language/playlist/${Uri.encode(it.id)}") },
            onChannel = { openPage("${BuildConfig.WEB_BASE_URL}/$language/channel/${Uri.encode(it.id)}") }
        ),
        onRetry = vm::load,
        onLoadMore = vm::loadMore,
        onRemove = vm::remove,
        onClearHistory = vm::clearHistory,
        onPauseHistory = vm::setHistoryPaused
    )
    askSignIn()
}
