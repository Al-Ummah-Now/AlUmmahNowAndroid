package net.alummahnow.feature.studio.live

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.alummahnow.core.bridge.studio.LiveStreamDraft
import net.alummahnow.design.components.FanousMaterialKind
import net.alummahnow.design.components.LanternLoader
import net.alummahnow.design.components.fanousMaterial
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.design.theme.siteLantern
import net.alummahnow.feature.studio.R

/** What the page asks for. [GoLiveRoute] gives them to the [LiveSession]. */
class GoLiveActions(
    val onClose: () -> Unit = {},
    val onSwitchCamera: () -> Unit = {},
    val onMicrophone: (LiveDevice) -> Unit = {},
    val onMicrophonesOpened: () -> Unit = {},
    val onDraft: ((LiveStreamDraft) -> LiveStreamDraft) -> Unit = {},
    val onGoLive: () -> Unit = {},
    val onCancelStart: () -> Unit = {},
    /** The permission request, or the app's settings once Android no longer shows it. */
    val onAllow: () -> Unit = {},
    val onRetryCamera: () -> Unit = {},
    val onMute: () -> Unit = {},
    val onLight: () -> Unit = {},
    val onToggleChat: () -> Unit = {},
    val onChatText: (String) -> Unit = {},
    val onSendChat: () -> Unit = {},
    val onAskEnd: () -> Unit = {},
    val onStayLive: () -> Unit = {},
    val onEnd: () -> Unit = {}
)

/** What only the page knows, next to the stream's own [LiveSessionState]. */
data class GoLivePage(
    /** Android's question is on the screen: nothing is refused yet. */
    val isAskingPermission: Boolean = false,
    /** Android does not ask again, so the way is the app's settings. */
    val mustUseSettings: Boolean = false,
    val areNotificationsOn: Boolean = true,
    val isEndAsked: Boolean = false,
    /** The chat is not as the layout starts with: open over the picture on a phone, away on a wide screen. */
    val isChatToggled: Boolean = false
)

private enum class LiveLayout { SHEET, SIDE, STACKED }

/** Setup, on air and the messages over them. The page after the stream is [LiveEndedScreen]. */
@Composable
fun GoLiveScreen(
    state: LiveSessionState,
    page: GoLivePage,
    actions: GoLiveActions,
    modifier: Modifier = Modifier,
    preview: @Composable (Modifier) -> Unit
) {
    BoxWithConstraints(modifier.fillMaxSize().fanousMaterial(FanousMaterialKind.Page, RectangleShape).testTag("go-live")) {
        val layout = when {
            maxWidth > maxHeight -> LiveLayout.SIDE
            maxWidth >= STACKED_FROM -> LiveLayout.STACKED
            else -> LiveLayout.SHEET
        }
        val height = maxHeight
        val isSmall = height < SMALL_HEIGHT
        val isCovered = when (state.step) {
            LiveStep.ENDING, LiveStep.STOPPED, LiveStep.LEFT_OVER -> true
            LiveStep.ON_AIR -> page.isEndAsked
            else -> false
        }
        Box(Modifier.fillMaxSize().then(if (isCovered) Modifier.clearAndSetSemantics { } else Modifier)) {
            when (layout) {
                LiveLayout.SHEET -> SheetLayout(state, page, actions, height, preview)
                LiveLayout.SIDE -> SideLayout(state, page, actions, isSmall, preview)
                LiveLayout.STACKED -> StackedLayout(state, page, actions, preview)
            }
        }
        LiveMessages(state, page, actions)
    }
}

// region Layouts

@Composable
private fun SheetLayout(
    state: LiveSessionState,
    page: GoLivePage,
    actions: GoLiveActions,
    height: Dp,
    preview: @Composable (Modifier) -> Unit
) {
    val isTyping = isKeyboardOpen()
    val isChatOpen = page.isChatToggled && state.isChatOpen && state.step == LiveStep.ON_AIR
    BackHandler(enabled = isChatOpen, onBack = actions.onToggleChat)
    Picture(Modifier.fillMaxSize(), preview) {}
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            TopRow(state, actions)
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { CameraMessage(state, page, actions) }
            if (state.step == LiveStep.ON_AIR &&
                state.isChatOpen &&
                !isChatOpen
            ) {
                ChatBubbles(state.chat, Modifier.fillMaxWidth(BUBBLE_WIDTH))
            }
        }
        val bottom = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
        when {
            isChatOpen -> ChatCard(
                state,
                actions,
                Modifier.windowInsetsPadding(bottom).padding(8.dp).fillMaxWidth().heightIn(max = height * CHAT_HEIGHT),
                onClose = actions.onToggleChat
            )
            state.step == LiveStep.SETUP || state.step == LiveStep.STARTING -> Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = height * if (state.problem?.isAboutCamera == true) SHEET_HEIGHT_NO_PICTURE else SHEET_HEIGHT)
                    .fanousMaterial(FanousMaterialKind.Card, RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                    .windowInsetsPadding(bottom)
                    .padding(start = 18.dp, top = 20.dp, end = 18.dp, bottom = 22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (state.step == LiveStep.SETUP) SetupForm(state, page, actions, isNarrow = false) else StartingNote(state, actions)
                    if (state.step == LiveStep.SETUP && isTyping) SetupEnd(state, actions)
                }
                if (state.step == LiveStep.SETUP && !isTyping) SetupEnd(state, actions)
            }
            else -> Controls(
                state,
                page.isChatToggled,
                actions,
                Modifier.windowInsetsPadding(bottom).padding(16.dp).fillMaxWidth(),
                Arrangement.SpaceEvenly
            )
        }
    }
}

@Composable
private fun SideLayout(
    state: LiveSessionState,
    page: GoLivePage,
    actions: GoLiveActions,
    isSmall: Boolean,
    preview: @Composable (Modifier) -> Unit
) {
    val gap = if (isSmall) 12.dp else 20.dp
    Row(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(gap),
        horizontalArrangement = Arrangement.spacedBy(gap)
    ) {
        Picture(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(20.dp)), preview) { OverPicture(state, page, actions) }
        val width = Modifier.width(if (isSmall) 300.dp else 380.dp)
        if (state.step == LiveStep.SETUP || state.step == LiveStep.STARTING) {
            SetupCard(state, page, actions, width)
        } else if (state.isChatOpen && !page.isChatToggled) {
            ChatCard(state, actions, width.fillMaxHeight())
        }
    }
}

@Composable
private fun StackedLayout(state: LiveSessionState, page: GoLivePage, actions: GoLiveActions, preview: @Composable (Modifier) -> Unit) {
    val isSetup = state.step == LiveStep.SETUP || state.step == LiveStep.STARTING
    val hasPanel = isSetup || (state.isChatOpen && !page.isChatToggled)
    Column(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        val size = if (hasPanel) Modifier.weight(1f, fill = false).aspectRatio(PICTURE_RATIO) else Modifier.weight(1f)
        Picture(Modifier.fillMaxWidth().then(size).clip(RoundedCornerShape(20.dp)), preview) { OverPicture(state, page, actions) }
        if (isSetup) {
            SetupCard(state, page, actions, Modifier.fillMaxWidth())
        } else if (hasPanel) {
            ChatCard(state, actions, Modifier.fillMaxWidth().weight(1f))
        }
    }
}

/** The preview with a shade at the top and bottom, so what stands on it can be read. */
@Composable
private fun Picture(modifier: Modifier, preview: @Composable (Modifier) -> Unit, over: @Composable BoxScope.() -> Unit) {
    Box(modifier.background(FanousTokens.NightDeep)) {
        preview(Modifier.fillMaxSize())
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.55f),
                    0.24f to Color.Transparent,
                    0.6f to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.7f)
                )
            )
        )
        over()
    }
}

@Composable
private fun OverPicture(state: LiveSessionState, page: GoLivePage, actions: GoLiveActions) {
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        TopRow(state, actions)
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { CameraMessage(state, page, actions) }
        if (state.step == LiveStep.ON_AIR || state.step == LiveStep.ENDING) {
            Controls(state, !page.isChatToggled, actions, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun SetupCard(state: LiveSessionState, page: GoLivePage, actions: GoLiveActions, modifier: Modifier) {
    val isTyping = isKeyboardOpen()
    val f = LocalFanous.current
    Column(
        modifier
            .fanousMaterial(FanousMaterialKind.Card, LiveCardShape)
            .padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (state.step == LiveStep.SETUP) {
                Text(
                    stringResource(R.string.studio_live_new),
                    Modifier.semantics { heading() },
                    color = f.colors.textPrimary.color,
                    fontSize = 20.sp,
                    lineHeight = 30.sp,
                    fontWeight = FontWeight.SemiBold
                )
                SetupForm(state, page, actions, isNarrow = true)
            } else {
                StartingNote(state, actions)
            }
            if (state.step == LiveStep.SETUP && isTyping) SetupEnd(state, actions)
        }
        if (state.step == LiveStep.SETUP && !isTyping) SetupEnd(state, actions)
    }
}

// endregion

// region Over the picture

@Composable
private fun TopRow(state: LiveSessionState, actions: GoLiveActions) {
    if (state.step == LiveStep.SETUP || state.step == LiveStep.STARTING) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val isSetup = state.step == LiveStep.SETUP
            GlassIconButton(
                Icons.Outlined.Close,
                stringResource(if (isSetup) R.string.studio_live_close else R.string.studio_live_cancel),
                if (isSetup) actions.onClose else actions.onCancelStart,
                Modifier.testTag("live-close")
            )
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                GlassPill { GlassText(stringResource(R.string.studio_live_preview_note)) }
            }
            val camera = state.camera
            if (camera != null && state.cameras.size > 1) {
                GlassIconButton(
                    Icons.Outlined.Sync,
                    stringResource(R.string.studio_live_switch_camera),
                    actions.onSwitchCamera,
                    Modifier.testTag("live-switch-camera"),
                    state = liveDeviceName(camera)
                )
            } else {
                Spacer(Modifier.size(48.dp))
            }
        }
    } else if (state.step == LiveStep.ON_AIR || state.step == LiveStep.ENDING) {
        OnAirRow(state, actions)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OnAirRow(state: LiveSessionState, actions: GoLiveActions) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FlowRow(
                Modifier.weight(1f).padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                OnAirPill(state.startedAtMs)
                state.viewers?.let { ViewersPill(it, Icons.Outlined.Visibility) }
                if (state.connection == LiveConnection.GOOD) {
                    GlassPill(Modifier.testTag("live-connection-good")) {
                        SignalBars(level = 4, color = FanousTokens.GoodOnNight)
                        GlassText(stringResource(R.string.studio_live_connection_good))
                    }
                }
            }
            EndStreamButton(actions.onAskEnd)
        }
        if (state.connection != LiveConnection.GOOD) ConnectionBanner(state.connection)
    }
}

@Composable
private fun ConnectionBanner(connection: LiveConnection) {
    val (title, note) = when (connection) {
        LiveConnection.GOOD, LiveConnection.WEAK -> R.string.studio_live_connection_weak to R.string.studio_live_connection_weak_note
        LiveConnection.RECONNECTING -> R.string.studio_live_reconnecting to R.string.studio_live_reconnecting_note
        LiveConnection.PAUSED_IN_USE -> R.string.studio_live_paused to R.string.studio_live_paused_in_use_note
        LiveConnection.PAUSED_CAMERA -> R.string.studio_live_paused to R.string.studio_live_paused_camera_note
    }
    val shape = RoundedCornerShape(FanousTokens.Radius.lg)
    Row(
        Modifier
            .widthIn(max = 460.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(GlassFill)
            .border(1.dp, siteLantern, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
            .testTag("live-connection"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        when (connection) {
            LiveConnection.PAUSED_IN_USE, LiveConnection.PAUSED_CAMERA ->
                Icon(Icons.Outlined.VideocamOff, contentDescription = null, tint = siteLantern, modifier = Modifier.size(20.dp))
            else -> SignalBars(level = if (connection == LiveConnection.RECONNECTING) 0 else 2, color = siteLantern)
        }
        Column {
            Text(stringResource(title), color = GlassInk, fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
            Text(stringResource(note), color = GlassInkMuted, fontSize = 13.sp, lineHeight = 20.sp)
        }
    }
}

/** Why there is no picture, and what helps. */
@Composable
private fun CameraMessage(state: LiveSessionState, page: GoLivePage, actions: GoLiveActions) {
    val problem = state.problem?.takeIf { state.step == LiveStep.SETUP && it.isAboutCamera } ?: return
    if (page.isAskingPermission) return
    val title = when (problem) {
        LiveProblem.CAMERA_DENIED -> R.string.studio_live_camera_off
        LiveProblem.MICROPHONE_DENIED, LiveProblem.NO_MICROPHONE -> R.string.studio_live_microphone_off
        else -> R.string.studio_live_no_picture
    }
    val isMicrophone = problem == LiveProblem.MICROPHONE_DENIED || problem == LiveProblem.NO_MICROPHONE
    Column(
        Modifier
            .widthIn(max = 360.dp)
            .clip(LiveCardShape)
            .background(GlassFill)
            .verticalScroll(rememberScrollState())
            .padding(18.dp)
            .testTag("live-camera-message"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            if (isMicrophone) Icons.Outlined.MicOff else Icons.Outlined.VideocamOff,
            contentDescription = null,
            tint = siteLantern,
            modifier = Modifier.size(28.dp)
        )
        GlassText(stringResource(title), Modifier.semantics { heading() })
        CenteredGlassNote(stringResource(problem.text()))
        if (problem.isAboutPermission) {
            if (page.mustUseSettings) CenteredGlassNote(stringResource(R.string.studio_live_settings_hint))
            LiveButton(
                stringResource(if (page.mustUseSettings) R.string.studio_live_open_settings else R.string.studio_live_allow),
                actions.onAllow,
                Modifier.testTag("live-allow"),
                minHeight = 48
            )
        } else {
            LiveButton(
                stringResource(R.string.studio_live_retry),
                actions.onRetryCamera,
                Modifier.testTag("live-camera-retry"),
                minHeight = 48
            )
        }
    }
}

@Composable
private fun CenteredGlassNote(text: String) = Text(
    text,
    color = GlassInkMuted,
    fontSize = 14.sp,
    lineHeight = 22.sp,
    textAlign = TextAlign.Center
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Controls(
    state: LiveSessionState,
    isChatShown: Boolean,
    actions: GoLiveActions,
    modifier: Modifier,
    spread: Arrangement.Horizontal = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally)
) {
    FlowRow(
        modifier,
        horizontalArrangement = spread,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        LiveControl(
            if (state.isMuted) Icons.Outlined.MicOff else Icons.Outlined.Mic,
            stringResource(if (state.isMuted) R.string.studio_live_unmute else R.string.studio_live_mute),
            actions.onMute,
            Modifier.testTag("live-mute"),
            isOn = state.isMuted
        )
        val camera = state.camera
        if (camera != null && state.cameras.size > 1) {
            LiveControl(
                Icons.Outlined.Sync,
                stringResource(R.string.studio_live_flip),
                actions.onSwitchCamera,
                Modifier.testTag("live-flip"),
                state = liveDeviceName(camera)
            )
        }
        if (state.hasTorch) {
            LiveControl(
                Icons.Outlined.Bolt,
                stringResource(R.string.studio_live_light),
                actions.onLight,
                Modifier.testTag("live-light"),
                isOn = state.isTorchOn,
                state = stringResource(if (state.isTorchOn) R.string.studio_live_light_on else R.string.studio_live_light_off)
            )
        }
        if (state.isChatOpen) {
            LiveControl(
                Icons.AutoMirrored.Outlined.Chat,
                stringResource(R.string.studio_live_chat),
                actions.onToggleChat,
                Modifier.testTag("live-chat-toggle"),
                state = stringResource(if (isChatShown) R.string.studio_live_chat_shown else R.string.studio_live_chat_hidden)
            )
        }
    }
}

// endregion

// region Setup

/** [isNarrow]: one field under the other. */
@Composable
private fun SetupForm(state: LiveSessionState, page: GoLivePage, actions: GoLiveActions, isNarrow: Boolean) {
    LiveTitleField(state.draft, state.isTitleMissing, actions.onDraft)
    LiveDescriptionField(state.draft, actions.onDraft)
    LiveTagsField(state.draft, actions.onDraft)
    if (isNarrow || LocalDensity.current.fontScale > SIDE_BY_SIDE_FONT) {
        WhoCanWatch(state.draft, actions.onDraft)
        MicrophoneChoice(state, actions)
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WhoCanWatch(state.draft, actions.onDraft, Modifier.weight(1f))
            MicrophoneChoice(state, actions, Modifier.weight(1f))
        }
    }
    ChatSwitch(state.draft.allowChat) { isOn -> actions.onDraft { it.copy(allowChat = isOn) } }
    val isUpright = isScreenUpright()
    LiveNote(
        stringResource(if (isUpright) R.string.studio_live_upright else R.string.studio_live_wide),
        icon = Icons.Outlined.ScreenRotation
    )
    LiveNote(stringResource(if (page.areNotificationsOn) R.string.studio_live_stay_note else R.string.studio_live_stay_note_silent))
}

/**
 * Go live and what stands in its way: in view however far the form is scrolled. While the keyboard is open it is the
 * form's last line instead, and the field being typed in has the room.
 */
@Composable
private fun SetupEnd(state: LiveSessionState, actions: GoLiveActions) {
    val problem = state.problem
    if (problem != null && !problem.isAboutCamera) LiveProblemText(stringResource(problem.text()))
    LiveButton(
        stringResource(R.string.studio_live_go),
        actions.onGoLive,
        Modifier.fillMaxWidth().testTag("live-go"),
        icon = Icons.Outlined.Sensors,
        enabled = problem == null || !problem.isAboutCamera
    )
}

@Composable
private fun isKeyboardOpen(): Boolean = WindowInsets.ime.getBottom(LocalDensity.current) > 0

@Composable
private fun isScreenUpright(): Boolean =
    LocalConfiguration.current.let { it.screenHeightDp >= it.screenWidthDp }

@Composable
private fun MicrophoneChoice(state: LiveSessionState, actions: GoLiveActions, modifier: Modifier = Modifier) {
    val builtIn = LiveDevice(id = "", name = null, kind = LiveDeviceKind.BUILT_IN_MICROPHONE)
    LiveChoice(
        label = stringResource(R.string.studio_live_microphone),
        icon = Icons.Outlined.Mic,
        selected = liveDeviceName(state.microphone ?: builtIn, state.microphones),
        options = state.microphones.map { it to liveDeviceName(it, state.microphones) },
        onSelect = actions.onMicrophone,
        modifier = modifier.testTag("live-microphone"),
        onOpen = actions.onMicrophonesOpened
    )
}

@Composable
private fun StartingNote(state: LiveSessionState, actions: GoLiveActions) {
    val f = LocalFanous.current
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }.testTag("live-starting"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        LanternLoader(size = 44.dp)
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(if (state.isCancelling) R.string.studio_live_cancelling else R.string.studio_live_starting),
                color = f.colors.textPrimary.color,
                fontSize = 17.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight.SemiBold
            )
            if (!state.isCancelling) LiveDialogText(stringResource(R.string.studio_live_starting_note))
        }
    }
    LiveButton(
        stringResource(R.string.studio_live_cancel),
        actions.onCancelStart,
        Modifier.fillMaxWidth().testTag("live-cancel-start"),
        kind = LiveButtonKind.OUTLINE,
        enabled = !state.isCancelling
    )
}

// endregion

// region Messages over the page

@Composable
private fun LiveMessages(state: LiveSessionState, page: GoLivePage, actions: GoLiveActions) {
    when (state.step) {
        LiveStep.ON_AIR -> if (page.isEndAsked) EndQuestion(onStay = actions.onStayLive, onEnd = actions.onEnd)
        LiveStep.ENDING -> EndingMessage()
        LiveStep.STOPPED -> StoppedMessage(state.problem ?: LiveProblem.OTHER, actions)
        LiveStep.LEFT_OVER -> LiveDialog(stringResource(R.string.studio_live_left_over_title), "live-left-over", onDismiss = null) {
            LiveDialogText(stringResource(R.string.studio_live_left_over_text))
            state.problem?.let { LiveProblemText(stringResource(it.text())) }
            TwoButtons(
                first = {
                    LiveButton(stringResource(R.string.studio_live_go_on), actions.onGoLive, it.testTag("live-go-on"), minHeight = 48)
                },
                second = { EndButton(actions.onEnd, it) }
            )
        }
        else -> Unit
    }
}

/** "End this live stream?", the same for this device's camera and for an encoder. */
@Composable
internal fun EndQuestion(onStay: () -> Unit, onEnd: () -> Unit) {
    BackHandler(onBack = onStay)
    LiveDialog(stringResource(R.string.studio_live_end_title), "live-end-question", onDismiss = onStay) {
        LiveDialogText(stringResource(R.string.studio_live_end_text))
        TwoButtons(
            first = {
                LiveButton(
                    stringResource(R.string.studio_live_stay),
                    onStay,
                    it.testTag("live-stay"),
                    LiveButtonKind.OUTLINE,
                    minHeight = 48
                )
            },
            second = { EndButton(onEnd, it) }
        )
    }
}

@Composable
internal fun EndingMessage() =
    LiveDialog(stringResource(R.string.studio_live_ending), "live-ending", onDismiss = null) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            LanternLoader(size = 44.dp)
            LiveDialogText(stringResource(R.string.studio_live_ending_note))
        }
    }

@Composable
private fun StoppedMessage(problem: LiveProblem, actions: GoLiveActions) {
    val isEndUnsure = problem == LiveProblem.END_NOT_CONFIRMED
    val title = if (isEndUnsure) R.string.studio_live_unconfirmed_title else R.string.studio_live_stopped_title
    LiveDialog(stringResource(title), "live-stopped", onDismiss = null) {
        LiveDialogText(stringResource(problem.text()))
        val canGoOn = when (problem) {
            LiveProblem.END_NOT_CONFIRMED, LiveProblem.REMOVED, LiveProblem.CHANNEL_SUSPENDED, LiveProblem.NOT_FROM_THIS_DEVICE -> false
            else -> true
        }
        if (canGoOn) {
            LiveButton(stringResource(R.string.studio_live_go_again), actions.onGoLive, Modifier.fillMaxWidth().testTag("live-go-again"))
        }
        EndButton(actions.onEnd, Modifier.fillMaxWidth())
        LiveButton(
            stringResource(R.string.studio_live_close),
            actions.onClose,
            Modifier.fillMaxWidth().testTag("live-stopped-close"),
            LiveButtonKind.OUTLINE,
            minHeight = 48
        )
    }
}

@Composable
private fun EndButton(onEnd: () -> Unit, modifier: Modifier) =
    LiveButton(stringResource(R.string.studio_live_end), onEnd, modifier.testTag("live-end-confirm"), LiveButtonKind.RED, minHeight = 48)

/** Next to each other, or under each other when the letters are large. */
@Composable
private fun TwoButtons(first: @Composable (Modifier) -> Unit, second: @Composable (Modifier) -> Unit) {
    if (LocalDensity.current.fontScale > SIDE_BY_SIDE_FONT) {
        first(Modifier.fillMaxWidth())
        second(Modifier.fillMaxWidth())
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            first(Modifier.weight(1f))
            second(Modifier.weight(1f))
        }
    }
}

// endregion

/** The picture itself is missing: the message stands where it would be, and Go live waits. */
internal val LiveProblem.isAboutCamera: Boolean
    get() = isAboutPermission || this == LiveProblem.NO_CAMERA || this == LiveProblem.NO_MICROPHONE || this == LiveProblem.CAMERA_FAILED

private val STACKED_FROM = 600.dp
private val SMALL_HEIGHT = 480.dp
private const val PICTURE_RATIO = 16f / 9f
private const val BUBBLE_WIDTH = 0.88f
private const val SHEET_HEIGHT = 0.72f

/** Leaves room for what is wrong with the camera, and its button. */
private const val SHEET_HEIGHT_NO_PICTURE = 0.54f
private const val CHAT_HEIGHT = 0.55f
private const val SIDE_BY_SIDE_FONT = 1.3f
