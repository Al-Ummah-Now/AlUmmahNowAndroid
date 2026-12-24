package net.alummahnow.admin.board

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import net.alummahnow.admin.R
import net.alummahnow.admin.ui.MinTarget
import net.alummahnow.core.bridge.admin.AdminCheck
import net.alummahnow.core.bridge.admin.AdminDecision.Kind
import net.alummahnow.design.theme.FanousTokens

/** The app's settings: the site's checks, the alerts, then the device's own (language, appearance, sign-out). */
@Composable
internal fun SettingsPage(state: BoardState, onDevice: () -> Unit) {
    CardGrid(Modifier.testTag("page-settings")) {
        item {
            BoardCard(stringResource(R.string.board_checks_title), Icons.AutoMirrored.Outlined.FactCheck, onClick = {
                state.show(BoardPage.Checks)
            }) {
                AdminCheck.Kind.entries.forEach { FactLine(stringResource(it.label), stringResource(state.state(it).label)) }
            }
        }
        item {
            BoardCard(
                stringResource(R.string.board_alerts_title),
                Icons.Outlined.NotificationsActive,
                onClick = { state.show(BoardPage.Alerts) }
            ) { Text(stringResource(R.string.board_alerts_about), style = MaterialTheme.typography.bodyMedium, color = muted) }
        }
        item {
            BoardCard(stringResource(R.string.board_settings_look), Icons.Outlined.Palette, onClick = onDevice) {}
        }
    }
}

/** Each automatic check with what every state does, in plain words. A change asks first: it counts for the whole site. */
@Composable
internal fun ChecksPage(state: BoardState, onChange: (AdminCheck) -> Unit) {
    CardGrid(Modifier.testTag("page-checks")) {
        items(AdminCheck.Kind.entries) { check ->
            BoardCard(stringResource(check.label), Icons.AutoMirrored.Outlined.FactCheck) {
                check.states.forEach { choice ->
                    val chosen = state.state(check) == choice
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = MinTarget)
                            .selectable(chosen, enabled = state.access.isAdmin, role = Role.RadioButton) {
                                if (!chosen) onChange(AdminCheck(check, choice))
                            }
                            .padding(vertical = FanousTokens.Spacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
                    ) {
                        RadioButton(chosen, onClick = null, enabled = state.access.isAdmin)
                        Column {
                            Text(stringResource(choice.label), style = MaterialTheme.typography.bodyLarge)
                            Text(stringResource(check.effect(choice)), style = MaterialTheme.typography.bodySmall, color = muted)
                        }
                    }
                }
                if (!state.access.isAdmin) Text(stringResource(R.string.board_checks_read_only), color = muted)
            }
        }
    }
}

/** What reaches this device and what only comes by email. */
@Composable
internal fun AlertsPage() {
    CardGrid(Modifier.testTag("page-alerts")) {
        item {
            BoardCard(stringResource(R.string.board_alerts_device), Icons.Outlined.NotificationsActive) {
                AlertLine(R.string.board_alert_reviews)
                Text(stringResource(R.string.board_alerts_device_about), style = MaterialTheme.typography.bodySmall, color = muted)
            }
        }
        item {
            BoardCard(stringResource(R.string.board_alerts_email), Icons.Outlined.NotificationsActive) {
                EMAIL_ALERTS.forEach { AlertLine(it) }
                Text(stringResource(R.string.board_alerts_email_about), style = MaterialTheme.typography.bodySmall, color = muted)
            }
        }
    }
}

@Composable
private fun AlertLine(name: Int) {
    BoardRow(stringResource(name)) { Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = good) }
}

private val EMAIL_ALERTS = listOf(
    R.string.board_alert_errors,
    R.string.board_alert_contact,
    R.string.board_alert_reports,
    R.string.board_alert_approvals,
    R.string.board_alert_tiers,
    R.string.board_alert_cost_budget,
    R.string.board_alert_cost_spike
)
