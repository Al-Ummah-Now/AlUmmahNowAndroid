package net.alummahnow.feature.studio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch

/** Pulling the page down runs [onRefresh], with the turning mark until it ends; null leaves the page as it is. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Refreshable(onRefresh: (suspend () -> Unit)?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    if (onRefresh == null) {
        Box(modifier) { content() }
        return
    }
    val scope = rememberCoroutineScope()
    var isPulled by remember { mutableStateOf(false) }
    PullToRefreshBox(
        isRefreshing = isPulled,
        onRefresh = {
            scope.launch {
                isPulled = true
                try {
                    onRefresh()
                } finally {
                    isPulled = false
                }
            }
        },
        modifier = modifier
    ) { content() }
}

/** A message that fills the page and can still be pulled down, as a list can. */
@Composable
internal fun PullableMessage(content: @Composable () -> Unit) = Box(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    contentAlignment = Alignment.Center,
    propagateMinConstraints = true
) { content() }
