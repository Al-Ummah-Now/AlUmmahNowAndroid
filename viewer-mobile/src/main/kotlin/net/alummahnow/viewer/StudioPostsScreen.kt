package net.alummahnow.viewer

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import net.alummahnow.core.bridge.viewer.CommunityPost
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.feature.viewer.R as ViewerR
import net.alummahnow.feature.viewer.library.LibraryScaffold

@Composable
internal fun StudioPostsScreen(
    repository: ViewerRepository,
    channelId: String,
    onBack: () -> Unit,
    onCreate: () -> Unit,
    onPost: (String) -> Unit
) {
    var posts by remember(channelId) { mutableStateOf(emptyList<CommunityPost>()) }
    var page by remember(channelId) { mutableIntStateOf(1) }
    var more by remember(channelId) { mutableStateOf(false) }
    var failed by remember(channelId) { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(repository, channelId, page, attempt) {
        failed = false
        more = false
        runCatching { repository.posts(channelId, page) }.onSuccess {
            posts = (posts + it.posts).distinctBy(CommunityPost::id)
            more = it.hasNext
        }.onFailure { failed = true }
    }
    LibraryScaffold(stringResource(R.string.studio_posts), onBack, Modifier.testTag("studio-posts"), actions = {
        TextButton(onClick = onCreate) { Text(stringResource(R.string.post_create)) }
    }) {
        LazyColumn {
            items(posts, key = CommunityPost::id) { post ->
                TextButton(onClick = { onPost(post.id) }, modifier = Modifier.fillMaxWidth()) {
                    Text(post.text.ifBlank { stringResource(ViewerR.string.viewer_post) }, maxLines = 2)
                }
            }
            if (more || failed) {
                item {
                    TextButton(onClick = { if (failed) attempt++ else page++ }) {
                        Text(stringResource(if (failed) ViewerR.string.viewer_retry else ViewerR.string.viewer_load_more))
                    }
                }
            }
        }
    }
}
