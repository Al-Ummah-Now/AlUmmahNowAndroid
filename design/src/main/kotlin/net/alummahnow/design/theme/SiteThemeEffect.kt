package net.alummahnow.design.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.launch
import net.alummahnow.fanous.FanousThemeId

/**
 * The site theme for [AunTheme]'s `site`: the store's theme, read again each time the window comes to the
 * foreground, so an admin's change reaches an open app the next time it is shown. No store is the site default.
 */
@Composable
fun rememberSiteTheme(store: SiteThemeStore?): FanousThemeId {
    if (store == null) return FanousThemeId.FALLBACK
    val id by store.id.collectAsState()
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(store) {
        val job = scope.launch { store.refresh() }
        onPauseOrDispose { job.cancel() }
    }
    return id
}
