package net.alummahnow.feature.studio.live

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.alummahnow.design.components.FanousMaterialKind
import net.alummahnow.design.components.NeverCutHeads
import net.alummahnow.design.components.VideoPoster
import net.alummahnow.design.components.fanousMaterial
import net.alummahnow.design.format.compactCount
import net.alummahnow.design.format.durationLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.design.theme.siteLantern
import net.alummahnow.feature.studio.R

/** The page after a stream, from this device's camera or from an encoder. */
data class LiveEndedState(
    val title: String,
    val lengthSeconds: Long,
    val endedHere: Boolean = true,
    val hasRecording: Boolean = false,
    val picture: ImageBitmap? = null,
    val thumbnailUrl: String? = null,
    /** Null when nobody counted: the number is left out. */
    val peakViewers: Long? = null,
    val chatMessages: Long? = null
)

@Composable
fun LiveEndedScreen(state: LiveEndedState, onChannel: () -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val f = LocalFanous.current
    Box(
        modifier.fillMaxSize().fanousMaterial(FanousMaterialKind.Page, RectangleShape).windowInsetsPadding(WindowInsets.safeDrawing)
            .testTag("live-ended"),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxSize().padding(horizontal = 18.dp, vertical = 20.dp)) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Text(
                    stringResource(R.string.studio_live_ended_title),
                    Modifier.semantics { heading() },
                    color = f.colors.textPrimary.color,
                    fontSize = 26.sp,
                    lineHeight = 38.sp,
                    fontWeight = FontWeight.Bold
                )
                RecordingCard(state)
                Numbers(state)
            }
            Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                LiveButton(stringResource(R.string.studio_live_see_channel), onChannel, Modifier.fillMaxWidth().testTag("live-see-channel"))
                LiveButton(
                    stringResource(R.string.studio_live_done),
                    onDone,
                    Modifier.fillMaxWidth().testTag("live-done"),
                    LiveButtonKind.OUTLINE
                )
            }
        }
    }
}

@Composable
private fun RecordingCard(state: LiveEndedState) {
    val f = LocalFanous.current
    Column(Modifier.fillMaxWidth().fanousMaterial(FanousMaterialKind.Card, LiveCardShape).padding(1.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(216.dp)
                .clip(RoundedCornerShape(topStart = FanousTokens.Radius.xl, topEnd = FanousTokens.Radius.xl))
                .background(FanousTokens.NightShallow),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Outlined.Sensors, contentDescription = null, tint = siteLantern, modifier = Modifier.size(48.dp))
            // The site's own picture once there is one, until then the last one of the preview
            if (state.picture != null && state.thumbnailUrl == null) {
                Image(state.picture, contentDescription = null, contentScale = NeverCutHeads, modifier = Modifier.fillMaxSize())
            }
            VideoPoster(state.thumbnailUrl, Modifier.fillMaxSize())
        }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(state.title, color = f.colors.textPrimary.color, fontSize = 17.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
            if (!state.endedHere) LiveDialogText(stringResource(R.string.studio_live_ended_elsewhere))
            Column(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                Text(
                    stringResource(
                        if (state.hasRecording) R.string.studio_live_recording_ready else R.string.studio_live_recording_preparing
                    ),
                    color = f.colors.link.color,
                    fontSize = 15.sp,
                    lineHeight = 24.sp,
                    fontWeight = FontWeight.SemiBold
                )
                LiveDialogText(
                    stringResource(
                        if (state.hasRecording) R.string.studio_live_recording_ready_note else R.string.studio_live_recording_note
                    )
                )
            }
        }
    }
}

@Composable
private fun Numbers(state: LiveEndedState) {
    Row(
        Modifier.fillMaxWidth().fanousMaterial(FanousMaterialKind.Card, LiveCardShape).padding(horizontal = 8.dp, vertical = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Number(durationLabel(state.lengthSeconds), stringResource(R.string.studio_live_stat_length))
        state.peakViewers?.let { Number(compactCount(it), stringResource(R.string.studio_live_stat_most)) }
        state.chatMessages?.let { Number(compactCount(it), stringResource(R.string.studio_live_stat_chat)) }
    }
}

@Composable
private fun RowScope.Number(value: String, label: String) {
    val f = LocalFanous.current
    Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            color = f.colors.textPrimary.color,
            fontSize = 22.sp,
            lineHeight = 32.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
        Text(label, color = f.colors.textSecondary.color, fontSize = 13.sp, lineHeight = 19.sp, textAlign = TextAlign.Center)
    }
}
