package net.alummahnow.feature.viewer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.Collator
import java.util.Locale
import net.alummahnow.core.bridge.studio.ChannelRole
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.feature.viewer.discovery.DiscoveryAvatar

/** The account's channels as the website's account menu groups them (`groupChannelsByRole` in shared-types). */
data class ChannelGroups(val owned: List<StudioChannel>, val managed: List<StudioChannel>)

/** Owned: the main one first, then by name. Managed: by role, then by name. */
fun groupChannels(channels: List<StudioChannel>): ChannelGroups {
    val byName = compareBy<StudioChannel, String>(Collator.getInstance(Locale.ROOT)) { it.name }
    val (owned, managed) = channels.distinctBy { it.id }.partition { it.role == ChannelRole.OWNER }
    return ChannelGroups(
        owned.sortedWith(compareByDescending<StudioChannel> { it.isMain }.then(byName)),
        managed.sortedWith(compareBy<StudioChannel> { it.role.ordinal }.then(byName))
    )
}

/**
 * "Your channels" and "Channels you manage": each opens the channel's page. Choosing who you act as is a list of its
 * own. Nothing for an account without a channel.
 */
@Composable
fun YourChannels(channels: List<StudioChannel>, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    if (channels.isEmpty()) return
    val groups = groupChannels(channels)
    Column(modifier.fillMaxWidth().testTag("your-channels")) {
        ChannelGroup(stringResource(R.string.your_channels), groups.owned, onOpen)
        ChannelGroup(stringResource(R.string.channels_you_manage), groups.managed, onOpen)
    }
}

@Composable
private fun ChannelGroup(title: String, channels: List<StudioChannel>, onOpen: (String) -> Unit) {
    if (channels.isEmpty()) return
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .padding(horizontal = FanousTokens.Spacing.lg)
            .padding(top = FanousTokens.Spacing.sm)
            .semantics { heading() }
    )
    channels.forEach { ChannelRow(it, onOpen) }
}

@Composable
private fun ChannelRow(channel: StudioChannel, onOpen: (String) -> Unit) {
    val name = channel.localizedName(currentLocale().language)
    val role = when (channel.role) {
        ChannelRole.ADMIN -> R.string.channel_role_admin
        ChannelRole.EDITOR -> R.string.channel_role_editor
        ChannelRole.MODERATOR -> R.string.channel_role_moderator
        else -> null
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .clickable(role = Role.Button) { onOpen(channel.id) }
            .padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.sm)
            .testTag("your-channel-${channel.id}"),
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        DiscoveryAvatar(channel.avatarUrl?.takeIf { it.startsWith("https://") }, name, Modifier.size(36.dp))
        Column(Modifier.weight(1f)) {
            Text(
                name,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            role?.let {
                Text(stringResource(it), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
