package net.alummahnow.feature.viewer.notifications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.notifications.NotificationSettings
import net.alummahnow.core.bridge.notifications.NotificationsRepository
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.theme.FanousTokens

/** Not a [CancellationException]: that one goes on. */
private suspend fun <T> settingsCall(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
    AunLog.w("notifications", "settings failed", "error" to e.javaClass.simpleName)
    Result.failure(e)
}

/** The reader's choices, or null when they could not be read. */
internal suspend fun readNotificationSettings(repository: NotificationsRepository): NotificationSettings? =
    settingsCall { repository.settings() }.getOrNull()

/**
 * The switch for notices about collaborations. The inbox has this row only while the server offers that kind: with the
 * feature off, or from an older server, there is no row, not even an empty one. A failed write puts the switch back and
 * says so.
 */
@Composable
internal fun CollaborationNoticesSetting(
    repository: NotificationsRepository,
    current: NotificationSettings,
    onChange: (NotificationSettings) -> Unit
) {
    val scope = rememberCoroutineScope()
    var hasFailed by remember(repository) { mutableStateOf(false) }
    val isOn = current.isOn(NotificationSettings.COLLABORATIONS)
    Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
        HorizontalDivider()
        Text(
            stringResource(DesignR.string.aun_notif_settings),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() }
        )
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(isOn, role = Role.Switch) { on ->
                hasFailed = false
                onChange(current.copy(settings = current.settings + (NotificationSettings.COLLABORATIONS to on)))
                scope.launch {
                    settingsCall { repository.setCategory(NotificationSettings.COLLABORATIONS, on) }
                        .onSuccess(onChange)
                        .onFailure {
                            onChange(current)
                            hasFailed = true
                        }
                }
            }.testTag("notifications-collaborations"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(DesignR.string.aun_notif_setting_collaborations), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(DesignR.string.aun_notif_setting_collaborations_help),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = isOn, onCheckedChange = null)
        }
        if (hasFailed) {
            Text(
                stringResource(DesignR.string.aun_notif_setting_failed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("notifications-setting-failed").semantics { liveRegion = LiveRegionMode.Assertive }
            )
        }
    }
}
