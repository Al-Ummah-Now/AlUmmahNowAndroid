package net.alummahnow.tv

import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.media3.ui.R as Media3R
import net.alummahnow.core.bridge.model.CreditedChannel
import net.alummahnow.core.bridge.model.VideoCredit
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.design.components.ChannelAvatar
import net.alummahnow.design.components.ChannelStack
import net.alummahnow.design.format.creditRest
import net.alummahnow.design.format.creditText
import net.alummahnow.design.format.subscribersLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.feature.viewer.R as ViewerR
import net.alummahnow.feature.viewer.ViewerNotice
import net.alummahnow.feature.viewer.discovery.forCard
import net.alummahnow.feature.viewer.engage.CreditSubscribeButton
import net.alummahnow.feature.viewer.engage.CreditSubscription
import net.alummahnow.feature.viewer.engage.CreditViewModel

/** Who is watching on this TV: the account's viewer (null for a guest), its channels, and the way to sign in. */
internal class TvCreditViewer(
    val viewer: ViewerRepository? = null,
    val userId: String? = null,
    val ownChannels: Set<String> = emptySet(),
    val onSignIn: (() -> Unit)? = null
)

/**
 * A video of two channels or more, over the TV player: its title and a button with its channels while the controls
 * show, between the play buttons and the seek bar for the remote too. The button opens the list of channels.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun BoxScope.TvCredit(id: String, title: String, credit: VideoCredit, view: PlayerView, viewer: TvCreditViewer) {
    val isOwn = { channel: String -> channel in viewer.ownChannels }
    val vm: CreditViewModel = viewModel(key = "tv-credit-$id-${viewer.userId.orEmpty()}") {
        CreditViewModel(viewer.viewer, viewer.userId, credit, isOwn)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    var shown by remember(view) { mutableStateOf(view.isControllerFullyVisible) }
    var open by remember(id) { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    var back by remember(id) { mutableStateOf(false) }
    val pill = remember { FocusRequester() }
    DisposableEffect(view) {
        view.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { shown = it == View.VISIBLE })
        onDispose { view.setControllerVisibilityListener(null as PlayerView.ControllerVisibilityListener?) }
    }
    // The controls stay while the remote is on the button or in the list.
    val stay = focused || open
    DisposableEffect(view, stay) {
        val timeout = view.controllerShowTimeoutMs
        if (stay) {
            view.controllerShowTimeoutMs = 0
            view.showController()
        }
        onDispose {
            if (stay) {
                view.controllerShowTimeoutMs = timeout
                view.showController()
            }
        }
    }
    // Under the open list the controls are out of the remote's reach.
    DisposableEffect(view, open) {
        view.descendantFocusability = if (open) ViewGroup.FOCUS_BLOCK_DESCENDANTS else ViewGroup.FOCUS_AFTER_DESCENDANTS
        onDispose { view.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS }
    }
    DisposableEffect(view) {
        view.leadTo { pill.requestFocus() }
        onDispose { view.leadTo(null) }
    }
    LaunchedEffect(back) {
        if (back) {
            pill.requestFocus()
            back = false
        }
    }
    LaunchedEffect(vm) {
        vm.notices.collect { if (it == ViewerNotice.SignInNeeded) viewer.onSignIn?.invoke() }
    }
    if (shown || stay) {
        CreditPill(
            title,
            credit,
            Modifier.align(Alignment.BottomStart).padding(start = PILL_START, bottom = PILL_BOTTOM),
            Modifier
                .focusRequester(pill)
                .onFocusChanged { focused = it.isFocused }
                .onPreviewKeyEvent { event ->
                    val target = when (event.key) {
                        Key.DirectionUp -> Media3R.id.exo_play_pause
                        Key.DirectionDown -> Media3R.id.exo_progress
                        else -> null
                    }
                    if (target != null && event.type == KeyEventType.KeyDown) view.findViewById<View>(target)?.requestFocus()
                    target != null
                }
        ) {
            open = true
            vm.readAll()
        }
    }
    if (open) {
        BackHandler { open = false }
        // Only once the list is gone: until then it keeps the remote.
        DisposableEffect(Unit) { onDispose { back = true } }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = SCRIM)))
        TvChannelsPanel(credit, state, isOwn, vm::toggle, Modifier.align(Alignment.CenterEnd))
    }
}

/** From the play buttons Down, and from the seek bar Up, lead to the credit, which stands between them. */
private fun PlayerView.leadTo(credit: (() -> Unit)?) {
    fun on(id: Int, code: Int) {
        val listener = credit?.let { go ->
            View.OnKeyListener { _, pressed, event ->
                val ours = pressed == code
                if (ours && event.action == KeyEvent.ACTION_DOWN) go()
                ours
            }
        }
        findViewById<View>(id)?.setOnKeyListener(listener)
    }
    PLAY_BUTTONS.forEach { on(it, KeyEvent.KEYCODE_DPAD_DOWN) }
    on(Media3R.id.exo_progress, KeyEvent.KEYCODE_DPAD_UP)
}

@Composable
private fun CreditPill(title: String, credit: VideoCredit, modifier: Modifier, focus: Modifier, onOpen: () -> Unit) {
    val names = credit.channels.map { it.name }
    val spoken = creditText(names)
    val interaction = remember { MutableInteractionSource() }
    val isFocused by interaction.collectIsFocusedAsState()
    val colors = LocalFanous.current.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = TITLE_WIDTH)
        )
        Row(
            focus
                .ring(isFocused, colors.focusRing.color)
                .clip(CircleShape)
                // Not the raised surface: a channel without a picture has that behind its letter
                .background(colors.surface.color, CircleShape)
                .clickable(interaction, indication = null, role = Role.Button, onClick = onOpen)
                .heightIn(min = PILL_HEIGHT)
                .padding(horizontal = 12.dp)
                .semantics(mergeDescendants = true) { contentDescription = spoken }
                .testTag("tv-credit"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ChannelStack(credit.forCard(), PILL_PICTURE)
            Text(
                names.first(),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary.color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = NAME_WIDTH)
            )
            Text(creditRest(names), style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary.color, maxLines = 1)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.textPrimary.color)
        }
    }
}

/** The channels of the video at the end of the screen, each with its own Subscribe for the remote; Back closes it. */
@Composable
internal fun TvChannelsPanel(
    credit: VideoCredit,
    state: Map<String, CreditSubscription>,
    isOwn: (String) -> Boolean,
    onToggle: (CreditedChannel) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalFanous.current.colors
    val start = remember { FocusRequester() }
    val firstWithButton = credit.channels.firstOrNull { !credit.madeForKids && it.id != null && !isOwn(it.id.orEmpty()) }
    LaunchedEffect(Unit) { start.requestFocus() }
    Column(
        modifier
            .fillMaxHeight()
            .fillMaxWidth(PANEL_SHARE)
            .background(colors.surface.color)
            // The remote stays in the list until Back.
            .focusProperties { onExit = { cancelFocusChange() } }
            .focusGroup()
            .then(if (firstWithButton == null) Modifier.focusRequester(start).focusable() else Modifier)
            .padding(horizontal = 24.dp, vertical = 28.dp)
            .testTag("tv-credit-panel")
    ) {
        Text(
            stringResource(ViewerR.string.credit_sheet_title),
            style = MaterialTheme.typography.titleLarge,
            color = colors.textPrimary.color,
            modifier = Modifier.padding(bottom = FanousTokens.Spacing.md).semantics { heading() }
        )
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            credit.channels.forEachIndexed { index, channel ->
                if (index > 0) HorizontalDivider(color = colors.divider.color)
                val requester = Modifier.focusRequester(start).takeIf { channel == firstWithButton } ?: Modifier
                TvChannelRow(channel, credit.madeForKids, state[channel.id] ?: CreditSubscription(), isOwn, requester) { onToggle(channel) }
            }
        }
        Text(
            stringResource(R.string.tv_press_back),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary.color,
            modifier = Modifier.padding(top = FanousTokens.Spacing.md)
        )
    }
}

@Composable
private fun TvChannelRow(
    channel: CreditedChannel,
    kids: Boolean,
    row: CreditSubscription,
    isOwn: (String) -> Boolean,
    focus: Modifier,
    onToggle: () -> Unit
) {
    val colors = LocalFanous.current.colors
    val plain = kids || channel.id == null
    var isFocused by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
    ) {
        ChannelAvatar(channel.avatarUrl, channel.name, size = 44.dp)
        Column(Modifier.weight(1f)) {
            Text(
                channel.name,
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary.color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            row.subscribers?.takeUnless { plain || it <= 0 }?.let {
                Text(subscribersLabel(it), style = MaterialTheme.typography.bodySmall, color = colors.textSecondary.color, maxLines = 1)
            }
        }
        when {
            plain -> Unit
            isOwn(channel.id.orEmpty()) -> Text(
                stringResource(ViewerR.string.credit_your_channel),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary.color
            )
            else -> CreditSubscribeButton(
                channel,
                row,
                focus.onFocusChanged { isFocused = it.isFocused }.ring(isFocused, colors.focusRing.color),
                onClick = onToggle
            )
        }
    }
}

/** The ring of what the remote is on, with a gap, so it shows around a gold button too. The room is kept without it. */
private fun Modifier.ring(focused: Boolean, color: Color): Modifier =
    border(RING, if (focused) color else Color.Transparent, CircleShape).padding(RING_ROOM)

private val PLAY_BUTTONS = listOf(
    Media3R.id.exo_play_pause,
    Media3R.id.exo_prev,
    Media3R.id.exo_next,
    Media3R.id.exo_rew,
    Media3R.id.exo_ffwd,
    Media3R.id.exo_rew_with_amount,
    Media3R.id.exo_ffwd_with_amount
)

/** Above Media3's seek bar, inside the part every TV shows. */
private val PILL_START = 28.dp
private val PILL_BOTTOM = 80.dp
private val PILL_HEIGHT = 40.dp
private val PILL_PICTURE = 28.dp
private val TITLE_WIDTH = 560.dp
private val NAME_WIDTH = 260.dp
private val RING = 2.dp
private val RING_ROOM = 4.dp
private const val PANEL_SHARE = 0.42f
private const val SCRIM = 0.55f
