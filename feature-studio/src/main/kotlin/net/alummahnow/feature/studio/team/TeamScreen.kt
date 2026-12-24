package net.alummahnow.feature.studio.team

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.alummahnow.core.bridge.studio.ChannelRole
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.TeamActivity
import net.alummahnow.core.bridge.studio.TeamInvite
import net.alummahnow.core.bridge.studio.TeamMember
import net.alummahnow.core.bridge.studio.TeamPerson
import net.alummahnow.core.bridge.studio.canLeave
import net.alummahnow.core.bridge.studio.canManage
import net.alummahnow.core.bridge.studio.grantableRoles
import net.alummahnow.design.components.ChannelAvatar
import net.alummahnow.design.components.ConfirmDialog
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FanousTabRow
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.joinMeta
import net.alummahnow.design.format.relativeTimeLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.feature.studio.R

class TeamActions(
    val onRetry: () -> Unit = {},
    val onRole: (TeamMember, ChannelRole) -> Unit = { _, _ -> },
    val onRemove: (TeamMember) -> Unit = {},
    val onCancel: (TeamInvite) -> Unit = {},
    val onLeave: () -> Unit = {},
    val onType: (String) -> Unit = {},
    val onPick: (TeamPerson) -> Unit = {},
    val onInviteRole: (ChannelRole) -> Unit = {},
    val onInvite: () -> Unit = {},
    val onActivity: (more: Boolean) -> Unit = {}
)

@Composable
fun TeamRoute(model: TeamViewModel, channel: StudioChannel, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val state by model.state.collectAsStateWithLifecycle()
    BackHandler(onBack = onBack)
    // A role this person may no longer give is not kept in the form.
    val roles = channel.grantableRoles
    LaunchedEffect(roles) { if (state.role !in roles) roles.firstOrNull()?.let(model::chooseRole) }
    val actions = remember(model) {
        TeamActions(
            onRetry = model::load,
            onRole = model::changeRole,
            onRemove = model::remove,
            onCancel = model::cancel,
            onLeave = model::leave,
            onType = model::type,
            onPick = model::pick,
            onInviteRole = model::chooseRole,
            onInvite = model::invite,
            onActivity = model::loadActivity
        )
    }
    TeamScreen(state, channel, actions, onBack, modifier)
}

private const val TAB_TEAM = 0
private const val TAB_ACTIVITY = 1

/**
 * Studio → Permissions for one channel: who helps run it and with which role, open invitations, and the activity log.
 * What the role may not do is not shown. Ownership moves only by a super admin.
 */
@Composable
fun TeamScreen(
    state: TeamUiState,
    channel: StudioChannel,
    actions: TeamActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    firstTab: Int = TAB_TEAM
) {
    var tab by rememberSaveable { mutableIntStateOf(firstTab) }
    var removing by remember { mutableStateOf<TeamMember?>(null) }
    var leaving by remember { mutableStateOf(false) }
    LaunchedEffect(tab) { if (tab == TAB_ACTIVITY) actions.onActivity(false) }
    TeamPage(stringResource(R.string.studio_team_permissions), onBack, modifier.testTag("team-page")) {
        SecondaryText(stringResource(R.string.studio_team_team_description))
        FanousTabRow(
            labels = listOf(stringResource(R.string.studio_team_tab_team), stringResource(R.string.studio_team_tab_activity)),
            selected = tab,
            onSelect = { tab = it },
            tag = { i -> if (i == TAB_ACTIVITY) "team-tab-activity" else "team-tab-team" }
        )
        if (tab == TAB_ACTIVITY) {
            Activity(state.activity, actions.onActivity)
        } else {
            People(state, channel, actions, onRemove = { removing = it })
            if (state.team?.invites?.isNotEmpty() == true) Pending(state, channel, actions.onCancel)
            if (channel.canLeave) Leave(state) { leaving = true }
            // Inviting is this page's one form: it ends the page, as on the web.
            if (state.team != null && channel.grantableRoles.isNotEmpty()) InviteForm(state, channel.grantableRoles, actions)
        }
    }
    removing?.let { member ->
        ConfirmDialog(
            title = stringResource(R.string.studio_team_remove),
            message = aunString(R.string.studio_team_remove_confirm, isolate(memberName(member))),
            confirmLabel = stringResource(R.string.studio_team_remove),
            onConfirm = {
                removing = null
                actions.onRemove(member)
            },
            onDismiss = { removing = null }
        )
    }
    if (leaving) {
        ConfirmDialog(
            title = stringResource(R.string.studio_team_leave),
            message = stringResource(R.string.studio_team_leave_confirm),
            confirmLabel = stringResource(R.string.studio_team_leave),
            onConfirm = {
                leaving = false
                actions.onLeave()
            },
            onDismiss = { leaving = false }
        )
    }
}

@Composable
private fun Notice(state: TeamUiState, place: TeamPlace, tag: String = "team-message") {
    state.messageAt(place)?.let { TeamNotice(teamText(it.text), it.isError, tag) }
}

@Composable
private fun People(state: TeamUiState, channel: StudioChannel, actions: TeamActions, onRemove: (TeamMember) -> Unit) {
    TeamCard(stringResource(R.string.studio_team_team), "team-people") {
        Notice(state, TeamPlace.People)
        val team = state.team
        when {
            team != null -> {
                team.members.forEachIndexed { index, member ->
                    if (index > 0) HorizontalDivider()
                    MemberRow(state, member, channel, actions, onRemove)
                }
                if (team.members.size == 1) SecondaryText(stringResource(R.string.studio_team_no_members), Modifier.testTag("team-empty"))
            }
            state.loadError != null -> TeamLoadFailure(stringResource(state.loadError), actions.onRetry)
            else -> TeamLoading(stringResource(R.string.studio_team_team_loading))
        }
    }
}

@Composable
private fun MemberRow(
    state: TeamUiState,
    member: TeamMember,
    channel: StudioChannel,
    actions: TeamActions,
    onRemove: (TeamMember) -> Unit
) {
    val name = memberName(member)
    val free = state.busy == null
    Column(Modifier.testTag("team-member-${member.userId}"), verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
        TeamRow(
            main = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
                ) {
                    ChannelAvatar(member.avatarUrl, member.displayName ?: name, Modifier.clearAndSetSemantics { })
                    Text(memberFullName(member), style = MaterialTheme.typography.titleSmall)
                }
            }
        ) {
            if (state.busy == TeamPlace.Member(member.userId)) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            if (!member.isYou && channel.canManage(member.role)) {
                RoleMenu(
                    label = aunString(R.string.studio_team_change_role, name),
                    roles = channel.grantableRoles,
                    role = member.role,
                    tag = "team-role-${member.userId}",
                    onChoose = { actions.onRole(member, it) },
                    enabled = free
                )
                val remove = stringResource(R.string.studio_team_remove)
                FanousButton(
                    remove,
                    { onRemove(member) },
                    Modifier.heightIn(min = 48.dp).semantics { contentDescription = "$remove, $name" }
                        .testTag("team-remove-${member.userId}"),
                    kind = FanousButtonKind.Destructive,
                    enabled = free
                )
            } else {
                RoleBadge(member.role)
            }
        }
        Notice(state, TeamPlace.Member(member.userId))
    }
}

@Composable
private fun Pending(state: TeamUiState, channel: StudioChannel, onCancel: (TeamInvite) -> Unit) {
    TeamCard(stringResource(R.string.studio_team_pending_title), "team-pending") {
        state.team?.invites.orEmpty().forEachIndexed { index, invite ->
            if (index > 0) HorizontalDivider()
            val name = inviteName(invite)
            Column(Modifier.testTag("team-invite-${invite.id}"), verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
                TeamRow(
                    main = {
                        Column(Modifier.semantics(mergeDescendants = true) { }) {
                            Text(isolate(name), style = MaterialTheme.typography.titleSmall)
                            SecondaryText(pendingText(invite), small = true)
                        }
                    }
                ) {
                    if (channel.canManage(invite.role)) {
                        val label = aunString(R.string.studio_team_cancel_invite_label, name)
                        FanousButton(
                            stringResource(R.string.studio_team_cancel_invite),
                            { onCancel(invite) },
                            Modifier.heightIn(min = 48.dp).semantics { contentDescription = label }.testTag("team-cancel-${invite.id}"),
                            enabled = state.busy == null
                        )
                    }
                }
                Notice(state, TeamPlace.Invitation(invite.id))
            }
        }
    }
}

@Composable
private fun Leave(state: TeamUiState, onLeave: () -> Unit) {
    FanousButton(
        stringResource(R.string.studio_team_leave),
        onLeave,
        Modifier.heightIn(min = 48.dp).testTag("team-leave"),
        kind = FanousButtonKind.Destructive,
        enabled = state.busy == null
    )
    Notice(state, TeamPlace.Leave)
}

/** Invite by @handle, with suggestions, or by an email typed in full. */
@Composable
private fun InviteForm(state: TeamUiState, roles: List<ChannelRole>, actions: TeamActions) {
    val focus = LocalFocusManager.current
    val answer = remember { BringIntoViewRequester() }
    val sending = state.busy == TeamPlace.Form
    val message = state.messageAt(TeamPlace.Form)
    LaunchedEffect(message) { if (message != null) answer.bringIntoView() }
    // The page keeps only the field above the keyboard, and the suggestions under it stayed hidden.
    val suggested = remember { BringIntoViewRequester() }
    LaunchedEffect(state.people) { if (state.people.isNotEmpty()) suggested.bringIntoView() }
    TeamCard(stringResource(R.string.studio_team_invite_title), "team-invite-form") {
        Column(
            Modifier.fillMaxWidth().bringIntoViewRequester(suggested),
            verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
        ) {
            OutlinedTextField(
                value = state.invitee,
                onValueChange = actions.onType,
                label = { Text(stringResource(R.string.studio_team_invite_label)) },
                placeholder = { Text(stringResource(R.string.studio_team_invite_placeholder)) },
                enabled = !sending,
                isError = message?.isError == true,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Done
                ),
                modifier = Modifier.fillMaxWidth().testTag("team-invitee")
            )
            state.people.forEach { person -> Suggestion(person) { actions.onPick(person) } }
        }
        Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)) {
            val label = stringResource(R.string.studio_team_role_label)
            SecondaryText(label, Modifier.clearAndSetSemantics { }, small = true)
            RoleMenu(label, roles, state.role, "team-invite-role", actions.onInviteRole, enabled = !sending)
        }
        SecondaryText(stringResource(teamRoleHelp(state.role)), Modifier.testTag("team-role-help"))
        state.team?.let { team ->
            SecondaryText(
                aunPlural(R.plurals.studio_team_limit, team.maxMembers, team.maxMembers),
                Modifier.testTag("team-limit"),
                small = true
            )
        }
        Column(
            Modifier.fillMaxWidth().bringIntoViewRequester(answer),
            verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
        ) {
            Notice(state, TeamPlace.Form, "team-invite-message")
            FanousButton(
                stringResource(if (sending) R.string.studio_team_inviting else R.string.studio_team_invite),
                {
                    focus.clearFocus()
                    actions.onInvite()
                },
                Modifier.align(Alignment.End).heightIn(min = 48.dp).testTag("team-invite-send"),
                kind = FanousButtonKind.Primary,
                enabled = state.canInvite
            )
        }
    }
}

@Composable
private fun Suggestion(person: TeamPerson, onPick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onPick).heightIn(min = 48.dp)
            .padding(horizontal = FanousTokens.Spacing.sm).testTag("team-suggestion-${person.handle}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
    ) {
        ChannelAvatar(person.avatarUrl, person.name, Modifier.clearAndSetSemantics { }, size = 32.dp)
        Column {
            Text(isolate(person.name), style = MaterialTheme.typography.titleSmall)
            SecondaryText(isolate("@${person.handle}"), small = true)
        }
    }
}

/** Who changed what on the channel, newest first. */
@Composable
private fun Activity(state: TeamActivityState, onLoad: (more: Boolean) -> Unit) {
    TeamCard(stringResource(R.string.studio_team_tab_activity), "team-activity") {
        val entries = state.entries.orEmpty()
        entries.forEachIndexed { index, entry ->
            if (index > 0) HorizontalDivider()
            ActivityRow(entry)
        }
        when {
            state.loading -> TeamLoading(stringResource(R.string.studio_team_activity_loading))
            state.failed ->
                TeamLoadFailure(stringResource(R.string.studio_team_errors_activity_load_failed)) {
                    onLoad(entries.isNotEmpty() && state.cursor != null)
                }
            state.cursor != null -> FanousButton(
                stringResource(R.string.studio_team_load_more),
                { onLoad(true) },
                Modifier.heightIn(min = 48.dp).testTag("team-activity-more")
            )
            state.entries?.isEmpty() == true ->
                SecondaryText(stringResource(R.string.studio_team_no_activity), Modifier.testTag("team-activity-empty"))
        }
    }
}

@Composable
private fun ActivityRow(entry: TeamActivity) {
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }.testTag("team-activity-${entry.id}")) {
        Text(activityText(entry), style = MaterialTheme.typography.bodyMedium)
        SecondaryText(joinMeta(relativeTimeLabel(entry.createdAt), viaText(entry.via)), small = true)
    }
}
