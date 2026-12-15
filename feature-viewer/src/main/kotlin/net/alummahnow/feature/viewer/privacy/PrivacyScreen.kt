package net.alummahnow.feature.viewer.privacy

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.isolate
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.feature.viewer.R
import net.alummahnow.feature.viewer.library.LibraryScaffold

/** What the privacy page asks of the app: the usage-data switch, the sign-in account and the website's page. */
class PrivacyActions(
    val onBack: () -> Unit,
    val onUsageData: ((Boolean) -> Unit)?,
    val onExport: () -> Unit,
    val onErase: () -> Unit,
    val onAccountSettings: () -> Unit,
    val onDeleteAccount: () -> Unit,
    val onOpenOnSite: () -> Unit
)

/** Settings → Privacy & data, as on the website. */
@Composable
fun PrivacyScreen(state: PrivacyState, usageData: Boolean, actions: PrivacyActions, modifier: Modifier = Modifier) {
    LibraryScaffold(stringResource(R.string.viewer_privacy_title), actions.onBack, modifier.testTag("privacy-screen")) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = FanousTokens.Spacing.md)
                .padding(bottom = FanousTokens.Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
        ) {
            Text(
                stringResource(R.string.viewer_privacy_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            actions.onUsageData?.let { onUsageData ->
                UsageData(usageData, onUsageData)
                HorizontalDivider()
            }
            Section(R.string.viewer_privacy_export_title, R.string.viewer_privacy_export_body) {
                FanousButton(
                    stringResource(if (state.exporting) R.string.viewer_privacy_exporting else R.string.viewer_privacy_export),
                    actions.onExport,
                    Modifier.testTag("privacy-export"),
                    icon = Icons.Filled.Download,
                    enabled = !state.exporting
                )
            }
            HorizontalDivider()
            Erase(state, actions)
            HorizontalDivider()
            Section(R.string.viewer_privacy_account_title, R.string.viewer_privacy_account_body) {
                FanousButton(
                    stringResource(R.string.viewer_privacy_account_settings),
                    actions.onAccountSettings,
                    Modifier.testTag("privacy-account-settings"),
                    icon = Icons.AutoMirrored.Filled.OpenInNew
                )
                FanousButton(
                    stringResource(R.string.viewer_privacy_delete_account),
                    actions.onDeleteAccount,
                    Modifier.testTag("privacy-delete-account"),
                    kind = FanousButtonKind.Destructive
                )
            }
            HorizontalDivider()
            Retention()
            FanousButton(
                stringResource(R.string.viewer_privacy_open_site),
                actions.onOpenOnSite,
                Modifier.testTag("privacy-open-site"),
                kind = FanousButtonKind.Ghost,
                icon = Icons.AutoMirrored.Filled.OpenInNew
            )
        }
    }
}

@Composable
private fun UsageData(enabled: Boolean, onChange: (Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)) {
        Heading(R.string.viewer_privacy_consent_title)
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Switch) { onChange(!enabled) }.padding(vertical = FanousTokens.Spacing.xs)
                .testTag("privacy-usage-data"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f).padding(end = FanousTokens.Spacing.sm)) {
                Text(stringResource(DesignR.string.aun_diagnostics_toggle), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(DesignR.string.aun_diagnostics_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = enabled, onCheckedChange = null)
        }
        Text(
            stringResource(R.string.viewer_privacy_consent_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun Erase(state: PrivacyState, actions: PrivacyActions) {
    var typed by rememberSaveable { mutableStateOf("") }
    val word = stringResource(R.string.viewer_privacy_erase_word)
    val confirmed = PrivacyViewModel.confirmMatches(typed, word)
    Section(R.string.viewer_privacy_erase_title, R.string.viewer_privacy_erase_body) {
        when {
            state.erased -> Text(
                stringResource(R.string.viewer_privacy_erase_done),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("privacy-erase-done")
            )
            else -> {
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it },
                    label = { Text(aunString(R.string.viewer_privacy_erase_confirm, isolate(word))) },
                    singleLine = true,
                    enabled = !state.erasing,
                    modifier = Modifier.fillMaxWidth().testTag("privacy-erase-field")
                )
                if (state.eraseFailed) {
                    Text(
                        stringResource(R.string.viewer_privacy_erase_failed),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
                FanousButton(
                    stringResource(if (state.erasing) R.string.viewer_privacy_erasing else R.string.viewer_privacy_erase),
                    actions.onErase,
                    Modifier.testTag("privacy-erase"),
                    kind = FanousButtonKind.Destructive,
                    icon = Icons.Outlined.DeleteForever,
                    enabled = confirmed && !state.erasing
                )
            }
        }
    }
}

@Composable
private fun Retention() {
    Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)) {
        Heading(R.string.viewer_privacy_retention_title)
        listOf(
            aunPlural(R.plurals.viewer_privacy_keep_history, HISTORY_MONTHS, HISTORY_MONTHS),
            aunPlural(R.plurals.viewer_privacy_keep_analytics, ANALYTICS_MONTHS, ANALYTICS_MONTHS)
        ).forEach { line ->
            Text(line, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Section(title: Int, body: Int, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
        Heading(title)
        Text(stringResource(body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        content()
    }
}

@Composable
private fun Heading(title: Int) {
    Text(stringResource(title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
}

/** The website's retention list (Privacy & data). */
private const val HISTORY_MONTHS = 18
private const val ANALYTICS_MONTHS = 13
