package net.alummahnow.viewer

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource

@Composable
internal fun BrowsingNavigation(
    explore: Boolean,
    onHome: () -> Unit,
    onExplore: () -> Unit,
    onMore: () -> Unit,
    content: @Composable (Modifier) -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        content(Modifier.weight(1f))
        NavigationBar {
            NavigationBarItem(
                selected = !explore,
                onClick = onHome,
                icon = { Icon(Icons.Filled.Home, null) },
                label = { Text(stringResource(R.string.browse_home), maxLines = 1) }
            )
            NavigationBarItem(
                selected = explore,
                onClick = onExplore,
                icon = { Icon(Icons.Filled.Explore, null) },
                label = { Text(stringResource(R.string.browse_explore), maxLines = 1) }
            )
            NavigationBarItem(
                selected = false,
                onClick = onMore,
                icon = { Icon(Icons.Filled.MoreHoriz, null) },
                label = { Text(stringResource(R.string.browse_more), maxLines = 1) }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BrowsingMore(actions: List<Pair<Int, () -> Unit>>, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            actions.forEach { (label, action) ->
                TextButton(
                    onClick = {
                        onDismiss()
                        action()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(label)) }
            }
        }
    }
}
