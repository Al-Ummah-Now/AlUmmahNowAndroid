package net.alummahnow.tv

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.HowToReg
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.Player
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.model.VideoCredit
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.credit
import net.alummahnow.core.bridge.safety.ViewerReportUrls
import net.alummahnow.core.bridge.viewer.ReportReason
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.compactCount
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.isolate
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.feature.viewer.R as ViewerR
import net.alummahnow.feature.viewer.ViewerNotice
import net.alummahnow.feature.viewer.comments.label
import net.alummahnow.feature.viewer.engage.CreditViewModel
import net.alummahnow.feature.viewer.engage.EngagementState
import net.alummahnow.feature.viewer.engage.EngagementViewModel
import net.alummahnow.feature.watch.R as WatchR
import net.alummahnow.feature.watch.reportVideo
import net.alummahnow.player.R as PlayerR
import net.alummahnow.player.TrackOptions
import net.alummahnow.player.ui.rememberCaptionsSwitch
import net.alummahnow.player.ui.rememberPlayerUiState

/** What a button of the Short opened at the end of the screen. */
private enum class ShortPanel { CHANNELS, MORE, REPORT, BLOCK, SAVE, QUALITY }

private class ShortButton(val icon: ImageVector, val label: String, val caption: String, val tag: String, val act: () -> Unit)

/**
 * The buttons beside a Short: Like and Subscribe where there is an account or a way to one, and More last. [first] is the
 * one the remote comes to from the picture ([stage]).
 */
@Composable
internal fun BoxScope.TvShortButtons(
    clip: VideoDetail,
    player: Player,
    viewer: TvCreditViewer,
    first: FocusRequester,
    stage: FocusRequester,
    onBlock: () -> Unit,
    modifier: Modifier
) {
    val vm: EngagementViewModel = viewModel(key = "engage-${clip.id}-${viewer.userId.orEmpty()}") {
        EngagementViewModel(viewer.viewer.takeIf { viewer.userId != null }, viewer.userId, clip.id, clip.summary.channelId, clip.likes)
    }
    val engagement by vm.state.collectAsStateWithLifecycle()
    val credit = clip.summary.credit(currentLocale().language)
    val credits = credit?.let {
        viewModel<CreditViewModel>(key = "credit-${clip.id}-${viewer.userId.orEmpty()}") {
            CreditViewModel(viewer.viewer, viewer.userId, it, isOwn = { channel -> channel in viewer.ownChannels })
        }
    }
    ShortNotices(vm, credits, viewer.onSignIn)
    var panel by remember(clip.id) { mutableStateOf<ShortPanel?>(null) }
    var returnTo by remember { mutableStateOf<FocusRequester?>(null) }
    val stops = remember { List(MOST_BUTTONS) { if (it == 0) first else FocusRequester() } }
    // Only once the panel is gone: until then it keeps the remote
    LaunchedEffect(panel) {
        if (panel == null) returnTo?.requestFocus()
        if (panel == null) returnTo = null
    }
    val list = shortButtons(clip, engagement, vm, credit, viewer) { index, opened ->
        returnTo = stops[index]
        panel = opened
        if (opened == ShortPanel.CHANNELS) credits?.readAll()
    }
    val back = if (LocalLayoutDirection.current == LayoutDirection.Rtl) Key.DirectionRight else Key.DirectionLeft
    Column(modifier, Arrangement.spacedBy(12.dp, Alignment.Bottom), Alignment.CenterHorizontally) {
        list.forEachIndexed { index, button ->
            RoundButton(
                button,
                Modifier.focusRequester(stops[index]).onPreviewKeyEvent { event ->
                    event.onDirection { key ->
                        when (key) {
                            back -> stage.requestFocus()
                            Key.DirectionUp -> if (index > 0) stops[index - 1].requestFocus()
                            Key.DirectionDown -> if (index < list.lastIndex) stops[index + 1].requestFocus()
                        }
                    }
                }
            )
        }
    }
    val open = panel ?: return
    BackHandler { panel = ShortPanel.MORE.takeUnless { open == it || open == ShortPanel.CHANNELS } }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = SCRIM)))
    val end = Modifier.align(Alignment.CenterEnd)
    if (open == ShortPanel.CHANNELS && credit != null && credits != null) {
        val state by credits.state.collectAsStateWithLifecycle()
        TvChannelsPanel(credit, state, { it in viewer.ownChannels }, credits::toggle, end)
    } else {
        ShortMenu(open, clip, player, viewer, engagement, vm, end, onOpen = { panel = it }) {
            if (it) {
                returnTo = stage
                onBlock()
            }
            panel = null
        }
    }
}

@Composable
private fun shortButtons(
    clip: VideoDetail,
    engagement: EngagementState,
    vm: EngagementViewModel,
    credit: VideoCredit?,
    viewer: TvCreditViewer,
    onPanel: (Int, ShortPanel) -> Unit
): List<ShortButton> = buildList {
    val canAct = viewer.userId != null || viewer.onSignIn != null
    if (canAct) {
        val label = stringResource(if (engagement.liked) ViewerR.string.viewer_unlike else ViewerR.string.viewer_like)
        val icon = if (engagement.liked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder
        add(ShortButton(icon, label, compactCount(engagement.likes), "tv-short-like", vm::toggleLike))
    }
    val isOwn = clip.summary.channelId in viewer.ownChannels
    if (credit != null) {
        val label = stringResource(ViewerR.string.credit_sheet_title)
        val index = size
        add(ShortButton(Icons.Outlined.PersonAdd, label, label, "tv-short-channels") { onPanel(index, ShortPanel.CHANNELS) })
    } else if (canAct && engagement.canSubscribe && !isOwn) {
        val isOn = engagement.subscribed
        val label = stringResource(if (isOn) ViewerR.string.collection_subscribed else ViewerR.string.collection_subscribe)
        val icon = if (isOn) Icons.Filled.HowToReg else Icons.Outlined.PersonAdd
        add(ShortButton(icon, label, label, "tv-short-subscribe", vm::toggleSubscribe))
    }
    val more = stringResource(WatchR.string.watch_more_actions)
    val index = size
    add(ShortButton(Icons.Filled.MoreHoriz, more, "", "tv-short-more") { onPanel(index, ShortPanel.MORE) })
}

/** Says what came of an action; one that needs an account leads to signing in. */
@Composable
private fun ShortNotices(vm: EngagementViewModel, credits: CreditViewModel?, onSignIn: (() -> Unit)?) {
    val context = LocalContext.current
    LaunchedEffect(vm, credits) {
        val all = if (credits == null) vm.notices else merge(vm.notices, credits.notices)
        all.collect { notice ->
            when (notice) {
                ViewerNotice.SignInNeeded -> onSignIn?.invoke()
                is ViewerNotice.Plain -> {
                    val resources = context.resources
                    val text = notice.arg?.let { resources.aunString(notice.text, it) } ?: resources.getString(notice.text)
                    Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}

@Composable
private fun RoundButton(button: ShortButton, focus: Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val isFocused by interaction.collectIsFocusedAsState()
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            focus
                .ring(isFocused, LocalFanous.current.colors.focusRing.color)
                .size(48.dp)
                .background(Color.White.copy(alpha = .16f), CircleShape)
                .clickable(interaction, indication = null, role = Role.Button, onClick = button.act)
                .semantics { contentDescription = button.label }
                .testTag(button.tag),
            contentAlignment = Alignment.Center
        ) { Icon(button.icon, contentDescription = null, tint = Color.White) }
        if (button.caption.isNotEmpty()) {
            Text(
                button.caption,
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** More, and what its entries open. [onDone] closes it; with true the Short's channel is to be blocked. */
@Composable
private fun ShortMenu(
    open: ShortPanel,
    clip: VideoDetail,
    player: Player,
    viewer: TvCreditViewer,
    engagement: EngagementState,
    vm: EngagementViewModel,
    modifier: Modifier,
    onOpen: (ShortPanel) -> Unit,
    onDone: (Boolean) -> Unit
) {
    val name = clip.summary.channelLabel(currentLocale().language)
    val repository = viewer.viewer.takeIf { viewer.userId != null }
    val panel: @Composable (String, Boolean, @Composable ColumnScope.() -> Unit) -> Unit = { title, hasButtons, content ->
        TvPanel(title, modifier.testTag("tv-short-panel"), hasButtons, spacing = 12.dp, content)
    }
    when (open) {
        ShortPanel.REPORT -> panel(stringResource(WatchR.string.watch_report), repository != null) {
            if (repository == null) ReportAddress(clip.id) else ReportReasons(repository, clip.id) { onDone(false) }
        }
        ShortPanel.BLOCK -> {
            val title = name?.let { aunString(WatchR.string.watch_block_channel_title, isolate(it)) }
            panel(title ?: stringResource(WatchR.string.watch_block_channel_title_unnamed), true) {
                Text(
                    stringResource(R.string.tv_block_channel_body),
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodyLarge
                )
                Entry(stringResource(WatchR.string.watch_block_confirm), "tv-short-block-confirm", isFirst = true) { onDone(true) }
                Entry(stringResource(R.string.tv_cancel), "tv-short-block-cancel") { onOpen(ShortPanel.MORE) }
            }
        }
        ShortPanel.SAVE -> panel(stringResource(ViewerR.string.viewer_save), true) { SaveEntries(clip.id, engagement, vm) }
        ShortPanel.QUALITY -> panel(stringResource(PlayerR.string.aun_player_quality), true) { QualityEntries(player) { onDone(false) } }
        else -> panel(stringResource(WatchR.string.watch_more_actions), true) {
            val isOwn = clip.summary.channelId in viewer.ownChannels
            val canBlock = !isOwn && (name != null || !clip.summary.channelId.isNullOrBlank())
            MoreEntries(player, canReport = !isOwn, canBlock, canSave = engagement.signedIn, onOpen) { onDone(false) }
        }
    }
}

@Composable
private fun Entry(
    label: String,
    tag: String,
    isFirst: Boolean = false,
    isChosen: Boolean? = null,
    onClick: () -> Unit
) = TvAction(
    label,
    Modifier.fillMaxWidth().testTag(tag),
    initialFocus = isFirst,
    selected = isChosen,
    icon = Icons.Filled.Check.takeIf { isChosen == true },
    onClick = onClick
)

/** Only what applies to this Short; the first entry there is takes the focus. */
@Composable
private fun MoreEntries(
    player: Player,
    canReport: Boolean,
    canBlock: Boolean,
    canSave: Boolean,
    onOpen: (ShortPanel) -> Unit,
    onDone: () -> Unit
) {
    val captions = rememberCaptionsSwitch(player)
    val hasQualities = TrackOptions.qualities(rememberPlayerUiState(player).tracks).size > 1
    if (canReport) Entry(stringResource(WatchR.string.watch_report), "tv-short-report", isFirst = true) { onOpen(ShortPanel.REPORT) }
    if (canBlock) Entry(stringResource(WatchR.string.watch_block_channel), "tv-short-block") { onOpen(ShortPanel.BLOCK) }
    if (captions != null) {
        val state = if (captions.isOn) PlayerR.string.aun_player_subtitles_on else PlayerR.string.aun_player_subtitles_off
        val label = "${stringResource(PlayerR.string.aun_player_subtitles)}: ${stringResource(state)}"
        Entry(label, "tv-short-captions", isFirst = !canReport) {
            captions.toggle()
            onDone()
        }
    }
    if (canSave) {
        Entry(stringResource(ViewerR.string.viewer_save), "tv-short-save", isFirst = !canReport && captions == null) {
            onOpen(ShortPanel.SAVE)
        }
    }
    if (hasQualities) Entry(stringResource(PlayerR.string.aun_player_quality), "tv-short-quality") { onOpen(ShortPanel.QUALITY) }
}

@Composable
private fun ReportReasons(repository: ViewerRepository, videoId: String, onDone: () -> Unit) {
    val context = LocalContext.current
    // The panel closes before the answer comes, so the request runs in the page's scope
    val scope = LocalLifecycleOwner.current.lifecycleScope
    ReportReason.entries.forEachIndexed { index, reason ->
        Entry(stringResource(reason.label), "tv-report-${reason.apiValue}", isFirst = index == 0) {
            onDone()
            scope.launch {
                val message = reportVideo(repository, videoId, reason, details = null)
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }
        }
    }
}

/** A guest reports on the website: its report page to type, and in the code with the Short already named. */
@Composable
private fun ReportAddress(videoId: String) {
    val url = ViewerReportUrls.videoUrl(videoId, currentLocale().language, BuildConfig.WEB_HOST)
    Text(stringResource(R.string.support_scan), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
    TvQrCode(url, Modifier.size(200.dp))
    Text(
        url.substringBefore('?').removePrefix("https://"),
        Modifier.testTag("tv-report-address"),
        color = MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Ltr)
    )
}

/** Watch later, then the account's playlists. */
@Composable
private fun SaveEntries(videoId: String, engagement: EngagementState, vm: EngagementViewModel) {
    LaunchedEffect(vm) { vm.openSave() }
    Entry(
        stringResource(ViewerR.string.viewer_watch_later),
        "tv-save-watch-later",
        isFirst = true,
        isChosen = engagement.inWatchLater,
        onClick = vm::toggleWatchLater
    )
    engagement.playlists.orEmpty().forEach { playlist ->
        Entry(playlist.title, "tv-save-${playlist.id}", isChosen = videoId in playlist.videoIds) { vm.togglePlaylist(playlist) }
    }
    when {
        engagement.playlistsFailed -> Entry(stringResource(R.string.tv_retry), "tv-save-retry") { vm.openSave() }
        engagement.playlists == null -> CircularProgressIndicator(Modifier.padding(12.dp))
    }
}

@Composable
private fun QualityEntries(player: Player, onDone: () -> Unit) {
    val ui = rememberPlayerUiState(player)
    val chosen = TrackOptions.selectedQuality(ui.params, ui.tracks)
    TrackOptions.qualities(ui.tracks).forEach { quality ->
        val height = quality.height
        val label = if (height == null) {
            stringResource(PlayerR.string.aun_player_quality_auto)
        } else {
            aunString(PlayerR.string.aun_player_quality_p, height)
        }
        val isChosen = height == chosen.height
        Entry(label, "tv-quality-${height ?: "auto"}", isFirst = isChosen, isChosen = isChosen) {
            player.trackSelectionParameters = TrackOptions.applyQuality(player.trackSelectionParameters, ui.tracks, quality)
            onDone()
        }
    }
}

private const val MOST_BUTTONS = 3
