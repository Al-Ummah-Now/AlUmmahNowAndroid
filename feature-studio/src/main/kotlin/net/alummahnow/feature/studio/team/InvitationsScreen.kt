package net.alummahnow.feature.studio.team

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.studio.ChannelInvitation
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.components.ChannelAvatar
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FanousCard
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.isolate
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.feature.studio.R

@Composable
fun InvitationsRoute(
    model: InvitationsViewModel,
    /** The channels this person can open now: a joined one is offered once it is among them. */
    channels: List<StudioChannel>,
    onOpenChannel: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by model.state.collectAsStateWithLifecycle()
    BackHandler(onBack = onBack)
    LaunchedEffect(model) { model.opened() }
    val actions = InvitationsActions(model::accept, model::decline, model::load, onOpenChannel)
    InvitationsScreen(state, channels.map { it.id }.toSet(), actions, onBack, modifier)
}

class InvitationsActions(
    val onAccept: (ChannelInvitation) -> Unit = {},
    val onDecline: (ChannelInvitation) -> Unit = {},
    val onRetry: () -> Unit = {},
    val onOpenChannel: (String) -> Unit = {}
)

/** The channels that invited this person, each with who sent it, the role and what it allows. */
@Composable
fun InvitationsScreen(
    state: InvitationsUiState,
    openable: Set<String>,
    actions: InvitationsActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val language = currentLocale().language
    TeamPage(stringResource(R.string.studio_team_invitations_title), onBack, modifier.testTag("invitations-page")) {
        SecondaryText(stringResource(R.string.studio_team_invitations_description))
        state.messageFor(null)?.let { message ->
            FanousCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)) {
                    val joined = message.joined
                    val text = if (joined == null) {
                        teamText(message.text)
                    } else {
                        aunString(message.text, isolate(joined.localizedName(language)), stringResource(teamRole(joined.role)))
                    }
                    TeamNotice(text, message.isError, "invitations-message")
                    if (joined != null && joined.id in openable) {
                        FanousButton(
                            stringResource(R.string.studio_team_open_channel),
                            { actions.onOpenChannel(joined.id) },
                            Modifier.heightIn(min = 48.dp).testTag("invitations-open")
                        )
                    }
                }
            }
        }
        if (state.failed) {
            FanousCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)) {
                    TeamLoadFailure(stringResource(R.string.studio_team_errors_invitations_load_failed), actions.onRetry)
                }
            }
        }
        val invitations = state.invitations
        when {
            invitations == null -> if (!state.failed) TeamLoading(stringResource(R.string.studio_team_invitations_loading))
            invitations.isEmpty() -> if (!state.failed) {
                FanousCard(Modifier.fillMaxWidth()) {
                    SecondaryText(stringResource(R.string.studio_team_no_invitations), Modifier.testTag("invitations-empty"))
                }
            }
            else -> invitations.forEach { InvitationCard(it, state, actions) }
        }
    }
}

@Composable
private fun InvitationCard(invitation: ChannelInvitation, state: InvitationsUiState, actions: InvitationsActions) {
    val name = invitation.channel.localizedName(currentLocale().language)
    val free = state.busy == null
    FanousCard(
        Modifier.fillMaxWidth().testTag("invitation-${invitation.id}"),
        actions = {
            val decline = stringResource(R.string.studio_team_decline)
            FanousButton(
                decline,
                { actions.onDecline(invitation) },
                Modifier.heightIn(min = 48.dp).semantics { contentDescription = "$decline, $name" }
                    .testTag("invitation-decline-${invitation.id}"),
                enabled = free
            )
            Spacer(Modifier.width(FanousTokens.Spacing.sm))
            val accept = stringResource(R.string.studio_team_accept)
            FanousButton(
                accept,
                { actions.onAccept(invitation) },
                Modifier.heightIn(min = 48.dp).semantics { contentDescription = "$accept, $name" }
                    .testTag("invitation-accept-${invitation.id}"),
                kind = FanousButtonKind.Primary,
                enabled = free
            )
        }
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)) {
            ChannelAvatar(invitation.channel.avatarUrl, name, Modifier.clearAndSetSemantics { }, size = 48.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)) {
                Text(isolate(name), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                invitation.channel.handle?.let { SecondaryText(isolate("@$it"), small = true) }
                val inviter = invitation.invitedByName?.let(::isolate) ?: stringResource(R.string.studio_team_someone)
                Text(
                    aunString(R.string.studio_team_invited_by, inviter, stringResource(teamRole(invitation.role))),
                    style = MaterialTheme.typography.bodyMedium
                )
                SecondaryText(stringResource(teamRoleHelp(invitation.role)))
                SecondaryText(expiresText(invitation.expiresAt), small = true)
                state.messageFor(invitation.id)?.let { TeamNotice(teamText(it.text), it.isError, "invitations-message") }
            }
        }
    }
}

/** Leaving from the account sheet: most roles have no Permissions page to leave from. Stays open with what went wrong. */
@Composable
fun LeaveChannelDialog(channel: StudioChannel, onLeave: suspend () -> Boolean, onDismiss: () -> Unit) {
    var leaving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!leaving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(horizontal = 24.dp).widthIn(max = 420.dp).testTag("leave-dialog"),
        title = {
            Text(aunString(R.string.studio_team_leave_title, isolate(channel.localizedName(currentLocale().language))))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)) {
                Text(stringResource(R.string.studio_team_leave_body))
                if (failed) TeamNotice(stringResource(R.string.studio_team_leave_failed), isError = true, tag = "leave-error")
            }
        },
        dismissButton = {
            TextButton(onDismiss, Modifier.testTag("confirm-cancel"), enabled = !leaving) {
                Text(stringResource(DesignR.string.aun_cancel))
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    leaving = true
                    failed = false
                    scope.launch {
                        failed = !onLeave()
                        leaving = false
                        if (!failed) onDismiss()
                    }
                },
                enabled = !leaving,
                modifier = Modifier.testTag("confirm-ok"),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) { Text(stringResource(R.string.studio_team_leave_action)) }
        }
    )
}
