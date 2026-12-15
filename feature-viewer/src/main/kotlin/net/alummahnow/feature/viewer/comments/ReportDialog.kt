package net.alummahnow.feature.viewer.comments

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import net.alummahnow.core.bridge.viewer.ReportReason
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.feature.viewer.R

/**
 * The website's report form: one reason, optional details. Used for comments, chat messages and posts. In a sheet it
 * takes the sheet's place ([ReportForm]); elsewhere it is a dialog ([ReportDialog]).
 */
@Composable
fun ReportForm(onSend: (ReportReason, String?) -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    var reason by rememberSaveable { mutableStateOf<ReportReason?>(null) }
    var details by rememberSaveable { mutableStateOf("") }
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(FanousTokens.Spacing.lg).testTag("report-dialog"),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)
    ) {
        Text(
            stringResource(R.string.viewer_report_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() }
        )
        ReasonList(reason) { reason = it }
        OutlinedTextField(
            value = details,
            onValueChange = { details = it.take(MAX_DETAILS) },
            label = { Text(stringResource(R.string.viewer_report_details)) },
            modifier = Modifier.fillMaxWidth().testTag("report-details")
        )
        Row(Modifier.align(Alignment.End)) {
            TextButton(onClick = onCancel, modifier = Modifier.testTag("report-cancel")) { Text(stringResource(R.string.viewer_cancel)) }
            TextButton(
                onClick = { reason?.let { onSend(it, details.trim().takeIf(String::isNotEmpty)) } },
                enabled = reason != null,
                modifier = Modifier.testTag("report-send")
            ) { Text(stringResource(R.string.viewer_report_send)) }
        }
    }
}

/** [ReportForm] as a dialog, for screens without a sheet (a post, the live chat). */
@Composable
fun ReportDialog(onSend: (ReportReason, String?) -> Unit, onDismiss: () -> Unit) {
    var reason by rememberSaveable { mutableStateOf<ReportReason?>(null) }
    var details by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("report-dialog"),
        title = { Text(stringResource(R.string.viewer_report_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ReasonList(reason) { reason = it }
                OutlinedTextField(
                    value = details,
                    onValueChange = { details = it.take(MAX_DETAILS) },
                    label = { Text(stringResource(R.string.viewer_report_details)) },
                    modifier = Modifier.fillMaxWidth().padding(top = FanousTokens.Spacing.sm).testTag("report-details")
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { reason?.let { onSend(it, details.trim().takeIf(String::isNotEmpty)) } },
                enabled = reason != null,
                modifier = Modifier.testTag("report-send")
            ) { Text(stringResource(R.string.viewer_report_send)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.viewer_cancel)) } }
    )
}

@Composable
private fun ReasonList(selected: ReportReason?, onSelect: (ReportReason) -> Unit) {
    ReportReason.entries.forEach { option ->
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.RadioButton) { onSelect(option) }
                .testTag("report-" + option.apiValue),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(selected = selected == option, onClick = null)
            Text(stringResource(option.label), modifier = Modifier.padding(start = FanousTokens.Spacing.sm))
        }
    }
}

private val ReportReason.label: Int get() = when (this) {
    ReportReason.CHILD_SAFETY -> R.string.viewer_report_child_safety
    ReportReason.INAPPROPRIATE -> R.string.viewer_report_inappropriate
    ReportReason.SPAM -> R.string.viewer_report_spam
    ReportReason.HARASSMENT -> R.string.viewer_report_harassment
    ReportReason.COPYRIGHT -> R.string.viewer_report_copyright
    ReportReason.MISINFORMATION -> R.string.viewer_report_misinformation
    ReportReason.OTHER -> R.string.viewer_report_other
}

private const val MAX_DETAILS = 1_000
