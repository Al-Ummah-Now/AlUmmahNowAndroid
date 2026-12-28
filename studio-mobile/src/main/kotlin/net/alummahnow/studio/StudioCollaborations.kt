package net.alummahnow.studio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import net.alummahnow.core.bridge.studio.CollaborationsRepository
import net.alummahnow.feature.collaborations.CollaborationSettingsRoute
import net.alummahnow.feature.collaborations.CollaborationSettingsViewModel
import net.alummahnow.feature.collaborations.CollaborationsRoute
import net.alummahnow.feature.collaborations.CollaborationsViewModel

/** Content > Collaborations of one channel, read again whenever it is opened. [linked] is the invitation a notice is about. */
@Composable
internal fun StudioCollaborationsTab(
    repository: CollaborationsRepository,
    channelId: String,
    channelKey: String,
    storeOwner: ViewModelStoreOwner,
    linked: String?,
    onLinkedOpened: () -> Unit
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
    CollaborationsRoute(model)
}

@Composable
internal fun StudioCollaborationSettingsPage(
    repository: CollaborationsRepository,
    channelId: String,
    userId: String,
    pages: TeamPages,
    storeOwner: ViewModelStoreOwner
) {
    val model: CollaborationSettingsViewModel =
        viewModel(viewModelStoreOwner = storeOwner, key = "collaboration-settings-$userId-$channelId-${pages.visit}") {
            CollaborationSettingsViewModel(repository, channelId)
        }
    CollaborationSettingsRoute(model, onBack = pages::close)
}
