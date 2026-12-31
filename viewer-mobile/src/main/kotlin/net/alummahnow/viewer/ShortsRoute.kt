package net.alummahnow.viewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.safety.ViewerBlockStore
import net.alummahnow.core.bridge.viewer.ViewerOwnership
import net.alummahnow.feature.viewer.shorts.ShortsStart

/** The Shorts player in the app: what it may do for this account, with the report sheet and the device's blocks. */
@Composable
internal fun ShortsRoute(
    repository: CatalogRepository,
    start: ShortsStart,
    first: VideoDetail?,
    player: Player?,
    blocks: ViewerBlockStore,
    people: ShortPeople,
    onBack: (() -> Unit)?,
    onSearch: () -> Unit,
    hooks: ShortsHooks
) {
    val context = LocalContext.current
    val entries by blocks.entries.collectAsStateWithLifecycle()
    val blocked: (String?, String?) -> Boolean = remember(blocks, entries) { { id, name -> blocks.isChannelBlocked(id, name) } }
    var reported by remember { mutableStateOf<VideoDetail?>(null) }
    val viewer = people.viewer
    val canReport = viewer != null && people.userId != null
    ShortsReel(
        repository = repository,
        start = start,
        player = player,
        onBack = onBack,
        onSearch = onSearch,
        blocked = blocked,
        onChannel = people.onChannel,
        viewer = viewer,
        userId = people.userId,
        community = people.community,
        onSignIn = people.onSignIn,
        first = first,
        hooks = hooks.copy(
            onReport = if (canReport) ({ reported = it }) else hooks.onReport,
            onBlock = {
                player?.stop()
                player?.clearMediaItems()
                blocks.blockChannel(it.summary.channelId, it.summary.channelName)
            },
            isOwn = { ViewerOwnership(people.userId, people.community?.ownChannels.orEmpty()).ownsChannel(it.summary.channelId) }
        )
    )
    val video = reported
    if (video != null && viewer != null) VideoReportSheet(viewer, video, context) { reported = null }
}
