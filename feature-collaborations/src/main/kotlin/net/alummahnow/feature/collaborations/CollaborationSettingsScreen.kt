package net.alummahnow.feature.collaborations

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.studio.CollaborationAudience
import net.alummahnow.core.bridge.studio.CollaborationChannel
import net.alummahnow.core.bridge.studio.CollaborationSettings
import net.alummahnow.core.bridge.studio.CollaborationSettingsEdit
import net.alummahnow.core.bridge.studio.CollaborationsRepository
import net.alummahnow.design.components.ChannelAvatar
import net.alummahnow.design.components.ConfirmDialog
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FanousCard
import net.alummahnow.design.components.FanousHeaderBar
import net.alummahnow.design.components.FanousHeaderButton
import net.alummahnow.design.components.FanousHeaderTitle
import net.alummahnow.design.components.FanousMaterialKind
import net.alummahnow.design.components.LanternLoader
import net.alummahnow.design.components.fanousMaterial
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

data class CollaborationSettingsUiState(
    /** As saved; null until the first read. */
    val saved: CollaborationSettings? = null,
    val hasFailed: Boolean = false,
    val whoCanInvite: CollaborationAudience = CollaborationAudience.ANYONE,
    val showInTabs: Boolean = true,
    /** Turned-away channels that may invite again once saved. */
    val allowed: Set<String> = emptySet(),
    val isSaving: Boolean = false,
    val isLoadingMore: Boolean = false,
    @param:StringRes val notice: Int? = null,
    val isError: Boolean = false
) {
    val edit: CollaborationSettingsEdit
        get() = CollaborationSettingsEdit(
            showInTabs = showInTabs.takeIf { it != saved?.showInTabs },
            whoCanInvite = whoCanInvite.takeIf { it != saved?.whoCanInvite },
            allowChannels = allowed.toList()
        )
    val isDirty: Boolean get() = saved != null && edit != CollaborationSettingsEdit()
}

/** A channel's collaboration settings; nothing is sent before Save. */
class CollaborationSettingsViewModel(private val repository: CollaborationsRepository, private val channelId: String) : ViewModel() {
    private val mutableState = MutableStateFlow(CollaborationSettingsUiState())
    val state: StateFlow<CollaborationSettingsUiState> = mutableState.asStateFlow()

    init {
        load()
    }

    fun load() {
        mutableState.update { it.copy(hasFailed = false) }
        viewModelScope.launch {
            attempt("collaboration settings") { repository.settings(channelId) }.fold(
                onSuccess = { take(it) },
                onFailure = { mutableState.update { it.copy(hasFailed = true) } }
            )
        }
    }

    fun loadMore() {
        val cursor = mutableState.value.saved?.refusedCursor ?: return
        if (mutableState.value.isLoadingMore) return
        mutableState.update { it.copy(isLoadingMore = true) }
        viewModelScope.launch {
            attempt("refused channels") { repository.settings(channelId, cursor) }.fold(
                onSuccess = { page ->
                    mutableState.update { now ->
                        val all = (now.saved?.refusedChannels.orEmpty() + page.refusedChannels).distinctBy(CollaborationChannel::id)
                        now.copy(
                            saved = now.saved?.copy(refusedChannels = all, refusedCursor = page.refusedCursor),
                            isLoadingMore = false
                        )
                    }
                },
                onFailure = { mutableState.update { it.copy(isLoadingMore = false, notice = R.string.collab_load_failed, isError = true) } }
            )
        }
    }

    fun setAudience(value: CollaborationAudience) = mutableState.update { it.copy(whoCanInvite = value, notice = null) }

    fun setShowInTabs(on: Boolean) = mutableState.update { it.copy(showInTabs = on, notice = null) }

    fun allow(channel: String) = mutableState.update { it.copy(allowed = it.allowed + channel, notice = null) }

    fun save() {
        val now = mutableState.value
        if (now.isSaving || !now.isDirty) return
        mutableState.update { it.copy(isSaving = true, notice = null) }
        viewModelScope.launch {
            attempt("save collaboration settings") { repository.saveSettings(channelId, now.edit) }.fold(
                onSuccess = { take(it, R.string.collab_saved) },
                onFailure = { mutableState.update { it.copy(isSaving = false, notice = R.string.collab_action_failed, isError = true) } }
            )
        }
    }

    private fun take(settings: CollaborationSettings, notice: Int? = null) {
        mutableState.value =
            CollaborationSettingsUiState(settings, whoCanInvite = settings.whoCanInvite, showInTabs = settings.showInTabs, notice = notice)
    }
}

class CollaborationSettingsActions(
    val onAudience: (CollaborationAudience) -> Unit,
    val onShowInTabs: (Boolean) -> Unit,
    val onAllow: (String) -> Unit,
    val onLoadMore: () -> Unit,
    val onSave: () -> Unit,
    val onRetry: () -> Unit
)

@Composable
fun CollaborationSettingsRoute(viewModel: CollaborationSettingsViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val actions = CollaborationSettingsActions(
        viewModel::setAudience,
        viewModel::setShowInTabs,
        viewModel::allow,
        viewModel::loadMore,
        viewModel::save,
        viewModel::load
    )
    CollaborationSettingsScreen(state, actions, onBack)
}

/** Who may invite the channel, where joined videos show, and the channels it turned away. */
@Composable
fun CollaborationSettingsScreen(
    state: CollaborationSettingsUiState,
    actions: CollaborationSettingsActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var asksToDiscard by remember { mutableStateOf(false) }
    val leave = { if (state.isDirty) asksToDiscard = true else onBack() }
    BackHandler(onBack = leave)
    Column(modifier.fillMaxSize().fanousMaterial(FanousMaterialKind.Page, RectangleShape)) {
        FanousHeaderBar {
            FanousHeaderButton(
                onClick = leave,
                contentDescription = stringResource(R.string.collab_back),
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                outlined = false,
                modifier = Modifier.testTag("collab-settings-back")
            )
            FanousHeaderTitle(stringResource(R.string.collab_tab), Modifier.weight(1f), large = true)
        }
        Box(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                Modifier.widthIn(max = 820.dp).fillMaxWidth().padding(FanousTokens.Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg)
            ) {
                val saved = state.saved
                when {
                    saved != null -> Settings(state, saved, actions)
                    state.hasFailed -> LoadFailure(actions.onRetry)
                    else -> LanternLoader(Modifier.align(Alignment.CenterHorizontally).padding(vertical = 48.dp))
                }
            }
        }
    }
    if (asksToDiscard) {
        ConfirmDialog(
            title = stringResource(R.string.collab_discard_title),
            message = stringResource(R.string.collab_discard_body),
            confirmLabel = stringResource(R.string.collab_discard),
            onConfirm = {
                asksToDiscard = false
                onBack()
            },
            onDismiss = { asksToDiscard = false }
        )
    }
}

@Composable
private fun Settings(state: CollaborationSettingsUiState, saved: CollaborationSettings, actions: CollaborationSettingsActions) {
    FanousCard(Modifier.fillMaxWidth()) {
        CardTitle(R.string.collab_who_can_invite)
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
            CollaborationAudience.entries.forEach { value ->
                Audience(value, isSelected = value == state.whoCanInvite, enabled = !state.isSaving) { actions.onAudience(value) }
            }
        }
    }
    FanousCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth()
                .toggleable(state.showInTabs, enabled = !state.isSaving, role = Role.Switch, onValueChange = actions.onShowInTabs)
                .testTag("collab-show-in-tabs"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg)
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.collab_show_in_tabs), style = MaterialTheme.typography.titleMedium)
                Help(stringResource(R.string.collab_show_in_tabs_help))
            }
            Switch(checked = state.showInTabs, onCheckedChange = null, enabled = !state.isSaving)
        }
    }
    FanousCard(Modifier.fillMaxWidth()) {
        CardTitle(R.string.collab_refused_channels)
        if (saved.refusedChannels.isEmpty()) Help(stringResource(R.string.collab_no_refused))
        saved.refusedChannels.forEach { channel ->
            TurnedAway(channel, isAllowed = channel.id in state.allowed, enabled = !state.isSaving) { actions.onAllow(channel.id) }
        }
        if (saved.refusedCursor != null) {
            FanousButton(stringResource(R.string.collab_load_more), actions.onLoadMore, enabled = !state.isLoadingMore)
        }
    }
    state.notice?.let { Notice(stringResource(it), state.isError) }
    FanousButton(
        stringResource(if (state.isSaving) R.string.collab_saving else R.string.collab_save),
        actions.onSave,
        Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("collab-settings-save"),
        kind = FanousButtonKind.Primary,
        enabled = state.isDirty && !state.isSaving
    )
}

@Composable
private fun CardTitle(@StringRes text: Int) = Text(
    stringResource(text),
    Modifier.padding(bottom = FanousTokens.Spacing.md).semantics { heading() },
    style = MaterialTheme.typography.titleMedium
)

@Composable
private fun Audience(value: CollaborationAudience, isSelected: Boolean, enabled: Boolean, onSelect: () -> Unit) {
    val (title, help) = when (value) {
        CollaborationAudience.ANYONE -> R.string.collab_anyone to R.string.collab_anyone_help
        CollaborationAudience.SUBSCRIBED -> R.string.collab_subscribed to R.string.collab_subscribed_help
        CollaborationAudience.NOBODY -> R.string.collab_nobody to R.string.collab_nobody_help
    }
    val colors = LocalFanous.current.colors
    val shape = MaterialTheme.shapes.medium
    Row(
        Modifier.fillMaxWidth().clip(shape)
            .border(if (isSelected) 2.dp else 1.dp, (if (isSelected) colors.primary else colors.outline).color, shape)
            .selectable(isSelected, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
            .padding(FanousTokens.Spacing.md).testTag("collab-audience-" + value.apiValue),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
    ) {
        RadioButton(selected = isSelected, onClick = null, enabled = enabled)
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
            Help(stringResource(help))
        }
    }
}

@Composable
private fun TurnedAway(channel: CollaborationChannel, isAllowed: Boolean, enabled: Boolean, onAllow: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).testTag("collab-refused-" + channel.id),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
    ) {
        ChannelAvatar(channel.avatarUrl, channel.label(currentLocale().language), size = 40.dp)
        ChannelNames(channel, Modifier.weight(1f))
        if (isAllowed) {
            Help(stringResource(R.string.collab_allowed))
        } else {
            FanousButton(stringResource(R.string.collab_allow_again), onAllow, enabled = enabled)
        }
    }
}
