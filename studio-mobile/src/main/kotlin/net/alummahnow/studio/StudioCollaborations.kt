package net.alummahnow.studio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import net.alummahnow.core.bridge.studio.CollaborationsRepository
import net.alummahnow.feature.collaborations.CollaborationSettingsRoute
import net.alummahnow.feature.collaborations.CollaborationSettingsViewModel
import net.alummahnow.feature.collaborations.CollaborationsRoute
import net.alummahnow.feature.collaborations.CollaborationsViewModel
import net.alummahnow.feature.studio.analytics.SharedAnalyticsScreen
import net.alummahnow.feature.studio.analytics.SharedAnalyticsViewModel

/** Content > Collaborations of one channel, read again whenever it is opened. [linked] is the invitation a notice is about. */
@Composable
internal fun StudioCollaborationsTab(
    repository: CollaborationsRepository,
    channelId: String,
    channelKey: String,
    storeOwner: ViewModelStoreOwner,
    linked: String?,
    onLinkedOpened: () -> Unit,
    onAnalytics: (String) -> Unit
) {
    val model: CollaborationsViewModel = viewModel(viewModelStoreOwner = storeOwner, key = "collaborations-$channelKey") {
        CollaborationsViewModel(repository, channelId)
    }
    LifecycleResumeEffect(model) {
        model.refresh()
        onPauseOrDispose { }
    }
    LaunchedEffect(model, linked) {
        if (linked == null) return@LaunchedEffect
        model.openLinked(linked)
        onLinkedOpened()
    }
    CollaborationsRoute(model, onAnalytics = { onAnalytics(it.id) })
}

/** The shared numbers of one joined video, read again whenever they are back in front. */
@Composable
internal fun StudioSharedAnalyticsPage(
    repository: CollaborationsRepository,
    collaborationId: String,
    channelKey: String,
    storeOwner: ViewModelStoreOwner,
    onBack: () -> Unit
) {
    val model: SharedAnalyticsViewModel =
        viewModel(viewModelStoreOwner = storeOwner, key = "shared-analytics-$channelKey-$collaborationId") {
            SharedAnalyticsViewModel(repository, collaborationId)
        }
    LifecycleResumeEffect(model) {
        model.load()
        onPauseOrDispose { }
    }
    val state by model.state.collectAsStateWithLifecycle()
    SharedAnalyticsScreen(state, model::setRange, model::load, onBack)
}

@Composable
internal fun StudioCollaborationSettingsPage(
    repository: CollaborationsRepository,
    channelId: String,
    userId: String,
    pages: TeamPages,
    storeOwner: ViewModelStoreOwner,
    onUnsaved: (UnsavedWork?) -> Unit
) {
    val model: CollaborationSettingsViewModel =
        viewModel(viewModelStoreOwner = storeOwner, key = "collaboration-settings-$userId-$channelId-${pages.visit}") {
            CollaborationSettingsViewModel(repository, channelId)
        }
    val state by model.state.collectAsStateWithLifecycle()
    TellUnsaved(UnsavedWork.COLLABORATION_SETTINGS.takeIf { state.isDirty }, onUnsaved)
    CollaborationSettingsRoute(model, onBack = pages::close)
}
