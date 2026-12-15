package net.alummahnow.feature.playlistsuggest

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.alummahnow.core.bridge.playlistsuggest.SuggestedVideo
import net.alummahnow.core.bridge.playlistsuggest.SuggestedVideoReason
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FanousCard
import net.alummahnow.design.components.FanousMaterialKind
import net.alummahnow.design.components.FullScreenLoading
import net.alummahnow.design.components.fanousMaterial
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.joinMeta
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

interface VideoPickerActions {
    fun toggle(videoId: String)
    fun add()
    fun retry()
    fun loadMore()
}

private fun VideoPickerViewModel.asActions() = object : VideoPickerActions {
    private val vm = this@asActions
    override fun toggle(videoId: String) = vm.toggle(videoId)
    override fun add() = vm.add()
    override fun retry() = vm.retry()
    override fun loadMore() = vm.loadMore()
}

/** Choose videos for a playlist. [onDone] returns to Playlists, with a notice when videos were added. */
@Composable
fun VideoPickerRoute(viewModel: VideoPickerViewModel, onDone: (addedTo: String?) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.added) { if (state.added) onDone(state.playlistTitle) }
    VideoPickerScreen(state, viewModel.asActions(), onCancel = { onDone(null) })
}

@Composable
fun VideoPickerScreen(state: VideoPickerUiState, actions: VideoPickerActions, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val f = LocalFanous.current
    Surface(modifier.fillMaxSize().testTag("video-picker-screen"), color = MaterialTheme.colorScheme.background) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val wide = maxWidth >= 600.dp
            Column(Modifier.fillMaxSize().widthIn(max = 1_000.dp)) {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth().testTag("picker-list"),
                    contentPadding = PaddingValues(FanousTokens.Spacing.lg),
                    verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
                ) {
                    item(key = "header") { PickerHeader(state.playlistTitle, onCancel) }
                    when {
                        state.loading -> item(key = "loading") {
                            Box(Modifier.fillMaxWidth().heightIn(min = 240.dp)) { FullScreenLoading() }
                        }
                        state.loadError != null -> item(key = "error") {
                            FanousCard(
                                modifier = Modifier.fillMaxWidth().testTag("picker-load-error"),
                                actions = {
                                    FanousButton(
                                        stringResource(R.string.pls_try_again),
                                        actions::retry,
                                        kind = FanousButtonKind.Primary,
                                        wrap = true
                                    )
                                }
                            ) {
                                Text(
                                    stringResource(state.loadError),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = f.colors.textPrimary.color
                                )
                            }
                        }
                        else -> {
                            if (state.suggested.isNotEmpty()) {
                                item(key = "suggested") { SuggestedList(state, actions, wide) }
                            }
                            item(key = "yours") {
                                Text(
                                    stringResource(R.string.pls_picker_your_videos),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = f.colors.textPrimary.color,
                                    modifier = Modifier.padding(top = FanousTokens.Spacing.sm).semantics { heading() }
                                )
                            }
                            if (state.videos.isEmpty()) {
                                item(key = "empty") {
                                    Text(
                                        stringResource(R.string.pls_picker_empty),
                                        color = f.colors.textSecondary.color,
                                        modifier = Modifier.testTag("picker-empty")
                                    )
                                }
                            }
                            val columns = if (wide) 2 else 1
                            items(state.videos.chunked(columns), key = { row -> row.joinToString("|") { it.id } }) { row ->
                                Row(
                                    Modifier.height(IntrinsicSize.Min),
                                    horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
                                ) {
                                    row.forEach { m ->
                                        val inPlaylist = m.id in state.existing
                                        MemberCheckRow(
                                            member = m,
                                            checked = inPlaylist || m.id in state.picked,
                                            onToggle = { actions.toggle(m.id) },
                                            overline = null,
                                            enabled = !inPlaylist && !state.adding,
                                            trailingNote = if (inPlaylist) stringResource(R.string.pls_picker_in_this_playlist) else null,
                                            thumbWidth = 96.dp,
                                            tag = "picker-video-${m.id}",
                                            modifier = Modifier.weight(1f).fillMaxHeight()
                                        )
                                    }
                                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                            if (state.cursor != null) {
                                item(key = "more") {
                                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                        FanousButton(
                                            stringResource(R.string.pls_load_more),
                                            actions::loadMore,
                                            enabled = !state.loadingMore
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                PickerFooter(state, actions, onCancel)
            }
        }
    }
}

@Composable
private fun PickerHeader(playlistTitle: String, onCancel: () -> Unit) {
    val f = LocalFanous.current
    Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)) {
        Row(
            Modifier.heightIn(
                min = 44.dp
            ).clickable(role = Role.Button, onClick = onCancel).padding(end = FanousTokens.Spacing.sm).testTag("picker-back"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = f.colors.textSecondary.color)
            Text(
                stringResource(R.string.pls_back_to_playlists),
                style = MaterialTheme.typography.bodyMedium,
                color = f.colors.textSecondary.color
            )
        }
        Text(
            stringResource(R.string.pls_picker_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = f.colors.textPrimary.color,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            isolate(playlistTitle),
            style = MaterialTheme.typography.titleMedium,
            color = f.colors.textSecondary.color,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("picker-playlist-title")
        )
        Text(stringResource(R.string.pls_picker_order_help), style = MaterialTheme.typography.bodySmall, color = f.colors.textMuted.color)
    }
}

@Composable
private fun SuggestedList(state: VideoPickerUiState, actions: VideoPickerActions, wide: Boolean) {
    val f = LocalFanous.current
    Column(
        Modifier
            .fillMaxWidth()
            .fanousMaterial(FanousMaterialKind.Raised, RoundedCornerShape(FanousTokens.Radius.lg))
            .padding(FanousTokens.Spacing.md)
            .testTag("picker-suggested"),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
            Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = f.colors.primary.color, modifier = Modifier.padding(2.dp))
            Text(
                stringResource(R.string.pls_picker_suggested),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = f.colors.textPrimary.color,
                modifier = Modifier.semantics { heading() }
            )
        }
        Text(stringResource(R.string.pls_picker_help), style = MaterialTheme.typography.bodySmall, color = f.colors.textSecondary.color)
        val columns = if (wide) 2 else 1
        state.suggested.chunked(columns).forEach { row ->
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
                row.forEach { s ->
                    MemberCheckRow(
                        member = s.member,
                        checked = s.member.id in state.picked,
                        onToggle = { actions.toggle(s.member.id) },
                        overline = suggestedOverline(s),
                        enabled = !state.adding,
                        thumbWidth = 96.dp,
                        tag = "picker-suggested-${s.member.id}",
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** "Next in series · No. 5" / «التالي في السلسلة، رقم ٥». */
@Composable
private fun suggestedOverline(s: SuggestedVideo): String = joinMeta(
    stringResource(
        when (s.reason) {
            SuggestedVideoReason.NEXT_IN_SERIES -> R.string.pls_reason_next
            SuggestedVideoReason.MISSING_IN_SERIES -> R.string.pls_reason_missing
            else -> R.string.pls_reason_related
        }
    ),
    (s.number ?: s.member.number)?.let { aunString(R.string.pls_number, it) }
)

@Composable
private fun PickerFooter(state: VideoPickerUiState, actions: VideoPickerActions, onCancel: () -> Unit) {
    val f = LocalFanous.current
    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider(color = f.colors.divider.color)
        state.addError?.let {
            Text(
                stringResource(it),
                color = f.colors.errorText.color,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.xs)
                    .semantics { liveRegion = LiveRegionMode.Assertive }
                    .testTag("picker-add-error")
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
        ) {
            Spacer(Modifier.weight(1f))
            FanousButton(
                stringResource(R.string.pls_picker_cancel),
                onCancel,
                kind = FanousButtonKind.Ghost,
                enabled = !state.adding,
                modifier = Modifier.testTag("picker-cancel")
            )
            val count = state.picked.size
            FanousButton(
                text = aunPlural(R.plurals.pls_picker_add, count, count),
                onClick = actions::add,
                kind = FanousButtonKind.Primary,
                enabled = count > 0 && !state.adding,
                wrap = true,
                modifier = Modifier.testTag("picker-add")
            )
        }
    }
}
