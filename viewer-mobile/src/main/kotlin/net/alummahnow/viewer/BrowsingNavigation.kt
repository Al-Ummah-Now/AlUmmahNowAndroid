package net.alummahnow.viewer

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun BrowsingNavigation(
    explore: Boolean,
    onHome: () -> Unit,
    onExplore: () -> Unit,
    onMore: () -> Unit,
    onSubscriptions: (() -> Unit)? = null,
    onLibrary: (() -> Unit)? = null,
    subscriptionsSelected: Boolean = false,
    librarySelected: Boolean = false,
    homeSelected: Boolean = !explore && !subscriptionsSelected && !librarySelected,
    content: @Composable (Modifier) -> Unit
) {
    val destinations = buildList {
        add(BrowseItem(R.string.browse_home, Icons.Filled.Home, homeSelected, onHome))
        add(BrowseItem(R.string.browse_explore, Icons.Filled.Explore, explore, onExplore))
        onSubscriptions?.let {
            add(BrowseItem(R.string.browse_subscriptions, Icons.Filled.Subscriptions, subscriptionsSelected, it))
        }
        onLibrary?.let {
            add(BrowseItem(R.string.browse_nav_library, Icons.Filled.VideoLibrary, librarySelected, it))
        }
        add(BrowseItem(R.string.browse_more, Icons.Filled.MoreHoriz, false, onMore))
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= 840.dp) {
            Row(Modifier.fillMaxSize()) {
                NavigationRail {
                    destinations.forEach { item ->
                        NavigationRailItem(
                            selected = item.selected,
                            onClick = item.open,
                            icon = { Icon(item.icon, null) },
                            label = {
                                Text(
                                    stringResource(item.label),
                                    maxLines = 1,
                                    softWrap = false,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 0.sp)
                                )
                            }
                        )
                    }
                }
                content(Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                content(Modifier.weight(1f))
                NavigationBar {
                    destinations.forEach { item ->
                        NavigationBarItem(
                            selected = item.selected,
                            onClick = item.open,
                            icon = { Icon(item.icon, null) },
                            label = {
                                Text(
                                    stringResource(item.label),
                                    maxLines = 1,
                                    softWrap = false,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 0.sp)
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BrowsingMore(actions: List<Pair<Int, () -> Unit>>, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            actions.forEach { (label, action) ->
                Surface(
                    onClick = {
                        onDismiss()
                        action()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { ListItem(headlineContent = { Text(stringResource(label)) }) }
            }
        }
    }
}

private data class BrowseItem(
    val label: Int,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val selected: Boolean,
    val open: () -> Unit
)
