package net.alummahnow.viewer

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Comment
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.WatchLater
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.Player
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.credit
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.design.components.ConfirmDialog
import net.alummahnow.design.components.LinkedText
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.compactCount
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.joinWatchMeta
import net.alummahnow.design.format.relativeTimeLabel
import net.alummahnow.design.format.titleAtStart
import net.alummahnow.design.format.viewerViewsLabel
import net.alummahnow.feature.viewer.R as ViewerR
import net.alummahnow.feature.viewer.comments.CommentThread
import net.alummahnow.feature.viewer.engage.EngagementState
import net.alummahnow.feature.viewer.engage.EngagementViewModel
import net.alummahnow.feature.viewer.engage.SavePlaylistSheet
import net.alummahnow.feature.watch.R as WatchR
import net.alummahnow.feature.watch.WatchComments
import net.alummahnow.player.R as PlayerR
import net.alummahnow.player.ui.PlayerExtras
import net.alummahnow.player.ui.PlayerPictureInPicture
import net.alummahnow.player.ui.PlayerSettingsSheet
import net.alummahnow.player.ui.ShortPlace
import net.alummahnow.player.ui.ShortVideoSurface
import net.alummahnow.player.ui.rememberCaptionStyleState
import net.alummahnow.player.ui.rememberCaptionsSwitch
import net.alummahnow.player.ui.rememberPlayerUiState

/** What the Shorts player does through the app. What is null is not offered. */
internal data class ShortsHooks(
    /** The Quran credit under captions (`playerCredits`). */
    val credits: Boolean = true,
    val onReport: ((VideoDetail) -> Unit)? = null,
    val onBlock: ((VideoDetail) -> Unit)? = null,
    /** The account's own Short: Edit instead of Report and Block. */
    val isOwn: (VideoDetail) -> Boolean = { false },
    val onEdit: ((VideoDetail) -> Unit)? = null,
    val download: (suspend (VideoDetail) -> Boolean)? = null,
    val onOpenUrl: ((String) -> Unit)? = null,
    /** The address was a normal video's. */
    val onOtherVideo: ((String) -> Unit)? = null,
    /** How this Short was left when another page opened over the player, said once. */
    val takePlace: (String) -> ShortPlace? = { null },
    val window: ShortWindow = ShortWindow(),
    /** Keeps the watch history while the Short is on screen. */
    val record: @Composable (VideoDetail) -> Unit = {}
)

/** The small window: whether the app is in it, what it learns from the player, and whether it says now if that plays. */
internal class ShortWindow(
    val isOpen: Boolean = false,
    val pip: PlayerPictureInPicture? = null,
    val decidesPlayback: () -> Boolean = { isOpen }
)

/** Who watches, and what they can do with the channel and the comments. */
internal class ShortPeople(
    val viewer: ViewerRepository?,
    val userId: String?,
    val community: CommunityHooks?,
    val onSignIn: () -> Unit,
    val onChannel: ((String) -> Unit)?
)

/** The Shorts before and after this one. */
internal class ShortPages(val hasPrevious: Boolean, val hasNext: Boolean, val pageBy: (Int) -> Unit)

/**
 * The picture is [width] wide with [side] free on each side: the buttons stand [isBeside] it, and the title [isUnder] it,
 * where there is room, else over it. In a low window, such as a phone on its side ([isLow]), the buttons stand in a row at
 * the top, without their counts, and the title before the picture where there is room for it ([isTitleBefore]).
 */
internal class ShortLayout(val width: Dp, private val side: Dp, val isBeside: Boolean, val isUnder: Boolean, val isLow: Boolean) {
    val isTitleBefore = isLow && side >= TITLE_WIDTH
    val before = Modifier.width(side)
    val picture = Modifier.width(width).fillMaxHeight().padding(bottom = if (isUnder) INFO_HEIGHT else 0.dp)
}

internal fun shortLayout(room: Dp, height: Dp): ShortLayout {
    fun widthIn(space: Dp) = minOf(room, space * SHORT_RATIO)

    fun isBeside(width: Dp) = room - width >= ACTIONS_WIDTH * 2
    val low = widthIn(height - INFO_HEIGHT)
    val isUnder = height >= TALL && isBeside(low)
    val width = if (isUnder) low else widthIn(height)
    return ShortLayout(width, (room - width) / 2, isBeside(width), isUnder, isLow = height < LOW)
}

internal fun Modifier.besidePicture(layout: ShortLayout) = offset(x = (layout.width + ACTIONS_WIDTH) / 2)

/** To the next and the previous Short, for TalkBack. */
@Composable
internal fun shortTurns(pages: ShortPages): List<CustomAccessibilityAction> {
    val nextLabel = stringResource(ViewerR.string.shorts_next)
    val previousLabel = stringResource(ViewerR.string.shorts_previous)
    return listOfNotNull(
        CustomAccessibilityAction(nextLabel) {
            pages.pageBy(1)
            true
        }.takeIf { pages.hasNext },
        CustomAccessibilityAction(previousLabel) {
            pages.pageBy(-1)
            true
        }.takeIf { pages.hasPrevious }
    )
}

/** The arrow buttons beside the picture. */
@Composable
internal fun ShortTurns(pages: ShortPages, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val previous = stringResource(ViewerR.string.shorts_previous)
        val next = stringResource(ViewerR.string.shorts_next)
        ShortButton(Icons.Filled.KeyboardArrowUp, previous, { pages.pageBy(-1) }, Modifier.testTag("short-previous"), pages.hasPrevious)
        ShortButton(Icons.Filled.KeyboardArrowDown, next, { pages.pageBy(1) }, Modifier.testTag("short-next"), pages.hasNext)
    }
}

/** One Short: its picture, its title and channel over the foot, and its buttons. */
@Composable
internal fun BoxScope.ShortPage(
    clip: VideoDetail,
    player: Player,
    layout: ShortLayout,
    pages: ShortPages,
    people: ShortPeople,
    hooks: ShortsHooks
) {
    val title = clip.summary.title.resolve(currentLocale())
    val vm: EngagementViewModel =
        viewModel(key = "shorts-${clip.id}-${viewerIdentityKey(people.userId, people.viewer?.actingChannelId)}") {
            EngagementViewModel(people.viewer.takeIf { people.userId != null }, people.userId, clip.id, clip.summary.channelId, clip.likes)
        }
    val engagement by vm.state.collectAsStateWithLifecycle()
    val notices = rememberNotices(vm.notices, people.onSignIn)
    var aboutOpen by rememberSaveable(clip.id) { mutableStateOf(false) }
    var infoHeight by remember { mutableIntStateOf(0) }
    val turns = shortTurns(pages)
    val overPicture = if (layout.isBeside || layout.isLow) 0.dp else ACTIONS_WIDTH
    val surface: @Composable (Modifier, Dp) -> Unit = { modifier, underCaptions ->
        ShortVideoSurface(
            player,
            clip.summary.thumbnailUrl,
            modifier,
            captionRoom = PaddingValues(start = 16.dp, end = 16.dp + overPicture, bottom = underCaptions + 8.dp),
            credits = hooks.credits,
            actions = turns,
            pip = hooks.window.pip
        )
    }
    val info: @Composable (Modifier) -> Unit = { modifier ->
        ShortInfo(clip, title, engagement, vm::toggleSubscribe, people, { aboutOpen = true }, modifier)
    }
    // The pane's title: TalkBack says it when another Short comes
    if (layout.isUnder) {
        Column(Modifier.width(layout.width).fillMaxHeight().semantics { paneTitle = title }) {
            surface(Modifier.weight(1f).fillMaxWidth(), 0.dp)
            info(
                Modifier.fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
                    .padding(start = 12.dp, top = 8.dp, end = 12.dp, bottom = 12.dp)
            )
        }
    } else if (layout.isTitleBefore) {
        surface(layout.picture.semantics { paneTitle = title }, 0.dp)
        info(
            layout.before.align(Alignment.BottomStart)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
        )
    } else {
        Box(layout.picture.semantics { paneTitle = title }) {
            surface(Modifier.fillMaxSize(), with(LocalDensity.current) { infoHeight.toDp() })
            info(
                Modifier.align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(SHADE)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(start = 12.dp, top = 56.dp, end = 12.dp + overPicture, bottom = 12.dp)
                    .onSizeChanged { infoHeight = it.height }
            )
        }
    }
    ShortButtons(layout) { ShortActions(clip, player, engagement, vm, people, hooks, hasCounts = !layout.isLow) { aboutOpen = true } }
    ShortSheet(clip, player, people, aboutOpen, { aboutOpen = it }) {
        ShortAbout(clip, title, engagement, vm::toggleWatchLater, hooks)
    }
    notices()
}

/** Where the buttons stand. What does not fit, as with large text, scrolls. */
@Composable
private fun BoxScope.ShortButtons(layout: ShortLayout, buttons: @Composable () -> Unit) {
    if (layout.isLow) {
        // Between Back and Search, and at Search's side
        Row(
            Modifier.align(Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(start = TURNS_TOP, top = 8.dp, end = TURNS_TOP)
                .horizontalScroll(rememberScrollState())
                .testTag("short-actions"),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) { buttons() }
        return
    }
    val place = if (layout.isBeside) {
        Modifier.align(Alignment.BottomCenter).besidePicture(layout)
    } else {
        Modifier.align(Alignment.BottomEnd)
    }
    Column(
        place
            .windowInsetsPadding(WindowInsets.safeDrawing)
            // Clear of Back and Search, or of the arrow buttons
            .padding(top = if (layout.isBeside) TURNS_TOP + TURNS_HEIGHT else TURNS_TOP, bottom = 12.dp)
            .width(ACTIONS_WIDTH)
            .verticalScroll(rememberScrollState())
            .testTag("short-actions"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) { buttons() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShortInfo(
    clip: VideoDetail,
    title: String,
    engagement: EngagementState,
    onSubscribe: () -> Unit,
    people: ShortPeople,
    onAbout: () -> Unit,
    modifier: Modifier
) {
    val locale = currentLocale()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            title,
            color = Color.White,
            style = MaterialTheme.typography.titleMedium.titleAtStart(),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = stringResource(R.string.shorts_details)) { onAbout() }
                .testTag("short-title")
        )
        val credit = clip.summary.credit(locale.language)
        if (credit != null) {
            val own = { people.community?.ownChannels.orEmpty() }
            val credits = CreditHooks(people.viewer, people.userId, own, people.onSignIn, people.onChannel)
            VideoCreditBlock(clip.id, credit, credits, nameColor = Color.White, restColor = Color.White)
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                clip.summary.channelLabel(locale.language)?.let { ShortChannel(clip, it, people) }
                if (engagement.canSubscribe && people.community?.hidesSubscription(people.userId, engagement.channelId) != true) {
                    Button(
                        onClick = onSubscribe,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.testTag("short-subscribe")
                    ) {
                        val label = if (engagement.subscribed) ViewerR.string.collection_subscribed else ViewerR.string.collection_subscribe
                        Text(stringResource(label))
                    }
                }
            }
        }
    }
}

@Composable
private fun ShortChannel(clip: VideoDetail, name: String, people: ShortPeople) {
    val channelId = clip.summary.channelId
    val open = people.onChannel?.takeIf { !channelId.isNullOrBlank() }
    Text(
        name,
        color = Color.White,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .widthIn(max = 240.dp)
            .then(if (open == null) Modifier else Modifier.clickable { open(channelId.orEmpty()) })
            .padding(vertical = 14.dp)
            .testTag("short-channel")
    )
}

/** The sheet Comments and the title open: what the Short is about, and its comments under it where there are any. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShortSheet(
    clip: VideoDetail,
    player: Player,
    people: ShortPeople,
    isOpen: Boolean,
    onOpenChange: (Boolean) -> Unit,
    about: @Composable () -> Unit
) {
    if (people.viewer != null && people.community != null) {
        VideoComments(
            people.viewer,
            people.userId,
            CommentThread.Video(clip.id, clip.ownerUserId),
            people.community,
            people.onSignIn,
            control = WatchComments(isOpen, onOpenChange, onSeek = { player.seekTo(it * MILLIS) }, sheet = true),
            about = about
        )
    } else if (isOpen) {
        ModalBottomSheet(onDismissRequest = { onOpenChange(false) }) {
            Column(Modifier.verticalScroll(rememberScrollState())) { about() }
        }
    }
}

/** The title in full, the views and date, the description with its links, then Watch later and Download. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShortAbout(clip: VideoDetail, title: String, engagement: EngagementState, onWatchLater: () -> Unit, hooks: ShortsHooks) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp).testTag("short-details"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge.titleAtStart(),
            modifier = Modifier.fillMaxWidth().semantics { heading() }
        )
        val meta = joinWatchMeta(viewerViewsLabel(clip.summary.views), relativeTimeLabel(clip.summary.publishedAt))
        if (meta.isNotEmpty()) {
            Text(meta, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val description = clip.description.resolve(currentLocale())
        if (description.isNotBlank()) ShortDescription(description, hooks.onOpenUrl)
        val download = hooks.download?.takeIf { clip.downloadable }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (engagement.signedIn) {
                val saved = engagement.inWatchLater
                AboutButton(
                    if (saved) Icons.Filled.WatchLater else Icons.Outlined.WatchLater,
                    if (saved) ViewerR.string.viewer_in_watch_later else ViewerR.string.viewer_watch_later,
                    "short-watch-later",
                    onWatchLater
                )
            }
            if (download != null) {
                val context = LocalContext.current
                val scope = rememberCoroutineScope()
                AboutButton(Icons.Outlined.Download, WatchR.string.watch_download, "short-download") {
                    scope.launch {
                        if (!download(clip)) Toast.makeText(context, WatchR.string.watch_download_failed, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }
}

/** A long description starts with a few lines, so the comments stay in sight. */
@Composable
private fun ShortDescription(text: String, onOpenUrl: ((String) -> Unit)?) {
    var isWhole by rememberSaveable(text) { mutableStateOf(false) }
    val isLong = text.length > LONG_TEXT || text.count { it == '\n' } >= FEW_LINES
    LinkedText(
        text,
        Modifier.fillMaxWidth(),
        style = MaterialTheme.typography.bodyMedium.titleAtStart(),
        color = MaterialTheme.colorScheme.onSurface,
        onOpenUrl = onOpenUrl,
        maxLines = if (isLong && !isWhole) FEW_LINES else Int.MAX_VALUE
    )
    if (isLong) {
        TextButton({ isWhole = !isWhole }, Modifier.testTag("short-description-more")) {
            Text(stringResource(if (isWhole) WatchR.string.watch_show_less else WatchR.string.watch_show_more))
        }
    }
}

@Composable
private fun AboutButton(icon: ImageVector, label: Int, tag: String, onClick: () -> Unit) {
    OutlinedButton(onClick, Modifier.testTag(tag)) {
        Icon(icon, contentDescription = null, modifier = Modifier.padding(end = 8.dp).size(18.dp))
        Text(stringResource(label))
    }
}

@Composable
private fun ShortActions(
    clip: VideoDetail,
    player: Player,
    engagement: EngagementState,
    vm: EngagementViewModel,
    people: ShortPeople,
    hooks: ShortsHooks,
    hasCounts: Boolean,
    onComments: () -> Unit
) {
    val context = LocalContext.current
    val language = currentLocale().language
    ShortAction(
        if (engagement.liked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
        stringResource(if (engagement.liked) ViewerR.string.viewer_unlike else ViewerR.string.viewer_like),
        compactCount(engagement.likes).takeIf { hasCounts },
        vm::toggleLike,
        Modifier.testTag("short-like")
    )
    if (people.viewer != null && people.community != null) {
        val thread = CommentThread.Video(clip.id, clip.ownerUserId)
        // The entry only: the sheet is ShortSheet's
        val control = WatchComments(open = false, onOpenChange = { onComments() }, onSeek = {})
        VideoComments(people.viewer, people.userId, thread, people.community, people.onSignIn, control) { count, open ->
            val label = stringResource(ViewerR.string.viewer_comments)
            val caption = count?.takeIf { it > 0 }?.let { compactCount(it.toLong()) } ?: label
            ShortAction(Icons.AutoMirrored.Outlined.Comment, label, caption.takeIf { hasCounts }, open, Modifier.testTag("short-comments"))
        }
    }
    val shareLabel = stringResource(R.string.shorts_share)
    val shares = clip.sharesCount?.takeIf { it > 0 }?.let { compactCount(it) } ?: shareLabel
    ShortAction(Icons.Outlined.Share, shareLabel, shares.takeIf { hasCounts }, {
        val url = "${BuildConfig.WEB_BASE_URL.trimEnd('/')}/$language/shorts/${Uri.encode(clip.id)}"
        val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url)
        context.startActivity(Intent.createChooser(share, null))
    }, Modifier.testTag("short-share"))
    ShortMenu(clip, player, engagement, vm, hooks)
}

/** More, the last button: Report and Block, or Edit on the account's own Short, then captions, saving and quality. */
@Composable
private fun ShortMenu(clip: VideoDetail, player: Player, engagement: EngagementState, vm: EngagementViewModel, hooks: ShortsHooks) {
    var saveOpen by remember(clip.id) { mutableStateOf(false) }
    val captions = rememberCaptionsSwitch(player)
    var isOpen by remember(clip.id) { mutableStateOf(false) }
    var settingsOpen by remember(clip.id) { mutableStateOf(false) }
    var confirmsBlock by remember(clip.id) { mutableStateOf(false) }
    val name = clip.summary.channelLabel(currentLocale().language)
    val isOwn = hooks.isOwn(clip)

    @Composable
    fun Item(icon: ImageVector, label: Int, tag: String, state: Int? = null, act: () -> Unit) = DropdownMenuItem(
        text = { Text(stringResource(label)) },
        trailingIcon = state?.let { { Text(stringResource(it)) } },
        leadingIcon = { Icon(icon, contentDescription = null) },
        modifier = Modifier.testTag(tag),
        onClick = {
            isOpen = false
            act()
        }
    )
    Box {
        val more = stringResource(WatchR.string.watch_more_actions)
        ShortButton(Icons.Filled.MoreHoriz, more, { isOpen = true }, Modifier.testTag("short-more"))
        DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
            if (isOwn) {
                hooks.onEdit?.let { Item(Icons.Outlined.Edit, WatchR.string.watch_edit_video, "short-edit") { it(clip) } }
            } else {
                hooks.onReport?.let { Item(Icons.Outlined.Flag, WatchR.string.watch_report, "short-report") { it(clip) } }
                if (hooks.onBlock != null && (name != null || !clip.summary.channelId.isNullOrBlank())) {
                    Item(Icons.Outlined.Block, WatchR.string.watch_block_channel, "short-block") { confirmsBlock = true }
                }
            }
            if (captions != null) {
                val icon = if (captions.isOn) Icons.Filled.ClosedCaption else Icons.Outlined.ClosedCaption
                val state = if (captions.isOn) PlayerR.string.aun_player_subtitles_on else PlayerR.string.aun_player_subtitles_off
                Item(icon, PlayerR.string.aun_player_subtitles, "short-captions", state) { captions.toggle() }
            }
            // Saving is for the account's own lists: the website shows it only to a signed-in viewer
            if (engagement.signedIn) {
                Item(Icons.Outlined.PlaylistAdd, ViewerR.string.viewer_save, "short-save") { if (vm.openSave()) saveOpen = true }
            }
            Item(Icons.Outlined.Settings, PlayerR.string.aun_player_quality, "short-quality") { settingsOpen = true }
        }
    }
    if (saveOpen) {
        SavePlaylistSheet(
            videoId = clip.id,
            playlists = engagement.playlists,
            failed = engagement.playlistsFailed,
            onToggle = vm::togglePlaylist,
            onCreate = vm::createPlaylist,
            onRetry = { vm.openSave() },
            onDismiss = { saveOpen = false }
        )
    }
    if (settingsOpen) {
        PlayerSettingsSheet(
            player,
            rememberPlayerUiState(player),
            onDismiss = { settingsOpen = false },
            extras = PlayerExtras(credits = hooks.credits),
            captionStyle = rememberCaptionStyleState()
        )
    }
    if (confirmsBlock) {
        ConfirmDialog(
            title = if (name != null) {
                aunString(WatchR.string.watch_block_channel_title, isolate(name))
            } else {
                stringResource(WatchR.string.watch_block_channel_title_unnamed)
            },
            message = stringResource(WatchR.string.watch_block_channel_body),
            confirmLabel = stringResource(WatchR.string.watch_block_confirm),
            onConfirm = {
                confirmsBlock = false
                hooks.onBlock?.invoke(clip)
            },
            onDismiss = { confirmsBlock = false }
        )
    }
}

@Composable
private fun ShortAction(icon: ImageVector, label: String, caption: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        ShortButton(icon, label, onClick, modifier)
        if (caption != null) {
            Text(
                caption,
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .background(Color.Black.copy(alpha = .60f), CircleShape)
                    .padding(horizontal = 6.dp, vertical = 1.dp)
            )
        }
    }
}

/** A round button that reads over any picture. */
@Composable
internal fun ShortButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, isOn: Boolean = true) {
    IconButton(
        onClick = onClick,
        enabled = isOn,
        modifier = modifier.size(48.dp).background(Color.Black.copy(alpha = .60f), CircleShape)
    ) {
        Icon(icon, contentDescription = label, tint = Color.White.copy(alpha = if (isOn) 1f else .38f))
    }
}

private val ACTIONS_WIDTH = 72.dp

/** The title and the channel with Subscribe, before the picture. */
private val TITLE_WIDTH = 216.dp

/** Under Back and Search. */
internal val TURNS_TOP = 64.dp
private val TURNS_HEIGHT = 112.dp

/** Two lines of the title and the channel's button. */
private val INFO_HEIGHT = 132.dp

/** Lower pages, such as a phone on its side, have no room for the title under the picture. */
private val TALL = 600.dp

/** Phones on their side, and the halves of a split screen: the column of buttons does not fit. */
private val LOW = 480.dp
private const val SHORT_RATIO = 9f / 16f
private const val MILLIS = 1_000L
private const val FEW_LINES = 3
private const val LONG_TEXT = 160

/** Dark enough from the title down for white words over a white picture. */
private val SHADE =
    Brush.verticalGradient(0f to Color.Transparent, .35f to Color.Black.copy(alpha = .6f), 1f to Color.Black.copy(alpha = .9f))
