package net.alummahnow.feature.studio.create

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.alummahnow.core.bridge.studio.LiveStreamStatus
import net.alummahnow.core.bridge.studio.StudioLiveStream
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousMaterialKind
import net.alummahnow.design.components.LanternLoader
import net.alummahnow.design.components.VideoPoster
import net.alummahnow.design.components.fanousMaterial
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.joinMeta
import net.alummahnow.design.format.shortDateLabel
import net.alummahnow.design.format.shortDateTimeLabel
import net.alummahnow.design.format.viewsLabel
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.feature.studio.R
import net.alummahnow.feature.studio.live.LiveCardShape
import net.alummahnow.feature.studio.live.LiveIconBox

/** What the Create page opens. */
class CreateActions(
    /** Null: this person has no uploads here, so the choice is not there. */
    val onUpload: (() -> Unit)? = null,
    val onGoLive: () -> Unit = {},
    val onEncoder: () -> Unit = {},
    val onRetryStreams: () -> Unit = {},
    /** A stream that has not started, with this device's camera. */
    val onGoLiveWith: (StudioLiveStream) -> Unit = {},
    /** One that has not started or is on, with an encoder. */
    val onOpenEncoder: (StudioLiveStream) -> Unit = {},
    /** One that is on. */
    val onOpenLive: (StudioLiveStream) -> Unit = {},
    /** The stream whose choices open by themselves, for a notification about it; [onChoosing] once they did. */
    val choosing: String? = null,
    val onChoosing: () -> Unit = {},
    /** One that is over, on the website. */
    val onWatch: (StudioLiveStream) -> Unit = {}
)

/** Studio › Create: upload, go live from this device or from an encoder, and the channel's live streams. */
@Composable
fun CreateScreen(streams: LiveStreamsState, actions: CreateActions, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 14.dp).testTag("create"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        actions.onUpload?.let {
            Choice(
                Icons.Outlined.FileUpload,
                stringResource(R.string.studio_create_upload),
                stringResource(R.string.studio_create_upload_hint),
                "create-upload",
                it
            )
        }
        Choice(
            Icons.Outlined.Sensors,
            stringResource(R.string.studio_create_live),
            stringResource(R.string.studio_create_live_hint),
            "create-live",
            actions.onGoLive,
            isMain = true
        )
        Choice(
            Icons.Outlined.DesktopWindows,
            stringResource(R.string.studio_create_encoder),
            stringResource(R.string.studio_create_encoder_hint),
            "create-encoder",
            actions.onEncoder
        )
        LiveStreams(streams, actions)
    }
}

@Composable
private fun Choice(icon: ImageVector, title: String, hint: String, tag: String, onClick: () -> Unit, isMain: Boolean = false) {
    val f = LocalFanous.current
    Row(
        Modifier
            .widthIn(max = PAGE_WIDTH)
            .fillMaxWidth()
            .fanousMaterial(FanousMaterialKind.Card, LiveCardShape)
            .clip(LiveCardShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(16.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        LiveIconBox(icon, isFilled = isMain)
        Column(Modifier.weight(1f)) {
            Text(title, color = f.colors.textPrimary.color, fontSize = 17.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold)
            Text(hint, color = f.colors.textSecondary.color, fontSize = 14.sp, lineHeight = 21.sp)
        }
    }
}

@Composable
private fun LiveStreams(streams: LiveStreamsState, actions: CreateActions) {
    val f = LocalFanous.current
    Column(
        Modifier
            .widthIn(max = PAGE_WIDTH)
            .fillMaxWidth()
            .fanousMaterial(FanousMaterialKind.Card, LiveCardShape)
            .padding(vertical = 14.dp)
            .testTag("live-streams")
    ) {
        Text(
            stringResource(R.string.studio_live_streams),
            Modifier.padding(horizontal = 18.dp, vertical = 4.dp).semantics { heading() },
            color = f.colors.textPrimary.color,
            fontSize = 17.sp,
            lineHeight = 25.sp,
            fontWeight = FontWeight.SemiBold
        )
        when (streams) {
            LiveStreamsState.Loading -> Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                LanternLoader(size = 44.dp)
            }
            LiveStreamsState.Failed -> Column(
                Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(stringResource(R.string.studio_live_streams_failed), color = f.colors.textSecondary.color, fontSize = 14.sp)
                FanousButton(stringResource(R.string.studio_live_retry), actions.onRetryStreams, Modifier.testTag("live-streams-retry"))
            }
            is LiveStreamsState.Content -> if (streams.streams.isEmpty()) {
                Text(
                    stringResource(R.string.studio_live_streams_empty),
                    Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                    color = f.colors.textSecondary.color,
                    fontSize = 14.sp,
                    lineHeight = 21.sp
                )
            } else {
                streams.streams.forEach { LiveStreamRow(it, actions) }
            }
        }
    }
}

@Composable
private fun LiveStreamRow(stream: StudioLiveStream, actions: CreateActions) {
    val f = LocalFanous.current
    var isChoosing by remember { mutableStateOf(false) }
    LaunchedEffect(actions.choosing) {
        if (actions.choosing != stream.id) return@LaunchedEffect
        isChoosing = stream.status == LiveStreamStatus.SCHEDULED
        actions.onChoosing()
    }
    val onClick: (() -> Unit)? = when (stream.status) {
        LiveStreamStatus.SCHEDULED -> ({ isChoosing = true })
        LiveStreamStatus.LIVE -> ({ actions.onOpenLive(stream) })
        LiveStreamStatus.ENDED -> ({ actions.onWatch(stream) })
        LiveStreamStatus.CANCELLED -> null
    }
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
                .heightIn(min = 48.dp)
                .padding(horizontal = 18.dp, vertical = 11.dp)
                .semantics(mergeDescendants = true) { }
                .testTag("live-stream-${stream.id}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                Modifier.size(86.dp, 50.dp).clip(RoundedCornerShape(10.dp)).background(f.colors.primary.color.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Outlined.Sensors,
                    contentDescription = null,
                    tint = (if (f.dark) f.colors.primary else f.colors.link).color,
                    modifier = Modifier.size(22.dp)
                )
                VideoPoster(stream.thumbnailUrl, Modifier.fillMaxSize())
            }
            Column(Modifier.weight(1f)) {
                Text(
                    stream.title,
                    color = f.colors.textPrimary.color,
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    stream.statusLine(),
                    color = (if (stream.status == LiveStreamStatus.LIVE) f.colors.errorText else f.colors.textSecondary).color,
                    fontSize = 13.sp,
                    lineHeight = 20.sp
                )
            }
        }
        DropdownMenu(expanded = isChoosing, onDismissRequest = { isChoosing = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.studio_create_live_hint)) },
                leadingIcon = { Icon(Icons.Outlined.Sensors, contentDescription = null) },
                onClick = {
                    isChoosing = false
                    actions.onGoLiveWith(stream)
                },
                modifier = Modifier.testTag("live-stream-device")
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.studio_create_encoder)) },
                leadingIcon = { Icon(Icons.Outlined.DesktopWindows, contentDescription = null) },
                onClick = {
                    isChoosing = false
                    actions.onOpenEncoder(stream)
                },
                modifier = Modifier.testTag("live-stream-encoder")
            )
        }
    }
}

/** "Starts Dec 25, 1:00 PM", "Ended Dec 18 · 1.2K views", and Private when only the creator can watch it. */
@Composable
private fun StudioLiveStream.statusLine(): String {
    val status = when (status) {
        LiveStreamStatus.SCHEDULED -> shortDateTimeLabel(scheduledStartAt)?.let { aunString(R.string.studio_live_starts, it) }
            ?: stringResource(R.string.studio_live_status_scheduled)
        LiveStreamStatus.LIVE -> stringResource(R.string.studio_live_status_live)
        LiveStreamStatus.ENDED -> shortDateLabel(endedAt)?.let { aunString(R.string.studio_live_ended_on, it) }
            ?: stringResource(R.string.studio_live_status_ended)
        LiveStreamStatus.CANCELLED -> stringResource(R.string.studio_live_status_cancelled)
    }
    val views = if (this.status == LiveStreamStatus.ENDED) viewsLabel(views) else null
    return joinMeta(status, views, if (isPrivate) stringResource(R.string.studio_live_private) else null)
}

private val PAGE_WIDTH = 700.dp
