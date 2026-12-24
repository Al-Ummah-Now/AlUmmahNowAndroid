package net.alummahnow.admin.board

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mail
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import net.alummahnow.admin.R
import net.alummahnow.admin.push.PushState
import net.alummahnow.admin.ui.ConfirmSheet
import net.alummahnow.admin.ui.MinTarget
import net.alummahnow.core.bridge.admin.AdminAlert
import net.alummahnow.core.bridge.admin.AdminCheck
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.format.aunString
import net.alummahnow.design.theme.FanousTokens

/** The app's settings: the site's checks, the alerts, then the device's own (language, appearance, sign-out). */
@Composable
internal fun SettingsPage(state: BoardState, onDevice: () -> Unit) {
    LaunchedEffect(state) { state.decisions.loadChecks(ifOlderThan = LIST_FRESH_S) }
    CardGrid(Modifier.testTag("page-settings")) {
        item {
            BoardCard(
                stringResource(R.string.board_checks_title),
                Icons.AutoMirrored.Outlined.FactCheck,
                Modifier.testTag("settings-checks"),
                onClick = { state.show(BoardPage.Checks) }
            ) {
                // Without the state of each until that has been read.
                state.decisions.checks.value.orEmpty().forEach { FactLine(stringResource(it.kind.label), stringResource(it.state.label)) }
            }
        }
        item {
            BoardCard(
                stringResource(R.string.board_alerts_title),
                Icons.Outlined.NotificationsActive,
                Modifier.testTag("settings-alerts"),
                onClick = { state.show(BoardPage.Alerts) }
            ) { Text(stringResource(R.string.board_alerts_about), style = MaterialTheme.typography.bodyMedium, color = muted) }
        }
        item {
            BoardCard(
                stringResource(R.string.board_settings_look),
                Icons.Outlined.Palette,
                Modifier.testTag("settings-device"),
                onClick = onDevice
            ) {}
        }
    }
}

/** Each automatic check with what every state does, in plain words. A change asks first: it counts for the whole site. */
@Composable
internal fun ChecksPage(state: BoardState) {
    val decisions = state.decisions
    var change by remember { mutableStateOf<Pair<AdminCheck.Kind, AdminCheck.State>?>(null) }
    LaunchedEffect(state) {
        state.action.forgetRefusal()
        decisions.loadChecks()
    }
    CardGrid(Modifier.testTag("page-checks"), onRefresh = { decisions.loadChecks() }) {
        if (!state.access.isAdmin) item { IconLine(Icons.Outlined.Lock, stringResource(R.string.board_checks_read_only)) }
        fetched(decisions.checks, onRetry = { state.launch { decisions.loadChecks() } }) { checks ->
            items(checks, key = { it.kind }) { check -> CheckCard(state, check) { change = check.kind to it } }
        }
    }
    change?.let { (kind, wanted) ->
        ConfirmSheet(
            title = aunString(R.string.board_checks_change, stringResource(kind.label), stringResource(wanted.label)),
            body = stringResource(kind.effect(wanted)),
            confirmLabel = stringResource(R.string.board_checks_apply),
            onConfirm = {
                change = null
                state.launch { decisions.set(kind, wanted) }
            },
            onDismiss = { change = null }
        )
    }
}

@Composable
private fun CheckCard(state: BoardState, check: AdminCheck, onChange: (AdminCheck.State) -> Unit) {
    BoardCard(stringResource(check.kind.label), Icons.AutoMirrored.Outlined.FactCheck) {
        Text(stringResource(check.kind.about), style = MaterialTheme.typography.bodyMedium, color = muted)
        if (!check.isAllowedHere) {
            Text(stringResource(R.string.board_checks_not_here), style = MaterialTheme.typography.bodyMedium, color = muted)
        }
        RefusalLine(check.kind.name, state.action)
        check.states.forEach { choice ->
            ChoiceRow(
                stringResource(choice.label),
                selected = check.state == choice,
                Modifier.testTag("check-${check.kind.name.lowercase()}-${choice.name.lowercase()}"),
                about = stringResource(check.kind.effect(choice)),
                enabled = state.access.isAdmin && check.isAllowedHere && state.action.sending == null
            ) { if (check.state != choice) onChange(choice) }
        }
    }
}

/** What this person gets told about, on this device and by email. */
@Composable
internal fun AlertsPage(state: BoardState, push: PushState?) {
    val alerts = state.alerts
    val hasEmails = state.access.isModerator
    LaunchedEffect(state) {
        state.action.forgetRefusal()
        if (hasEmails) alerts.load()
    }
    CardGrid(Modifier.testTag("page-alerts"), onRefresh = { if (hasEmails) alerts.load() }) {
        item { DeviceAlerts(push) }
        if (hasEmails) {
            fetched(alerts.emails, onRetry = { state.launch { alerts.load() } }) { emails ->
                val (hourly, own) = AdminAlert.entries.filter { it in emails }.partition { it.isHourly }
                if (hourly.isNotEmpty()) {
                    item {
                        Emails(state, R.string.board_alerts_email, R.string.board_alerts_email_about, Icons.Outlined.Mail, hourly, emails)
                    }
                }
                if (own.isNotEmpty()) {
                    item {
                        Emails(
                            state,
                            R.string.board_alerts_costs,
                            R.string.board_alerts_costs_about,
                            Icons.Outlined.CreditCard,
                            own,
                            emails
                        )
                    }
                }
            }
        }
    }
}

/** Alerts about reviews, which are pushed to this device. */
@Composable
private fun DeviceAlerts(push: PushState?) {
    val context = LocalContext.current
    BoardCard(stringResource(R.string.board_alerts_device), Icons.Outlined.NotificationsActive) {
        Text(stringResource(R.string.board_alerts_device_about), style = MaterialTheme.typography.bodyMedium, color = muted)
        BoardRow(
            stringResource(R.string.board_alert_reviews),
            detail = stringResource(
                when (push) {
                    PushState.ON -> R.string.alerts_on
                    PushState.NOT_CONFIGURED -> R.string.alerts_not_configured
                    PushState.BLOCKED -> R.string.board_alerts_device_blocked
                    PushState.FAILED -> R.string.alerts_failed
                    null -> R.string.alerts_checking
                }
            )
        )
        if (push == PushState.BLOCKED) {
            FanousButton(stringResource(R.string.board_alerts_device_open), {
                val page = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                context.startActivity(page)
            }, Modifier.testTag("alerts-system-settings"))
        }
    }
}

@Composable
private fun Emails(
    state: BoardState,
    title: Int,
    about: Int,
    icon: ImageVector,
    shown: List<AdminAlert>,
    emails: Map<AdminAlert, Boolean>
) {
    BoardCard(stringResource(title), icon) {
        Text(stringResource(about), style = MaterialTheme.typography.bodyMedium, color = muted)
        DividedRows(shown) { alert ->
            AlertSwitch(state, alert, isOn = emails[alert] == true)
        }
    }
}

@Composable
private fun AlertSwitch(state: BoardState, alert: AdminAlert, isOn: Boolean) {
    val idle = state.action.sending == null
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = MinTarget)
                .toggleable(isOn, enabled = idle, role = Role.Switch) { state.launch { state.alerts.set(alert, it) } }
                .testTag("alert-${alert.wire}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
        ) {
            Text(stringResource(alert.label), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(isOn, onCheckedChange = null, enabled = idle)
        }
        RefusalLine(alert.wire, state.action)
    }
}
