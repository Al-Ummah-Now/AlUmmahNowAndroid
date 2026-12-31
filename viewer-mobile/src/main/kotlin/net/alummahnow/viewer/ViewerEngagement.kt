package net.alummahnow.viewer

import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.Flow
import net.alummahnow.core.bridge.SupportLinks
import net.alummahnow.core.bridge.live.LiveChatMessage
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.safety.ViewerBlockStore
import net.alummahnow.core.bridge.viewer.ChatModeration
import net.alummahnow.core.bridge.viewer.CommentAuthor
import net.alummahnow.core.bridge.viewer.CommentReviewWatching
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.design.components.ConfirmDialog
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.feature.live.LiveChatControls
import net.alummahnow.feature.live.LiveChatModeration
import net.alummahnow.feature.live.LiveWatchViewModel
import net.alummahnow.feature.viewer.R as ViewerR
import net.alummahnow.feature.viewer.ViewerNotice
import net.alummahnow.feature.viewer.chat.ChatComposer
import net.alummahnow.feature.viewer.chat.ChatViewModel
import net.alummahnow.feature.viewer.comments.CommentThread
import net.alummahnow.feature.viewer.comments.CommentsActions
import net.alummahnow.feature.viewer.comments.CommentsEntry
import net.alummahnow.feature.viewer.comments.CommentsSheet
import net.alummahnow.feature.viewer.comments.CommentsViewModel
import net.alummahnow.feature.viewer.comments.ComposerIdentity
import net.alummahnow.feature.viewer.comments.LocalOwnChannels
import net.alummahnow.feature.viewer.comments.ReportSheet
import net.alummahnow.feature.viewer.engage.ChannelSubscribeButton
import net.alummahnow.feature.viewer.engage.EngagementActionPills
import net.alummahnow.feature.viewer.engage.EngagementActions
import net.alummahnow.feature.viewer.engage.EngagementViewModel
import net.alummahnow.feature.viewer.engage.SavePlaylistSheet
import net.alummahnow.feature.viewer.hideChannelSubscription
import net.alummahnow.feature.viewer.library.LibraryList
import net.alummahnow.feature.viewer.library.LibraryListScreen
import net.alummahnow.feature.viewer.library.LibraryNavigation
import net.alummahnow.feature.viewer.library.LibraryViewModel
import net.alummahnow.feature.viewer.posts.PostActions
import net.alummahnow.feature.viewer.posts.PostScreen
import net.alummahnow.feature.viewer.posts.PostViewModel
import net.alummahnow.feature.viewer.terms.TermsDialog
import net.alummahnow.feature.viewer.terms.ViewerTermsStore
import net.alummahnow.feature.watch.WatchComments
import net.alummahnow.feature.watch.WatchEngagementSlots

/**
 * The watch page's engagement parts for the app's viewer, as on the website: the channel's subscriber count and
 * Subscribe in the channel row, the Like / Watch later / Save pills in the action row, and the comments under the
 * description. A guest sees the same buttons (any of them offers sign-in) and the channel's public count. Every slot
 * reads one view model per video and account, keyed by [userId], so signing in or out loads the account's own state.
 */
internal fun watchEngagementSlots(
    repository: ViewerRepository?,
    userId: String?,
    onSignIn: () -> Unit,
    community: CommunityHooks? = null,
    onChannel: ((String) -> Unit)? = null
): WatchEngagementSlots {
    val credits = CreditHooks(repository, userId, { community?.ownChannels.orEmpty() }, onSignIn, onChannel)

    @Composable
    fun engagement(video: VideoDetail): EngagementViewModel =
        viewModel(key = "engage-${video.id}-${viewerIdentityKey(userId, repository?.actingChannelId)}") {
            EngagementViewModel(
                repository = repository,
                userId = userId,
                videoId = video.id,
                channelId = video.summary.channelId,
                likes = video.likes
            )
        }

    fun actionsOf(vm: EngagementViewModel, openSave: () -> Unit) = EngagementActions(
        onSubscribe = vm::toggleSubscribe,
        onBell = vm::setBell,
        onLike = vm::toggleLike,
        onSave = { if (vm.openSave()) openSave() },
        onWatchLater = vm::toggleWatchLater
    )
    return WatchEngagementSlots(
        subscriberCount = { video ->
            val state by engagement(video).state.collectAsStateWithLifecycle()
            state.subscriberCount.takeIf { state.subscriberCountKnown }
        },
        subscribe = { video ->
            val vm = engagement(video)
            val state by vm.state.collectAsStateWithLifecycle()
            if (community?.hidesSubscription(userId, state.channelId) != true) {
                ChannelSubscribeButton(state, video.summary.channelLabel(currentLocale().language), actionsOf(vm) {})
            }
        },
        actions = { video, afterLike ->
            val vm = engagement(video)
            val state by vm.state.collectAsStateWithLifecycle()
            var saveOpen by remember { mutableStateOf(false) }
            // The one place this video's notices are collected: the sign-in prompt and failures of every slot.
            val askSignIn = rememberNotices(vm.notices, onSignIn)
            EngagementActionPills(state, actionsOf(vm) { saveOpen = true }, afterLike)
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
        },
        below = { video, comments ->
            if (repository != null && community != null) {
                VideoComments(
                    repository,
                    userId,
                    CommentThread.Video(video.id, video.ownerUserId),
                    community,
                    onSignIn,
                    control = comments
                )
            }
        },
        credit = { video, credit -> VideoCreditBlock(video.id, credit, credits) }
    )
}

/** A community post's page on the website, for what the app does not draw (articles, card sets, links). */
internal fun postSiteUrl(id: String, language: String): String =
    "${BuildConfig.WEB_BASE_URL}/${if (language == "ar") "ar" else "en"}/post/${Uri.encode(id)}"

/** A community post (from a link or a notification): read by anyone, liked, voted in, reported and commented on. */
@Composable
internal fun PostRoute(
    repository: ViewerRepository,
    userId: String?,
    postId: String,
    community: CommunityHooks,
    onSignIn: () -> Unit,
    onBack: () -> Unit,
    onOpenVideo: (String) -> Unit,
    onOpenOnSite: () -> Unit,
    canManage: Boolean = false
) {
    val vm: PostViewModel =
        viewModel(key = "post-$postId-${viewerIdentityKey(userId, repository.actingChannelId)}") {
            PostViewModel(repository, postId, userId)
        }
    val state by vm.state.collectAsStateWithLifecycle()
    val askSignIn = rememberNotices(vm.notices, onSignIn)
    var editing by remember(repository, postId) { mutableStateOf(false) }
    var deleting by remember(repository, postId) { mutableStateOf(false) }
    val ownPost = canManage && repository.actingChannelId != null && repository.actingChannelId == state.post?.channelId
    if (ownPost && (editing || deleting)) {
        ViewerPostDialog(
            title = if (deleting) R.string.post_delete else R.string.post_edit,
            initial = if (deleting) null else state.post?.text.orEmpty(),
            dismiss = {
                editing = false
                deleting = false
            },
            submit = { content ->
                if (deleting) repository.deletePost(postId) else repository.updatePostContent(postId, content)
            },
            complete = {
                if (deleting) onBack() else vm.load()
                editing = false
                deleting = false
            },
            identity = community.identity
        )
    }
    CompositionLocalProvider(LocalOwnChannels provides community.ownChannels) {
        PostScreen(
            state = state,
            nowMs = System.currentTimeMillis(),
            actions = PostActions(
                onBack = onBack,
                onLike = vm::toggleLike,
                onChoose = vm::choose,
                onVote = vm::vote,
                onReport = vm::report,
                onRetry = vm::load,
                onOpenVideo = onOpenVideo,
                onOpenOnSite = onOpenOnSite,
                onEdit = if (ownPost) ({ editing = true }) else null,
                onDelete = if (ownPost) ({ deleting = true }) else null,
                comments = { post -> VideoComments(repository, userId, CommentThread.Post(post.channelId, post.id), community, onSignIn) }
            )
        )
    }
    askSignIn()
}

/** What the live route needs for a signed-in viewer's chat. */
internal class LiveChatHooks(val repository: ViewerRepository, val userId: String?, val community: CommunityHooks, val onSignIn: () -> Unit)

/**
 * The live chat's composer and a moderator's actions for [streamId], over [live]'s chat: a sent message shows at once,
 * a removed one goes at once. [reportMessage] (from the message menu) opens the in-app report form.
 */
@Composable
internal fun LiveChatControlsFor(
    hooks: LiveChatHooks,
    streamId: String,
    live: LiveWatchViewModel,
    reportMessage: LiveChatMessage?,
    onReportClosed: () -> Unit
): LiveChatControls {
    val vm: ChatViewModel = viewModel(key = "chat-$streamId-${viewerIdentityKey(hooks.userId, hooks.repository.actingChannelId)}") {
        ChatViewModel(hooks.repository, streamId, hooks.userId, hooks.community.terms)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val askSignIn = rememberNotices(vm.notices, hooks.onSignIn)
    LaunchedEffect(vm) {
        vm.sent.collect { m -> live.echo(LiveChatMessage(m.id, m.authorName, m.text, m.offsetMs, null, m.userId)) }
    }
    askSignIn()
    state.pendingTerms?.let {
        CommunityTerms(hooks.community, onAccept = vm::acceptTerms, onDismiss = vm::declineTerms)
    }
    reportMessage?.let { message ->
        ReportSheet(onSend = { reason, details ->
            onReportClosed()
            vm.report(message.id, reason, details)
        }, onDismiss = onReportClosed)
    }
    val moderation = if (state.canModerate) {
        LiveChatModeration(
            onRemove = { m -> vm.moderate(m.id, ChatModeration.REMOVE) { live.drop(m.id) } },
            onPin = { m -> vm.moderate(m.id, ChatModeration.PIN) { live.pin(m) } },
            onUnpin = { m -> vm.moderate(m.id, ChatModeration.UNPIN) { live.pin(null) } },
            onBlockAuthor = { m -> vm.moderate(m.id, ChatModeration.BLOCK_AUTHOR) { live.drop(m.id) } }
        )
    } else {
        null
    }
    return LiveChatControls(
        composer = { ChatComposer(state, now = vm::now, onSend = vm::send, onSignIn = hooks.onSignIn) },
        moderation = moderation,
        onRemoveOwn = if (state.signedIn) ({ m -> vm.removeOwn(m.id) { live.drop(m.id) } }) else null
    )
}

/** The Terms and Community Guidelines before an account's first comment, chat message or post. */
@Composable
internal fun CommunityTerms(community: CommunityHooks, onAccept: () -> Unit, onDismiss: () -> Unit) {
    val language = currentLocale().language.let { l -> if (l == "ar") "ar" else "en" }
    TermsDialog(
        onOpenTerms = { community.openUrl(SupportLinks.termsUrl(language, BuildConfig.WEB_HOST)) },
        onOpenGuidelines = { community.openUrl(SupportLinks.communityGuidelinesUrl(language, BuildConfig.WEB_HOST)) },
        onAccept = onAccept,
        onDismiss = onDismiss
    )
}

/** What comments, chat and posts share from the app: the terms store, the device's blocks and a page opener. */
internal class CommunityHooks(
    val terms: ViewerTermsStore,
    val blocks: ViewerBlockStore,
    val personalPhoto: Pair<String, String>? = null,
    /** The identity chosen in the account menu's "Acting as": composers show its avatar. */
    val identity: ComposerIdentity? = null,
    val reviews: CommentReviewWatching? = null,
    val openUrl: (String) -> Unit
) {
    /** The channels the signed-in account manages: what they wrote is its own (no Report or Block). */
    var ownChannels: Set<String> by mutableStateOf(emptySet())
    var channelsLoaded by mutableStateOf(false)

    fun hidesSubscription(userId: String?, channelId: String?, ownerId: String? = null): Boolean =
        hideChannelSubscription(userId, ownChannels.takeIf { channelsLoaded }, channelId, ownerId)
}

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
    onSignIn: () -> Unit,
    /** On the watch page: the sheet's open state (the action row's comment pill opens it too) and seeking. */
    control: WatchComments? = null,
    /** What stands above the comments in the sheet: a Short's description. */
    about: (@Composable () -> Unit)? = null,
    entry: (@Composable (Int?, () -> Unit) -> Unit)? = null
) {
    val key = when (thread) {
        is CommentThread.Video -> thread.videoId
        is CommentThread.Post -> thread.postId
    }
    val vm: CommentsViewModel = viewModel(key = "comments-$key-${viewerIdentityKey(userId, repository.actingChannelId)}") {
        CommentsViewModel(repository, thread, userId, community.terms)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val blocked by community.blocks.entries.collectAsStateWithLifecycle()
    var openHere by rememberSaveable { mutableStateOf(false) }
    val open = control?.open ?: openHere
    val setOpen: (Boolean) -> Unit = { control?.onOpenChange?.invoke(it) ?: run { openHere = it } }
    val isBlocked: (CommentAuthor) -> Boolean = remember(blocked) {
        { author -> community.blocks.isChatUserBlocked(author.userId, author.displayName) }
    }
    // On the watch page the entry and the sheet are drawn in two places (see WatchComments.sheet); notices go to the
    // sheet's copy only, since each notice reaches one collector.
    val drawEntry = control == null || !control.sheet
    val drawSheet = control == null || control.sheet
    when {
        !drawEntry -> Unit
        entry == null -> CommentsEntry(
            count = state.total,
            first = state.comments.firstOrNull { !isBlocked(it.author) },
            onOpen = { setOpen(true) }
        )
        else -> entry(state.total) { setOpen(true) }
    }
    // The live connection is open only while a comment of the viewer's own waits on screen.
    val followed = community.reviews?.takeIf { open && drawSheet && state.waiting(userId).isNotEmpty() }
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(vm, followed, lifecycle) {
        followed?.let { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.followReviews(it) } }
    }
    if (open && drawSheet) {
        CompositionLocalProvider(LocalOwnChannels provides community.ownChannels) {
            CommentsSheet(
                state = state,
                personalPhoto = community.personalPhoto,
                identity = community.identity,
                userId = userId,
                isBlocked = isBlocked,
                actions = commentsActions(vm, community, onSignIn).copy(onSeek = control?.onSeek),
                onDismiss = { setOpen(false) },
                about = about
            )
        }
    }
    if (drawSheet) {
        val askSignIn = rememberNotices(vm.notices, onSignIn)
        state.pendingTerms?.let { CommunityTerms(community, onAccept = vm::acceptTerms, onDismiss = vm::declineTerms) }
        askSignIn()
    }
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
    onSignIn = onSignIn,
    onApprove = vm::approve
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

/** One library list. Videos open in the app; playlists open on the site (no native screen yet). */
@Composable
internal fun LibraryRoute(
    repository: ViewerRepository,
    list: LibraryList,
    userId: String,
    onBack: () -> Unit,
    onVideo: (String) -> Unit,
    openPage: (String) -> Unit,
    onSignIn: () -> Unit,
    onSearch: (() -> Unit)? = null,
    onWatchLater: (() -> Unit)? = null,
    duplicates: net.alummahnow.core.bridge.duplicates.DuplicatesRepository? = null,
    onDuplicatesOff: () -> Unit = {}
) {
    val vm: LibraryViewModel =
        viewModel(key = "you-${list.route}-${viewerIdentityKey(userId, repository.actingChannelId)}") { LibraryViewModel(repository, list) }
    val state by vm.state.collectAsStateWithLifecycle()
    val language = currentLocale().language
    val askSignIn = rememberNotices(vm.notices, onSignIn)
    val cleanup = rememberPlaylistCleanup(duplicates, userId, onDuplicatesOff)
    LibraryListScreen(
        state = state,
        onBack = onBack,
        navigation = LibraryNavigation(
            onVideo = onVideo,
            onPlaylist = { openPage("${BuildConfig.WEB_BASE_URL}/$language/playlist/${Uri.encode(it.id)}") }
        ),
        onRetry = vm::load,
        onLoadMore = vm::loadMore,
        onRemove = vm::remove,
        onClearHistory = vm::clearHistory,
        onSearch = onSearch,
        onWatchLater = onWatchLater,
        onRemoveDuplicates = cleanup,
        onPauseHistory = vm::setHistoryPaused
    )
    askSignIn()
}
