package net.alummahnow.feature.studio.channels

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Handshake
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.MailOutline
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.alummahnow.core.bridge.SupportLinks
import net.alummahnow.core.bridge.studio.StudioAccount
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.StudioShareLinks
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.components.ConfirmDialog
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.avatarInitial
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.isolate
import net.alummahnow.design.language.languageChoiceLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.SheetStatusBarFollowsHeader
import net.alummahnow.feature.account.R as AccountR
import net.alummahnow.feature.collaborations.R as CollaborationsR
import net.alummahnow.feature.studio.R

/** What the account sheet offers for the channel's team and the person's invitations; null or zero hides a row. */
class TeamRows(
    val onPermissions: (() -> Unit)? = null,
    val onLeave: (() -> Unit)? = null,
    val invitations: Int = 0,
    val onInvitations: () -> Unit = {},
    /** The channel's collaboration settings; null hides the row. */
    val onCollaborations: (() -> Unit)? = null
)

/** Accounts (switch, add, sign out) and the current channel (switch). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountSheet(
    accounts: List<StudioAccount>,
    activeUserId: String?,
    channel: StudioChannel?,
    onSwitchAccount: (String) -> Unit,
    onAddAccount: () -> Unit,
    onSignOut: (String) -> Unit,
    onSwitchChannel: () -> Unit,
    onDismiss: () -> Unit,
    onAddPasskey: (() -> Unit)? = null,
    onOpenUrl: ((String) -> Unit)? = null,
    webHost: String,
    /** Deletes the active account; null hides the row. */
    onDeleteAccount: (() -> Unit)? = null,
    /** Accounts whose deletion started and isn't finished. */
    deletionStarted: Set<String> = emptySet(),
    /** Opens "Home screen widgets"; null hides the row. */
    onWidgets: (() -> Unit)? = null,
    /** Opens "Theme and language"; null hides the row. */
    onThemeAndLanguage: (() -> Unit)? = null,
    telemetryEnabled: Boolean = false,
    onTelemetryChanged: ((Boolean) -> Unit)? = null,
    team: TeamRows = TeamRows()
) {
    var confirmSignOut by remember { mutableStateOf<StudioAccount?>(null) }
    val sheetState = rememberModalBottomSheetState()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("account-sheet"),
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer
    ) {
        SheetStatusBarFollowsHeader(sheetState)
        AccountSheetContent(
            accounts = accounts,
            activeUserId = activeUserId,
            channel = channel,
            onSwitchAccount = onSwitchAccount,
            onAddAccount = onAddAccount,
            onRequestSignOut = { confirmSignOut = it },
            onSwitchChannel = onSwitchChannel,
            onDismiss = onDismiss,
            onAddPasskey = onAddPasskey,
            onOpenUrl = onOpenUrl,
            webHost = webHost,
            onDeleteAccount = onDeleteAccount,
            deletionStarted = deletionStarted,
            onWidgets = onWidgets,
            onThemeAndLanguage = onThemeAndLanguage,
            telemetryEnabled = telemetryEnabled,
            onTelemetryChanged = onTelemetryChanged,
            team = team
        )
    }
    confirmSignOut?.let { a ->
        ConfirmDialog(
            title = aunString(R.string.studio_sign_out_title, isolate(a.label)),
            message = stringResource(R.string.studio_sign_out_body),
            confirmLabel = stringResource(R.string.studio_sign_out),
            onConfirm = {
                confirmSignOut = null
                onSignOut(a.userId)
            },
            onDismiss = { confirmSignOut = null }
        )
    }
}

@Composable
internal fun AccountSheetContent(
    accounts: List<StudioAccount>,
    activeUserId: String?,
    channel: StudioChannel?,
    onSwitchAccount: (String) -> Unit,
    onAddAccount: () -> Unit,
    onRequestSignOut: (StudioAccount) -> Unit,
    onSwitchChannel: () -> Unit,
    onDismiss: () -> Unit,
    onAddPasskey: (() -> Unit)? = null,
    onOpenUrl: ((String) -> Unit)? = null,
    webHost: String,
    /** Deletes the active account; null hides the row. */
    onDeleteAccount: (() -> Unit)? = null,
    /** Accounts whose deletion started and isn't finished. */
    deletionStarted: Set<String> = emptySet(),
    /** Opens "Home screen widgets"; null hides the row. */
    onWidgets: (() -> Unit)? = null,
    /** Opens "Theme and language"; null hides the row. */
    onThemeAndLanguage: (() -> Unit)? = null,
    telemetryEnabled: Boolean = false,
    onTelemetryChanged: ((Boolean) -> Unit)? = null,
    team: TeamRows = TeamRows()
) {
    val lang = currentLocale().language
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(bottom = FanousTokens.Spacing.lg)
    ) {
        if (channel != null) {
            SheetRow(
                icon = { ChannelAvatar(channel, 40) },
                title = channel.localizedName(lang),
                subtitle = stringResource(R.string.studio_channel_switch),
                modifier = Modifier.clickable(role = Role.Button, onClick = onSwitchChannel).testTag("switch-channel"),
                trailing = { Icon(Icons.Filled.SwapHoriz, contentDescription = null) }
            )
            // The channel's link, as the web's channel Share copies it, through the Android share sheet.
            val context = LocalContext.current
            val title = channel.localizedName(lang)
            SheetRow(
                icon = { Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(40.dp).padding(8.dp)) },
                title = stringResource(R.string.studio_channel_share),
                subtitle = null,
                modifier = Modifier.clickable(role = Role.Button) {
                    shareLink(context, title, StudioShareLinks.channel(channel, webHost, lang))
                }.testTag("share-channel")
            )
            team.onPermissions?.let { open ->
                SheetRow(
                    icon = { RowIcon(Icons.Filled.Group) },
                    title = stringResource(R.string.studio_team_permissions),
                    subtitle = null,
                    modifier = Modifier.clickable(role = Role.Button, onClick = open).testTag("channel-permissions")
                )
            }
            team.onCollaborations?.let { open ->
                SheetRow(
                    icon = { RowIcon(Icons.Filled.Handshake) },
                    title = stringResource(CollaborationsR.string.collab_tab),
                    subtitle = null,
                    modifier = Modifier.clickable(role = Role.Button, onClick = open).testTag("channel-collaborations")
                )
            }
            team.onLeave?.let { leave ->
                SheetRow(
                    icon = { RowIcon(Icons.AutoMirrored.Filled.ExitToApp) },
                    title = stringResource(R.string.studio_team_leave),
                    subtitle = null,
                    modifier = Modifier.clickable(role = Role.Button, onClick = leave).testTag("channel-leave")
                )
            }
            HorizontalDivider()
        }
        if (team.invitations > 0) {
            SheetRow(
                icon = { RowIcon(Icons.Filled.MailOutline) },
                title = aunString(R.string.studio_team_invitations_count, team.invitations),
                subtitle = null,
                modifier = Modifier.clickable(role = Role.Button, onClick = team.onInvitations).testTag("channel-invitations")
            )
            HorizontalDivider()
        }
        // Above the accounts, so it is in sight while the sheet is half open.
        if (onThemeAndLanguage != null) {
            SheetRow(
                icon = { Icon(Icons.Filled.Palette, contentDescription = null, modifier = Modifier.size(40.dp).padding(8.dp)) },
                title = stringResource(DesignR.string.aun_theme_and_language),
                subtitle = languageChoiceLabel(),
                modifier = Modifier.clickable(role = Role.Button, onClick = onThemeAndLanguage).testTag("theme-language")
            )
            HorizontalDivider()
        }
        Text(
            stringResource(R.string.studio_accounts),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(FanousTokens.Spacing.lg).semantics { heading() }
        )
        accounts.forEach { a ->
            val active = a.userId == activeUserId
            SheetRow(
                icon = { Initial(a.label) },
                title = a.label,
                subtitle = when {
                    a.userId in deletionStarted -> stringResource(AccountR.string.studio_delete_open_account)
                    a.needsReauth -> stringResource(R.string.studio_account_reauth)
                    active -> stringResource(R.string.studio_account_active)
                    else -> a.email.orEmpty()
                },
                modifier = Modifier
                    .semantics { selected = active }
                    .clickable(enabled = !active, role = Role.Button) { onSwitchAccount(a.userId) }
                    .testTag("account-${a.userId}"),
                trailing = {
                    IconButton(onClick = { onRequestSignOut(a) }, modifier = Modifier.testTag("sign-out-${a.userId}")) {
                        Icon(
                            Icons.AutoMirrored.Filled.Logout,
                            contentDescription = aunString(R.string.studio_sign_out_cd, isolate(a.label))
                        )
                    }
                }
            )
        }
        SheetRow(
            icon = { Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(40.dp).padding(8.dp)) },
            title = stringResource(R.string.studio_signin_add),
            subtitle = null,
            modifier = Modifier.clickable(role = Role.Button, onClick = onAddAccount).testTag("add-account")
        )
        if (onAddPasskey != null) {
            SheetRow(
                icon = { Icon(Icons.Filled.Key, contentDescription = null, modifier = Modifier.size(40.dp).padding(8.dp)) },
                title = stringResource(net.alummahnow.feature.passkey.R.string.passkey_add),
                subtitle = stringResource(net.alummahnow.feature.passkey.R.string.passkey_explainer),
                modifier = Modifier.clickable(role = Role.Button, onClick = onAddPasskey).testTag("add-passkey")
            )
        }
        if (onWidgets != null) {
            HorizontalDivider(Modifier.padding(vertical = FanousTokens.Spacing.xs))
            SheetRow(
                icon = { Icon(Icons.Filled.Widgets, contentDescription = null, modifier = Modifier.size(40.dp).padding(8.dp)) },
                title = stringResource(R.string.studio_widget_title),
                subtitle = stringResource(R.string.studio_widget_row),
                modifier = Modifier.clickable(role = Role.Button, onClick = onWidgets).testTag("studio-widgets")
            )
        }
        if (onTelemetryChanged != null) {
            HorizontalDivider(Modifier.padding(vertical = FanousTokens.Spacing.xs))
            SheetRow(
                icon = {
                    Icon(
                        Icons.Filled.BugReport,
                        contentDescription = null,
                        modifier = Modifier.size(40.dp).padding(8.dp)
                    )
                },
                title = stringResource(DesignR.string.aun_diagnostics_toggle),
                subtitle = stringResource(DesignR.string.aun_diagnostics_description),
                modifier = Modifier
                    .clickable(role = Role.Switch) { onTelemetryChanged(!telemetryEnabled) }
                    .testTag("studio-diagnostics"),
                trailing = { Switch(checked = telemetryEnabled, onCheckedChange = onTelemetryChanged) }
            )
        }
        if (onOpenUrl != null) {
            HorizontalDivider(Modifier.padding(vertical = FanousTokens.Spacing.xs))
            SheetRow(
                icon = {
                    Icon(
                        Icons.AutoMirrored.Filled.HelpOutline,
                        contentDescription = null,
                        modifier = Modifier.size(40.dp).padding(8.dp)
                    )
                },
                title = stringResource(R.string.studio_help),
                subtitle = null,
                modifier = Modifier.clickable(role = Role.Button) {
                    onDismiss()
                    onOpenUrl(SupportLinks.helpUrl(lang, webHost))
                }.testTag("studio-help")
            )
            SheetRow(
                icon = {
                    Icon(
                        Icons.Filled.MailOutline,
                        contentDescription = null,
                        modifier = Modifier.size(40.dp).padding(8.dp)
                    )
                },
                title = stringResource(R.string.studio_contact),
                subtitle = null,
                modifier = Modifier.clickable(role = Role.Button) {
                    onDismiss()
                    onOpenUrl(SupportLinks.contactUrl(lang, webHost))
                }.testTag("studio-contact")
            )
            SheetRow(
                icon = {
                    Icon(
                        Icons.Filled.PrivacyTip,
                        contentDescription = null,
                        modifier = Modifier.size(40.dp).padding(8.dp)
                    )
                },
                title = stringResource(R.string.studio_privacy_policy),
                subtitle = null,
                modifier = Modifier.clickable(role = Role.Button) {
                    onDismiss()
                    onOpenUrl(SupportLinks.privacyUrl(lang, webHost))
                }.testTag("studio-privacy")
            )
            SheetRow(
                icon = {
                    Icon(
                        Icons.Filled.Description,
                        contentDescription = null,
                        modifier = Modifier.size(40.dp).padding(8.dp)
                    )
                },
                title = stringResource(R.string.studio_terms_of_service),
                subtitle = null,
                modifier = Modifier.clickable(role = Role.Button) {
                    onDismiss()
                    onOpenUrl(SupportLinks.termsUrl(lang, webHost))
                }.testTag("studio-terms")
            )
        }
        if (onDeleteAccount != null) {
            HorizontalDivider(Modifier.padding(vertical = FanousTokens.Spacing.xs))
            SheetRow(
                icon = {
                    Icon(
                        Icons.Filled.DeleteForever,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(40.dp).padding(8.dp)
                    )
                },
                title = stringResource(
                    if (activeUserId in deletionStarted) AccountR.string.studio_delete_finish else AccountR.string.studio_delete_account
                ),
                titleColor = MaterialTheme.colorScheme.error,
                subtitle = null,
                modifier = Modifier.clickable(role = Role.Button, onClick = onDeleteAccount).testTag("studio-delete-account")
            )
        }
    }
}

@Composable
private fun RowIcon(icon: ImageVector) {
    Icon(icon, contentDescription = null, modifier = Modifier.size(40.dp).padding(8.dp))
}

@Composable
private fun SheetRow(
    icon: @Composable () -> Unit,
    title: String,
    subtitle: String?,
    modifier: Modifier = Modifier,
    titleColor: Color = Color.Unspecified,
    trailing: @Composable () -> Unit = {}
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
    ) {
        icon()
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrEmpty()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        trailing()
    }
}

@Composable
private fun Initial(label: String) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.tertiary),
        contentAlignment = Alignment.Center
    ) {
        Text(avatarInitial(label).ifEmpty { "?" }, color = MaterialTheme.colorScheme.onTertiary)
    }
}

/** Opens the Android share sheet for [url], with [title] as the subject (apps that use one, such as e-mail). */
internal fun shareLink(context: Context, title: String, url: String) {
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, url)
        .putExtra(Intent.EXTRA_SUBJECT, title)
    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
