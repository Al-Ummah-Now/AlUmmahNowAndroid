package net.alummahnow.feature.studio.live

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import net.alummahnow.core.bridge.studio.LiveIngest
import net.alummahnow.core.bridge.studio.LiveStreamDraft
import net.alummahnow.design.components.ErrorState
import net.alummahnow.design.components.FanousMaterialKind
import net.alummahnow.design.components.FullScreenLoading
import net.alummahnow.design.components.fanousMaterial
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.feature.studio.R

@Composable
fun LiveEncoderRoute(viewModel: LiveEncoderViewModel, onClose: () -> Unit, onChannel: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleStartEffect(viewModel) {
        viewModel.setVisible(true)
        onStopOrDispose { viewModel.setVisible(false) }
    }
    var isEndAsked by rememberSaveable { mutableStateOf(false) }
    BackHandler(onBack = onClose)
    LiveEncoderScreen(
        state,
        isEndAsked,
        EncoderActions(
            onClose = onClose,
            onDraft = viewModel::updateDraft,
            onCreate = viewModel::create,
            onRetry = viewModel::retry,
            onGoLive = viewModel::goLive,
            onAskEnd = { isEndAsked = it },
            onEnd = {
                isEndAsked = false
                viewModel.end()
            },
            onChannel = onChannel
        )
    )
}

class EncoderActions(
    val onClose: () -> Unit = {},
    val onDraft: ((LiveStreamDraft) -> LiveStreamDraft) -> Unit = {},
    val onCreate: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onGoLive: () -> Unit = {},
    val onAskEnd: (Boolean) -> Unit = {},
    val onEnd: () -> Unit = {},
    val onChannel: () -> Unit = {}
)

/** Server, key and Go live for a stream another program sends. */
@Composable
fun LiveEncoderScreen(state: LiveEncoderState, isEndAsked: Boolean, actions: EncoderActions, modifier: Modifier = Modifier) {
    if (state.step == EncoderStep.ENDED) {
        LiveEndedScreen(
            LiveEndedState(
                title = state.draft.title,
                lengthSeconds = lengthSeconds(state.startedAtMs, state.endedAtMs),
                hasRecording = state.hasRecording,
                thumbnailUrl = state.thumbnailUrl,
                peakViewers = state.peakViewers
            ),
            onChannel = actions.onChannel,
            onDone = actions.onClose,
            modifier = modifier
        )
        return
    }
    val isCovered = isEndAsked && state.step == EncoderStep.ON_AIR
    Box(modifier.fillMaxSize().fanousMaterial(FanousMaterialKind.Page, RectangleShape).testTag("live-encoder")) {
        Column(
            Modifier
                .then(if (isCovered) Modifier.clearAndSetSemantics { } else Modifier)
                .align(Alignment.TopCenter)
                .widthIn(max = BODY_WIDTH)
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(16.dp)
        ) {
            EncoderHeader(actions.onClose)
            when (state.step) {
                EncoderStep.LOADING -> FullScreenLoading()
                EncoderStep.FAILED -> ErrorState(stringResource((state.problem ?: LiveProblem.OTHER).text()), actions.onRetry)
                else -> EncoderBody(state, actions)
            }
        }
        if (isCovered) EndQuestion(onStay = { actions.onAskEnd(false) }, onEnd = actions.onEnd)
    }
}

private fun lengthSeconds(startedAtMs: Long?, endedAtMs: Long?): Long =
    if (startedAtMs == null || endedAtMs == null) 0 else ((endedAtMs - startedAtMs) / MS_PER_SECOND).coerceAtLeast(0)

@Composable
private fun EncoderHeader(onClose: () -> Unit) {
    val f = LocalFanous.current
    Row(
        Modifier.fillMaxWidth().padding(bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        GlassIconButton(
            Icons.Outlined.Close,
            stringResource(R.string.studio_live_close),
            onClose,
            Modifier.testTag("encoder-close"),
            fill = f.colors.surfaceRaised.color,
            ink = f.colors.textPrimary.color
        )
        Text(
            stringResource(R.string.studio_create_encoder),
            Modifier.weight(1f).semantics { heading() },
            color = f.colors.textPrimary.color,
            fontSize = 19.sp,
            lineHeight = 28.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun ColumnScope.EncoderBody(state: LiveEncoderState, actions: EncoderActions) {
    Column(
        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (state.step == EncoderStep.SETUP) {
            EncoderCard {
                LiveDialogText(stringResource(R.string.studio_encoder_intro))
                LiveTitleField(state.draft, state.isTitleMissing, actions.onDraft)
                LiveDescriptionField(state.draft, actions.onDraft)
                LiveTagsField(state.draft, actions.onDraft)
                WhoCanWatch(state.draft, actions.onDraft)
                ChatSwitch(state.draft.allowChat) { isOn -> actions.onDraft { it.copy(allowChat = isOn) } }
                LiveNote(stringResource(R.string.studio_encoder_setup_note))
            }
        } else {
            state.ingest?.let { ServerAndKey(it, hasSteps = state.step == EncoderStep.READY || !state.hasPicture) }
            EncoderStatus(state)
        }
        state.problem?.let { LiveProblemText(stringResource(it.text())) }
    }
    Box(Modifier.widthIn(max = BODY_WIDTH).fillMaxWidth().padding(top = 14.dp)) {
        when (state.step) {
            EncoderStep.SETUP -> LiveButton(
                stringResource(R.string.studio_encoder_get),
                actions.onCreate,
                Modifier.fillMaxWidth().testTag("encoder-create"),
                enabled = !state.isWorking
            )
            EncoderStep.READY -> LiveButton(
                stringResource(R.string.studio_live_go),
                actions.onGoLive,
                Modifier.fillMaxWidth().testTag("encoder-go"),
                icon = Icons.Outlined.Sensors,
                enabled = !state.isWorking
            )
            else -> LiveButton(
                stringResource(R.string.studio_live_end),
                { actions.onAskEnd(true) },
                Modifier.fillMaxWidth().testTag("encoder-end"),
                LiveButtonKind.RED,
                enabled = !state.isWorking
            )
        }
    }
}

@Composable
private fun EncoderCard(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().fanousMaterial(FanousMaterialKind.Card, LiveCardShape).padding(horizontal = 18.dp, vertical = 18.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
    content = content
)

@Composable
private fun ServerAndKey(ingest: LiveIngest, hasSteps: Boolean) {
    val context = LocalContext.current
    var isKeyShown by remember { mutableStateOf(false) }
    EncoderCard {
        if (hasSteps) EncoderSteps(EncoderWay.of(ingest)) else LiveDialogText(stringResource(R.string.studio_encoder_intro))
        CopyRow(
            label = stringResource(R.string.studio_encoder_server),
            value = ingest.url,
            copyLabel = stringResource(R.string.studio_encoder_copy_server),
            tag = "encoder-server",
            onCopy = { context.copyLiveText(ingest.url, isSecret = false) }
        )
        val hidden = stringResource(R.string.studio_encoder_key_hidden)
        CopyRow(
            label = stringResource(R.string.studio_encoder_key),
            value = if (isKeyShown) ingest.streamKey.reveal() else KEY_DOTS,
            copyLabel = stringResource(R.string.studio_encoder_copy_key),
            tag = "encoder-key",
            onCopy = { context.copyLiveText(ingest.streamKey.reveal(), isSecret = true) },
            spoken = hidden.takeIf { !isKeyShown }
        ) {
            LiveButton(
                stringResource(if (isKeyShown) R.string.studio_encoder_hide else R.string.studio_encoder_show),
                { isKeyShown = !isKeyShown },
                Modifier.testTag("encoder-key-show"),
                LiveButtonKind.OUTLINE,
                minHeight = 48
            )
        }
        LiveNote(stringResource(R.string.studio_encoder_private))
    }
}

/** How the other encoder sends. OBS sends over RTMP with Start Streaming, and over HTTPS with Start Recording. */
internal enum class EncoderWay(@param:StringRes val setUp: Int, @param:StringRes val start: Int, @param:StringRes val next: Int) {
    RTMP(R.string.studio_encoder_step_rtmp, R.string.studio_encoder_step_rtmp_start, R.string.studio_encoder_next_rtmp),
    HTTPS(R.string.studio_encoder_step_https, R.string.studio_encoder_step_https_start, R.string.studio_encoder_next_https),
    OTHER(R.string.studio_encoder_step_other, R.string.studio_encoder_step_other_start, R.string.studio_encoder_next_other);

    companion object {
        fun of(ingest: LiveIngest) = when (ingest.transport) {
            in LiveIngest.RTMP -> RTMP
            LiveIngest.HTTPS_HLS -> HTTPS
            else -> OTHER
        }
    }
}

/** In the order they are done: the server takes the picture once Go live was pressed. */
@Composable
private fun EncoderSteps(way: EncoderWay) {
    val f = LocalFanous.current
    Column(Modifier.testTag("encoder-steps"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOfNotNull(
            way.setUp,
            R.string.studio_encoder_step_rtmp_keyframes.takeIf { way == EncoderWay.RTMP },
            R.string.studio_encoder_step_go,
            way.start
        ).forEachIndexed { index, step ->
            Row(Modifier.semantics(mergeDescendants = true) { }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    AunFormat.number(index + 1L, currentLocale()) + ".",
                    color = f.colors.textPrimary.color,
                    fontSize = 15.sp,
                    lineHeight = 24.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(stringResource(step), Modifier.weight(1f), color = f.colors.textPrimary.color, fontSize = 15.sp, lineHeight = 24.sp)
            }
        }
    }
}

/** A value to copy. It is always read from left to right; long ones take more lines. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CopyRow(
    label: String,
    value: String,
    copyLabel: String,
    tag: String,
    onCopy: () -> Boolean,
    spoken: String? = null,
    extra: @Composable () -> Unit = {}
) {
    val f = LocalFanous.current
    var copies by remember { mutableIntStateOf(0) }
    var isCopied by remember { mutableStateOf(false) }
    LaunchedEffect(copies) {
        if (copies > 0) {
            delay(COPIED_MS)
            copies = 0
        }
    }
    val word = stringResource(
        when {
            copies == 0 -> R.string.studio_encoder_copy
            isCopied -> R.string.studio_encoder_copied
            else -> R.string.studio_encoder_copy_failed
        }
    )
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LiveLabel(label, Modifier.clearAndSetSemantics { })
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                Modifier.weight(1f).widthIn(min = 160.dp).liveField().padding(horizontal = 12.dp, vertical = 12.dp).testTag(tag),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    value,
                    Modifier.fillMaxWidth().semantics {
                        contentDescription = label
                        stateDescription = spoken ?: value
                    },
                    style = TextStyle(
                        color = f.colors.textPrimary.color,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        textDirection = TextDirection.Ltr,
                        textAlign = TextAlign.Left
                    )
                )
            }
            extra()
            LiveButton(
                word,
                {
                    isCopied = onCopy()
                    copies++
                },
                Modifier.semantics {
                    contentDescription = copyLabel
                    if (copies > 0) {
                        stateDescription = word
                        liveRegion = LiveRegionMode.Polite
                    }
                }.testTag("$tag-copy"),
                LiveButtonKind.OUTLINE,
                minHeight = 48
            )
        }
    }
}

/**
 * Whether the text is on the clipboard now: a work profile can refuse it. The key is marked as sensitive, so Android does
 * not show it in its "Copied" preview.
 */
internal fun Context.copyLiveText(text: String, isSecret: Boolean): Boolean {
    val clip = ClipData.newPlainText("", text)
    if (isSecret) {
        val flag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ClipDescription.EXTRA_IS_SENSITIVE else SENSITIVE_BEFORE_13
        clip.description.extras = PersistableBundle().apply { putBoolean(flag, true) }
    }
    val clipboard = getSystemService(ClipboardManager::class.java) ?: return false
    return runCatching { clipboard.setPrimaryClip(clip) }.isSuccess
}

@Composable
private fun EncoderStatus(state: LiveEncoderState) {
    val f = LocalFanous.current
    val isOnAir = state.step == EncoderStep.ON_AIR
    val (title, note) = when {
        isOnAir && state.isReceiving -> R.string.studio_encoder_on_air to R.string.studio_encoder_on_air_note
        isOnAir && !state.hasPicture ->
            R.string.studio_encoder_waiting to (state.ingest?.let { EncoderWay.of(it) } ?: EncoderWay.OTHER).next
        isOnAir -> R.string.studio_encoder_lost to R.string.studio_encoder_lost_note
        state.isReceiving -> R.string.studio_encoder_receiving to R.string.studio_encoder_receiving_note
        else -> R.string.studio_encoder_waiting to R.string.studio_encoder_waiting_note
    }
    EncoderCard {
        Row(
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }.testTag("encoder-status"),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            LiveIconBox(Icons.Outlined.DesktopWindows, isFilled = state.isReceiving)
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(title),
                    color = f.colors.textPrimary.color,
                    fontSize = 16.sp,
                    lineHeight = 24.sp,
                    fontWeight = FontWeight.SemiBold
                )
                LiveDialogText(stringResource(note))
            }
        }
        if (isOnAir && state.hasPicture) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OnAirPill(state.startedAtMs)
                state.viewers?.let { ViewersPill(it, Icons.Outlined.Visibility) }
            }
        }
    }
}

/** The square with an icon at the start of a row: gold for the main choice, a tint for the others. */
@Composable
internal fun LiveIconBox(icon: ImageVector, isFilled: Boolean) {
    val f = LocalFanous.current
    Box(
        Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (isFilled) f.colors.primary.color else f.colors.primary.color.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = (
                if (isFilled) {
                    f.colors.onPrimary
                } else if (f.dark) {
                    f.colors.primary
                } else {
                    f.colors.link
                }
                ).color,
            modifier = Modifier.size(24.dp)
        )
    }
}

private val BODY_WIDTH = 700.dp
private const val KEY_DOTS = "••••••••••••••••"
private const val COPIED_MS = 2_000L
private const val MS_PER_SECOND = 1_000L
private const val SENSITIVE_BEFORE_13 = "android.content.extra.IS_SENSITIVE"
