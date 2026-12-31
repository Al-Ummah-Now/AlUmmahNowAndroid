package net.alummahnow.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.alummahnow.core.bridge.safety.ViewerBlockStore
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.isolate
import net.alummahnow.feature.viewer.R as ViewerR

/** The channels blocked on this TV; select on one brings it back. */
@Composable
internal fun TvBlockedChannels(blocks: ViewerBlockStore, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val entries by blocks.entries.collectAsStateWithLifecycle()
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        // Again when the list changes: the button that was pressed is gone, with the focus on it
        key(entries.size) { TvAction(stringResource(ViewerR.string.discovery_back), initialFocus = true, onClick = onBack) }
        Text(stringResource(R.string.tv_blocked_channels), style = MaterialTheme.typography.headlineLarge)
    }
    if (entries.isEmpty()) Text(stringResource(R.string.tv_blocked_none), style = MaterialTheme.typography.bodyLarge)
    Column(modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
        entries.forEach { entry ->
            key(entry.id) {
                val label = if (entry.name.isBlank()) {
                    stringResource(R.string.tv_unblock_unnamed)
                } else {
                    aunString(R.string.tv_unblock, isolate(entry.name))
                }
                TvAction(label) { blocks.unblock(entry.id) }
            }
        }
    }
}
