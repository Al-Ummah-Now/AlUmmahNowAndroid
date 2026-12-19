package net.alummahnow.feature.viewer.posts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import java.time.Instant
import java.time.ZoneId
import java.time.format.FormatStyle
import net.alummahnow.core.bridge.viewer.CommunityPost
import net.alummahnow.core.bridge.viewer.Poll
import net.alummahnow.core.bridge.viewer.PostType
import net.alummahnow.core.bridge.viewer.ReportReason
import net.alummahnow.design.components.ErrorState
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.LanternLoader
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.avatarInitial
import net.alummahnow.design.format.compactCount
import net.alummahnow.design.format.dateLabel
import net.alummahnow.design.format.joinMeta
import net.alummahnow.design.format.percentLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.feature.viewer.R
import net.alummahnow.feature.viewer.comments.LocalOwnChannels
import net.alummahnow.feature.viewer.comments.ReportSheet
import net.alummahnow.feature.viewer.library.LibraryScaffold

/** What the post page does beyond the view model: navigation, and the app's comments for the post. */
class PostActions(
    val onBack: () -> Unit,
    val onLike: () -> Unit,
    val onChoose: (Int) -> Unit,
    val onVote: () -> Unit,
    val onReport: (ReportReason, String?) -> Unit,
    val onRetry: () -> Unit,
    val onOpenVideo: (String) -> Unit,
    val onOpenOnSite: () -> Unit,
    val onEdit: (() -> Unit)? = null,
    val onDelete: (() -> Unit)? = null,
    val comments: @Composable (CommunityPost) -> Unit
)

/** A community post, as on the website's post page: the channel, the text, images, a video, a poll, likes, comments. */
@Composable
fun PostScreen(state: PostState, actions: PostActions, nowMs: Long, modifier: Modifier = Modifier) {
    LibraryScaffold(stringResource(R.string.viewer_post), actions.onBack, modifier.testTag("post-screen"), actions = {
        // A channel the account manages posted it: its own, so no Report (the website's rule)
        val own = LocalOwnChannels.current
        state.post?.let { post ->
            val canReport = post.channelId !in own
            if (canReport || actions.onEdit != null || actions.onDelete != null) PostMenu(actions, canReport)
        }
    }) {
        val post = state.post
        when {
            state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LanternLoader() }
            state.missing -> Box(Modifier.fillMaxSize().padding(FanousTokens.Spacing.xl), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.viewer_post_missing),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("post-missing")
                )
            }
            state.failed || post == null -> ErrorState(stringResource(R.string.viewer_load_failed), onRetry = actions.onRetry)
            else -> LazyColumn(
                Modifier.fillMaxSize().testTag("post-body"),
                verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
            ) {
                item(key = "author") { Author(post) }
                if (post.text.isNotBlank()) {
                    item(key = "text") {
                        Text(
                            post.text,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = FanousTokens.Spacing.lg)
                        )
                    }
                }
                if (post.imageUrls.isNotEmpty()) item(key = "images") { Images(post.imageUrls) }
                post.videoId?.let { id -> item(key = "video") { VideoLink { actions.onOpenVideo(id) } } }
                post.poll?.let { poll -> item(key = "poll") { PollCard(poll, state, nowMs, actions) } }
                if (post.type in SITE_ONLY) {
                    item(key = "site") {
                        FanousButton(
                            stringResource(R.string.viewer_post_open_site),
                            onClick = actions.onOpenOnSite,
                            kind = FanousButtonKind.Secondary,
                            modifier = Modifier.padding(horizontal = FanousTokens.Spacing.lg).testTag("post-open-site")
                        )
                    }
                }
                item(key = "like") { LikeRow(post, actions.onLike) }
                if (post.commentsEnabled) {
                    item(key = "comments") { Box(Modifier.padding(horizontal = FanousTokens.Spacing.lg)) { actions.comments(post) } }
                } else {
                    item(key = "comments-off") {
                        Text(
                            stringResource(R.string.viewer_comments_off),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = FanousTokens.Spacing.lg)
                        )
                    }
                }
                item(key = "end") { Box(Modifier.height(FanousTokens.Spacing.xl)) }
            }
        }
    }
}

@Composable
private fun PostMenu(actions: PostActions, canReport: Boolean) {
    var menu by remember { mutableStateOf(false) }
    var reporting by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { menu = true }, modifier = Modifier.testTag("post-menu")) {
            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.viewer_more_actions))
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            actions.onEdit?.let { edit ->
                DropdownMenuItem(text = { Text(stringResource(R.string.viewer_comment_edit)) }, onClick = {
                    menu = false
                    edit()
                })
            }
            actions.onDelete?.let { delete ->
                DropdownMenuItem(text = { Text(stringResource(R.string.viewer_comment_delete)) }, onClick = {
                    menu = false
                    delete()
                })
            }
            if (canReport) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.viewer_post_report)) },
                    modifier = Modifier.testTag("post-report"),
                    onClick = {
                        menu = false
                        reporting = true
                    }
                )
            }
        }
    }
    if (reporting) {
        ReportSheet(onSend = { reason, details ->
            reporting = false
            actions.onReport(reason, details)
        }, onDismiss = { reporting = false })
    }
}

@Composable
private fun Author(post: CommunityPost) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = FanousTokens.Spacing.lg),
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(AVATAR.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            if (post.channelAvatar.isNullOrBlank()) {
                Text(
                    avatarInitial(post.channelName),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            } else {
                AsyncImage(
                    model = post.channelAvatar,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text(post.channelName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                joinMeta(
                    dateLabel(Instant.ofEpochMilli(post.createdAtMs).atZone(ZoneId.systemDefault()).toLocalDate(), FormatStyle.MEDIUM),
                    if (post.pinned) stringResource(R.string.viewer_comment_pinned) else null
                ),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun Images(urls: List<String>) {
    if (urls.size == 1) {
        AsyncImage(
            model = urls.first(),
            contentDescription = stringResource(R.string.viewer_post_image),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .padding(horizontal = FanousTokens.Spacing.lg)
                .widthIn(max = IMAGE_MAX.dp)
                .fillMaxWidth()
                .aspectRatio(IMAGE_RATIO)
                .clip(MaterialTheme.shapes.large)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .testTag("post-image")
        )
    } else {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
            item { Box(Modifier.size(FanousTokens.Spacing.sm)) }
            items(urls) { url ->
                AsyncImage(
                    model = url,
                    contentDescription = stringResource(R.string.viewer_post_image),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .height(GALLERY_HEIGHT.dp)
                        .aspectRatio(1f)
                        .clip(MaterialTheme.shapes.large)
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .testTag("post-image")
                )
            }
        }
    }
}

@Composable
private fun VideoLink(onOpen: () -> Unit) {
    Row(
        Modifier
            .padding(horizontal = FanousTokens.Spacing.lg)
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onOpen)
            .padding(FanousTokens.Spacing.md)
            .testTag("post-video"),
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Filled.PlayCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(stringResource(R.string.viewer_post_watch), style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun PollCard(poll: Poll, state: PostState, nowMs: Long, actions: PostActions) {
    val closed = poll.isClosed(nowMs)
    val voted = poll.myVotes.isNotEmpty()
    val results = (voted || closed) && poll.showResults
    Column(
        Modifier
            .padding(horizontal = FanousTokens.Spacing.lg)
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
            .padding(FanousTokens.Spacing.md)
            .testTag("post-poll"),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        if (poll.question.isNotBlank()) Text(poll.question, style = MaterialTheme.typography.titleSmall)
        poll.options.forEach { option ->
            val mine = option.id in poll.myVotes || option.id in state.picked
            val share = option.percentage?.div(PERCENT) ?: if (poll.totalVotes > 0) option.votes.toDouble() / poll.totalVotes else 0.0
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(OPTION_HEIGHT.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .border(
                        1.dp,
                        if (mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        MaterialTheme.shapes.medium
                    )
                    .clickable(enabled = !voted && !closed, role = if (poll.multipleChoice) Role.Checkbox else Role.RadioButton) {
                        actions.onChoose(option.id)
                    }
                    .semantics { selected = mine }
                    .testTag("poll-option-${option.id}")
            ) {
                if (results) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(share.toFloat().coerceIn(0f, 1f))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = if (mine) BAR_MINE else BAR))
                    )
                }
                Row(
                    Modifier.fillMaxSize().padding(horizontal = FanousTokens.Spacing.md),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        option.text,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (mine) FontWeight.SemiBold else null,
                        modifier = Modifier.weight(1f)
                    )
                    if (results) Text(percentLabel(share), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        Text(
            joinMeta(
                aunPlural(R.plurals.viewer_poll_votes, poll.totalVotes.toInt(), compactCount(poll.totalVotes)),
                when {
                    closed -> stringResource(R.string.viewer_poll_closed)
                    poll.multipleChoice && !voted -> stringResource(R.string.viewer_poll_multiple)
                    else -> null
                }
            ),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (poll.multipleChoice && !voted && !closed) {
            FanousButton(
                stringResource(R.string.viewer_poll_vote),
                onClick = actions.onVote,
                kind = FanousButtonKind.Primary,
                enabled = state.picked.isNotEmpty() && !state.voting,
                modifier = Modifier.testTag("poll-vote")
            )
        }
    }
}

@Composable
private fun LikeRow(post: CommunityPost, onLike: () -> Unit) {
    val label = stringResource(if (post.likedByMe) R.string.viewer_unlike else R.string.viewer_like)
    Row(
        Modifier.padding(horizontal = FanousTokens.Spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onLike, modifier = Modifier.semantics { contentDescription = label }.testTag("post-like")) {
            Icon(if (post.likedByMe) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp, contentDescription = null)
        }
        Text(compactCount(post.likes), style = MaterialTheme.typography.labelLarge)
    }
}

private val SITE_ONLY = setOf(PostType.ARTICLE, PostType.CARDS, PostType.LINK, PostType.OTHER)
private const val AVATAR = 44
private const val IMAGE_RATIO = 16f / 9f
private const val IMAGE_MAX = 480
private const val GALLERY_HEIGHT = 200
private const val OPTION_HEIGHT = 48
private const val PERCENT = 100.0
private const val BAR = 0.18f
private const val BAR_MINE = 0.32f
