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
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mail
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Widgets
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
import net.alummahnow.core.bridge.admin.AdminPushAlert
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.format.aunString
import net.alummahnow.design.language.languageChoiceLabel
import net.alummahnow.design.theme.FanousTokens

/** The app's settings: the site's checks, the alerts, then the device's own (language, appearance, sign-out). */
@Composable
internal fun SettingsPage(state: BoardState, hasWidgets: Boolean, language: String?, onDevice: () -> Unit) {
    LaunchedEffect(state) { state.decisions.loadChecks(ifOlderThan = LIST_FRESH_S) }
    CardGrid(Modifier.testTag("page-settings")) {
        item {
            BoardCard(
                stringResource(R.string.board_settings_look),
                Icons.Outlined.Palette,
                Modifier.testTag("settings-device"),
                onClick = onDevice
            ) { Text(languageChoiceLabel(language), style = MaterialTheme.typography.bodyMedium, color = muted) }
        }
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
        if (hasWidgets) {
            item {
                BoardCard(
                    stringResource(R.string.admin_widgets_title),
                    Icons.Outlined.Widgets,
                    Modifier.testTag("settings-widgets"),
                    onClick = { state.show(BoardPage.Widgets) }
                ) { Text(stringResource(R.string.admin_widgets_row), style = MaterialTheme.typography.bodyMedium, color = muted) }
            }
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

/** What this person gets told about, in the app and by email. */
@Composable
internal fun AlertsPage(state: BoardState, push: PushState?, turn: suspend (Boolean) -> Unit) {
    val alerts = state.alerts
    LaunchedEffect(state) {
        state.action.forgetRefusal()
        alerts.load()
    }
    CardGrid(Modifier.testTag("page-alerts"), onRefresh = { alerts.load() }) {
        item { DeviceAlerts(state, push, turn) }
        fetched(alerts.chosen, onRetry = { state.launch { alerts.load() } }) { (emails, pushes) ->
            if (pushes.isNotEmpty()) item { AppAlerts(state, pushes) }
            val (hourly, own) = AdminAlert.entries.filter { it in emails }.partition { it.isHourly }
            if (hourly.isNotEmpty()) {
                item {
                    Emails(state, R.string.board_alerts_email, R.string.board_alerts_email_about, Icons.Outlined.Mail, hourly, emails)
                }
            }
            if (own.isNotEmpty()) {
                item {
                    Emails(state, R.string.board_alerts_costs, R.string.board_alerts_costs_about, Icons.Outlined.CreditCard, own, emails)
                }
            }
        }
    }
}

private const val DEVICE = "device"

/** Whether this device takes the app's alerts at all. */
@Composable
private fun DeviceAlerts(state: BoardState, push: PushState?, turn: suspend (Boolean) -> Unit) {
    val context = LocalContext.current
    BoardCard(stringResource(R.string.board_alerts_device), Icons.Outlined.NotificationsActive) {
        Text(stringResource(R.string.board_alerts_device_about), style = MaterialTheme.typography.bodyMedium, color = muted)
        when (push) {
            PushState.ON, PushState.OFF, PushState.FAILED -> {
                LabelledSwitch(state, DEVICE, R.string.board_alerts_device_switch, isOn = push == PushState.ON) { on ->
                    state.launch { state.action.run(DEVICE) { turn(on) } }
                }
                if (push == PushState.FAILED && state.action.refusal?.id != DEVICE) {
                    Text(stringResource(R.string.board_alerts_device_failed), style = MaterialTheme.typography.bodyMedium, color = bad)
                }
            }
            PushState.NOT_CONFIGURED -> Status(R.string.alerts_not_configured)
            PushState.BLOCKED -> Status(R.string.board_alerts_device_blocked)
            null -> Status(R.string.alerts_checking)
        }
        if (push == PushState.BLOCKED) {
            FanousButton(stringResource(R.string.board_alerts_device_open), {
                val page = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                context.startActivity(page)
            }, Modifier.testTag("alerts-system-settings"))
        }
    }
}

@Composable
private fun Status(text: Int) = BoardRow(stringResource(R.string.board_alerts_device_switch), detail = stringResource(text))

/** What the app's alerts are about: the same on every device of this person. */
@Composable
private fun AppAlerts(state: BoardState, pushes: Map<AdminPushAlert, Boolean>) {
    BoardCard(stringResource(R.string.board_alerts_app), Icons.AutoMirrored.Outlined.ListAlt) {
        Text(stringResource(R.string.board_alerts_app_about), style = MaterialTheme.typography.bodyMedium, color = muted)
        DividedRows(pushes.keys.toList()) { alert ->
            LabelledSwitch(state, alert.id, alert.label, isOn = pushes[alert] == true) { on ->
                state.launch { state.alerts.set(alert, on) }
            }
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
            LabelledSwitch(state, alert.wire, alert.label, isOn = emails[alert] == true) { on ->
                state.launch { state.alerts.set(alert, on) }
            }
        }
    }
}

@Composable
private fun LabelledSwitch(state: BoardState, id: String, label: Int, isOn: Boolean, onChange: (Boolean) -> Unit) {
    val idle = state.action.sending == null
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = MinTarget)
                .toggleable(isOn, enabled = idle, role = Role.Switch, onValueChange = onChange)
                .testTag("alert-$id"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
        ) {
            Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(isOn, onCheckedChange = null, enabled = idle)
        }
        RefusalLine(id, state.action)
    }
}
