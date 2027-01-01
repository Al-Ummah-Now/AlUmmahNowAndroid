package net.alummahnow.feature.viewer.comments

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import net.alummahnow.core.bridge.viewer.CommentAuthor
import net.alummahnow.core.bridge.viewer.CommentSettings
import net.alummahnow.core.bridge.viewer.CommentSort
import net.alummahnow.core.bridge.viewer.ReportReason
import net.alummahnow.core.bridge.viewer.ViewerComment
import net.alummahnow.core.bridge.viewer.ViewerOwnership
import net.alummahnow.design.components.ConfirmDialog
import net.alummahnow.design.components.DraftSheet
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FanousChip
import net.alummahnow.design.components.HoldsDraft
import net.alummahnow.design.components.LanternLoader
import net.alummahnow.design.components.LinkedText
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.avatarInitial
import net.alummahnow.design.format.compactCount
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.joinMeta
import net.alummahnow.design.format.relativeTimeLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.feature.viewer.R

/** What the comment list does; the view model's functions, plus the app's block and sign-in. */
data class CommentsActions(
    val onSort: (CommentSort) -> Unit,
    val onMore: () -> Unit,
    val onRetry: () -> Unit,
    val onReplies: (ViewerComment) -> Unit,
    val onMoreReplies: (String) -> Unit,
    val onPost: (String, String?) -> Unit,
    val onEdit: (ViewerComment, String) -> Unit,
    val onDelete: (ViewerComment) -> Unit,
    val onLike: (ViewerComment) -> Unit,
    val onReport: (ViewerComment, ReportReason, String?) -> Unit,
    val onBlock: (CommentAuthor) -> Unit,
    val onSignIn: () -> Unit,
    /** The video's owner approves a held comment. */
    val onApprove: (ViewerComment) -> Unit = {},
    /** A time in a comment ("12:34") seeks the watch page's player, in seconds; null where there is no player. */
    val onSeek: ((Long) -> Unit)? = null
)

/** The comments row on the watch page: the count and the first comment, opening the sheet. */
@Composable
fun CommentsEntry(count: Int?, first: ViewerComment?, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.medium)
            .clickable(onClick = onOpen)
            .padding(FanousTokens.Spacing.md)
            .testTag("comments-entry"),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.viewer_comments), style = MaterialTheme.typography.titleSmall)
            if (count != null && count > 0) {
                Text(
                    compactCount(count.toLong()),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        first?.let {
            Text(
                it.text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * The channels the signed-in account manages, provided by the app: a comment one of them wrote is the viewer's own
 * (no Report or Block), whoever on the channel wrote it.
 */
val LocalOwnChannels = staticCompositionLocalOf<Set<String>> { emptySet() }

/** One entry of a comment's menu. */
enum class CommentMenuItem(@StringRes val label: Int, val tag: String) {
    EDIT(R.string.viewer_comment_edit, "comment-edit"),
    DELETE(R.string.viewer_comment_delete, "comment-delete"),
    REPORT(R.string.viewer_report, "comment-report"),
    BLOCK(R.string.viewer_block_user, "comment-block")
}

/**
 * The menu of [comment], by the website's rule: the viewer's own (written by the account, or by a channel it manages)
 * never offers Report or Block; what the account wrote as the identity it acts as now also offers Edit and Delete. The
 * video's owner ([videoOwner]) deletes any comment under it.
 */
fun commentMenu(
    comment: ViewerComment,
    owner: ViewerOwnership,
    actingChannelId: String? = null,
    videoOwner: Boolean = false
): List<CommentMenuItem> {
    if (comment.isMine(owner.userId, actingChannelId)) return listOf(CommentMenuItem.EDIT, CommentMenuItem.DELETE)
    val delete = if (videoOwner) listOf(CommentMenuItem.DELETE) else emptyList()
    return when {
        comment.isOwn(owner) -> delete
        comment.author.userId != null -> delete + listOf(CommentMenuItem.REPORT, CommentMenuItem.BLOCK)
        else -> delete + CommentMenuItem.REPORT
    }
}

@Composable
fun CommentsSheet(
    state: CommentsState,
    userId: String?,
    isBlocked: (CommentAuthor) -> Boolean,
    actions: CommentsActions,
    onDismiss: () -> Unit,
    personalPhoto: Pair<String, String>? = null,
    identity: ComposerIdentity? = null,
    /** What stands above the comments and scrolls with them: a Short's description. */
    about: (@Composable () -> Unit)? = null
) {
    DraftSheet(onDismiss = onDismiss) {
        fun withPhoto(comment: ViewerComment): ViewerComment {
            val author = comment.author
            if (personalPhoto == null || author.avatarUrl != null) return comment
            val personal = author.channelId == null || author.channelId == author.userId
            if (!personal || author.userId != personalPhoto.first) return comment
            return comment.copy(author = author.copy(avatarUrl = personalPhoto.second))
        }
        val displayed = remember(state, personalPhoto) {
            if (personalPhoto == null) {
                state
            } else {
                state.copy(
                    comments = state.comments.map(::withPhoto),
                    replies = state.replies.mapValues { (_, replies) -> replies.copy(items = replies.items.map(::withPhoto)) }
                )
            }
        }
        CommentsContent(displayed, userId, isBlocked, actions, Modifier.fillMaxHeight(SHEET_HEIGHT), identity, about)
    }
}

@Composable
fun CommentsContent(
    state: CommentsState,
    userId: String?,
    isBlocked: (CommentAuthor) -> Boolean,
    actions: CommentsActions,
    modifier: Modifier = Modifier,
    identity: ComposerIdentity? = null,
    about: (@Composable () -> Unit)? = null
) {
    // Kept with the text that is being written: without it a reply would be posted as a comment
    var replyTo by rememberSaveable(stateSaver = ReplyTarget.Saver) { mutableStateOf<ReplyTarget?>(null) }
    var reportFor by remember { mutableStateOf<ViewerComment?>(null) }
    reportFor?.let { target ->
        ReportForm(
            onSend = { reason, details ->
                reportFor = null
                actions.onReport(target, reason, details)
            },
            onCancel = { reportFor = null },
            modifier = modifier.navigationBarsPadding().imePadding()
        )
        return
    }
    Column(modifier.navigationBarsPadding().imePadding().testTag("comments-sheet")) {
        val top: @Composable () -> Unit = {
            Column {
                about?.invoke()
                if (about != null) HorizontalDivider()
                CommentsHeader(state.sort, actions.onSort)
            }
        }
        if (about == null) {
            top()
            HorizontalDivider()
        }
        Box(Modifier.weight(1f)) {
            when {
                state.loading || state.failed -> Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (about != null) top()
                    if (state.loading) CommentsLoading() else CommentsFailed(actions.onRetry)
                }
                else -> CommentList(
                    state,
                    userId,
                    isBlocked,
                    actions,
                    top.takeIf { about != null },
                    onReply = { replyTo = ReplyTarget(it.id, it.author.displayName) },
                    onReport = { if (state.signedIn) reportFor = it else actions.onSignIn() }
                )
            }
        }
        HorizontalDivider()
        Composer(state, replyTo, identity, onCancelReply = { replyTo = null }, actions) { replyTo = null }
    }
}

@Composable
private fun CommentsHeader(sort: CommentSort, onSort: (CommentSort) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        Text(
            stringResource(R.string.viewer_comments),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f).semantics { heading() }
        )
        FanousChip(stringResource(R.string.viewer_sort_top), sort == CommentSort.TOP, { onSort(CommentSort.TOP) })
        FanousChip(stringResource(R.string.viewer_sort_newest), sort == CommentSort.NEWEST, { onSort(CommentSort.NEWEST) })
    }
}

@Composable
private fun CommentsLoading() {
    Box(Modifier.fillMaxWidth().padding(FanousTokens.Spacing.xl), contentAlignment = Alignment.Center) { LanternLoader() }
}

@Composable
private fun CommentsFailed(onRetry: () -> Unit) {
    Column(Modifier.padding(FanousTokens.Spacing.lg)) {
        Text(stringResource(R.string.viewer_load_failed), color = MaterialTheme.colorScheme.error)
        FanousButton(stringResource(R.string.viewer_retry), onClick = onRetry, kind = FanousButtonKind.Ghost)
    }
}

@Composable
private fun CommentList(
    state: CommentsState,
    userId: String?,
    isBlocked: (CommentAuthor) -> Boolean,
    actions: CommentsActions,
    top: (@Composable () -> Unit)?,
    onReply: (ViewerComment) -> Unit,
    onReport: (ViewerComment) -> Unit
) {
    val visible = state.comments.filterNot { isBlocked(it.author) }
    val owner = ViewerOwnership(userId, LocalOwnChannels.current)
    LazyColumn(Modifier.fillMaxWidth().testTag("comments-list")) {
        if (top != null) item(key = "about") { top() }
        if (state.settings == CommentSettings.HELD) {
            item(key = "held-mode") { Note(stringResource(R.string.viewer_comments_held_mode)) }
        }
        if (visible.isEmpty()) {
            item(key = "empty") {
                Note(
                    stringResource(
                        if (state.settings ==
                            CommentSettings.OFF
                        ) {
                            R.string.viewer_comments_off
                        } else {
                            R.string.viewer_comments_empty
                        }
                    )
                )
            }
        }
        visible.forEach { comment ->
            item(key = comment.id) {
                CommentRow(
                    comment,
                    commentMenu(comment, owner, state.actingChannelId, state.isVideoOwner),
                    actions,
                    onReply = { onReply(comment) },
                    onReport = { onReport(comment) },
                    canReply = state.canWrite,
                    videoOwner = state.isVideoOwner,
                    changed = comment.id in state.changedComments
                )
            }
            if (comment.repliesCount > 0 || comment.id in state.replies) {
                item(key = comment.id + "-toggle") {
                    val open = comment.id in state.replies
                    TextButton(
                        onClick = { actions.onReplies(comment) },
                        modifier = Modifier.padding(start = REPLY_INDENT.dp).testTag("comment-replies-" + comment.id)
                    ) {
                        Text(
                            if (open) {
                                stringResource(
                                    R.string.viewer_hide_replies
                                )
                            } else {
                                aunPlural(R.plurals.viewer_replies, comment.repliesCount, comment.repliesCount)
                            }
                        )
                    }
                }
            }
            state.replies[comment.id]?.let { replies ->
                items(replies.items.filterNot { isBlocked(it.author) }, key = { "r-" + it.id }) { reply ->
                    CommentRow(
                        reply,
                        commentMenu(reply, owner, state.actingChannelId, state.isVideoOwner),
                        actions,
                        onReply = { onReply(comment) },
                        onReport = { onReport(reply) },
                        canReply = state.canWrite,
                        indent = true,
                        videoOwner = state.isVideoOwner,
                        changed = reply.id in state.changedComments
                    )
                }
                if (replies.loading) {
                    item(key = comment.id + "-loading") {
                        Box(Modifier.fillMaxWidth().padding(FanousTokens.Spacing.sm), contentAlignment = Alignment.Center) {
                            LanternLoader()
                        }
                    }
                } else if (replies.nextCursor != null) {
                    item(key = comment.id + "-more") {
                        TextButton(onClick = { actions.onMoreReplies(comment.id) }, modifier = Modifier.padding(start = REPLY_INDENT.dp)) {
                            Text(stringResource(R.string.viewer_more_replies))
                        }
                    }
                }
            }
        }
        if (state.nextCursor != null) {
            item(key = "more") {
                Box(Modifier.fillMaxWidth().padding(FanousTokens.Spacing.sm), contentAlignment = Alignment.Center) {
                    FanousButton(
                        stringResource(R.string.viewer_load_more),
                        onClick = actions.onMore,
                        kind = FanousButtonKind.Ghost,
                        enabled = !state.loadingMore
                    )
                }
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(FanousTokens.Spacing.lg).testTag("comments-note")
    )
}

@Suppress("LongMethod")
@Composable
private fun CommentRow(
    comment: ViewerComment,
    items: List<CommentMenuItem>,
    actions: CommentsActions,
    onReply: () -> Unit,
    onReport: () -> Unit,
    canReply: Boolean,
    indent: Boolean = false,
    videoOwner: Boolean = false,
    changed: Boolean = false
) {
    var menu by remember { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmBlock by remember { mutableStateOf(false) }
    val name = comment.author.displayName
    Row(
        Modifier
            .fillMaxWidth()
            .padding(
                start = if (indent) REPLY_INDENT.dp else FanousTokens.Spacing.lg,
                end = FanousTokens.Spacing.xs,
                top = FanousTokens.Spacing.sm,
                bottom = FanousTokens.Spacing.xs
            )
            .testTag("comment-" + comment.id),
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
    ) {
        Box(
            Modifier.size((if (indent) AVATAR_SMALL else AVATAR).dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            comment.author.avatarUrl?.let { photo ->
                AsyncImage(
                    model = photo,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize().clip(CircleShape)
                )
            }
                ?: Text(
                    avatarInitial(name),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)) {
                if (comment.isPinned) {
                    Icon(
                        Icons.Filled.PushPin,
                        contentDescription = stringResource(R.string.viewer_comment_pinned),
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val role = comment.authorRole
                if (role != null) {
                    // A long name gives way before the badge does.
                    Text(
                        name,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    CommentRoleBadge(role)
                }
                Text(
                    // How long ago, as on the website ("3 days ago" / «قبل ٣ أيام»).
                    joinMeta(
                        name.takeIf { role == null },
                        relativeTimeLabel(comment.createdAtMs),
                        if (comment.isEdited) stringResource(R.string.viewer_comment_edited) else null
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (comment.isHeld) {
                Text(
                    stringResource(R.string.viewer_comment_held_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
            if (changed && comment.isHeld) {
                Text(
                    stringResource(R.string.viewer_comment_text_changed_row),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("comment-text-changed-" + comment.id)
                )
            }
            if (comment.isEditHeld) {
                Column(Modifier.testTag("comment-edit-held-" + comment.id)) {
                    Text(
                        stringResource(R.string.viewer_comment_edit_held_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                    Text(
                        stringResource(R.string.viewer_comment_edit_held),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (editing) {
                InlineEdit(comment.text, onSave = { actions.onEdit(comment, it) }, onDone = { editing = false })
                return@Column
            }
            LinkedText(
                comment.text,
                style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                color = MaterialTheme.colorScheme.onSurface,
                onSeek = actions.onSeek,
                modifier = Modifier.testTag("comment-text-" + comment.id)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { actions.onLike(comment) }, modifier = Modifier.testTag("comment-like-" + comment.id)) {
                    Icon(
                        if (comment.isLiked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
                        contentDescription = stringResource(if (comment.isLiked) R.string.viewer_unlike else R.string.viewer_like),
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (comment.likesCount > 0) Text(compactCount(comment.likesCount), style = MaterialTheme.typography.labelMedium)
                if (comment.isHearted) {
                    Icon(
                        Icons.Filled.Favorite,
                        contentDescription = stringResource(R.string.viewer_comment_hearted),
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(start = FanousTokens.Spacing.sm).size(16.dp)
                    )
                }
                if (canReply && !comment.isHeld) {
                    TextButton(onClick = onReply, modifier = Modifier.testTag("comment-reply-" + comment.id)) {
                        Text(stringResource(R.string.viewer_reply))
                    }
                }
                if (videoOwner && comment.isHeld) {
                    TextButton(onClick = { actions.onApprove(comment) }, modifier = Modifier.testTag("comment-approve-" + comment.id)) {
                        Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(stringResource(R.string.viewer_comment_approve), modifier = Modifier.padding(start = FanousTokens.Spacing.xs))
                    }
                }
            }
        }
        if (items.isNotEmpty()) {
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.testTag("comment-menu-" + comment.id)) {
                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.viewer_more_actions))
                }
                DropdownMenu(
                    expanded = menu,
                    onDismissRequest = { menu = false },
                    shape = RoundedCornerShape(FanousTokens.Radius.md),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    shadowElevation = 6.dp
                ) {
                    items.forEach { item ->
                        val tint = if (item == CommentMenuItem.DELETE) MaterialTheme.colorScheme.error else Color.Unspecified
                        val icon = when (item) {
                            CommentMenuItem.EDIT -> Icons.Filled.Edit
                            CommentMenuItem.DELETE -> Icons.Filled.Delete
                            else -> null
                        }
                        DropdownMenuItem(
                            text = {
                                Text(stringResource(item.label), color = tint)
                            },
                            leadingIcon = icon?.let {
                                {
                                    Icon(it, contentDescription = null, tint = tint.takeOrElse { LocalContentColor.current })
                                }
                            },
                            modifier = Modifier.testTag(item.tag),
                            onClick = {
                                menu = false
                                when (item) {
                                    CommentMenuItem.EDIT -> editing = true
                                    CommentMenuItem.DELETE -> confirmDelete = true
                                    CommentMenuItem.REPORT -> onReport()
                                    CommentMenuItem.BLOCK -> confirmBlock = true
                                }
                            }
                        )
                    }
                }
            }
        }
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(R.string.viewer_comment_delete_title),
            message = stringResource(R.string.viewer_comment_delete_body),
            confirmLabel = stringResource(R.string.viewer_comment_delete),
            onConfirm = {
                confirmDelete = false
                actions.onDelete(comment)
            },
            onDismiss = { confirmDelete = false }
        )
    }
    if (confirmBlock) {
        ConfirmDialog(
            title = aunString(R.string.viewer_block_user_title, isolate(name)),
            message = stringResource(R.string.viewer_block_user_body),
            confirmLabel = stringResource(R.string.viewer_block),
            onConfirm = {
                confirmBlock = false
                actions.onBlock(comment.author)
            },
            onDismiss = { confirmBlock = false }
        )
    }
}

@Composable
private fun InlineEdit(text: String, onSave: (String) -> Unit, onDone: () -> Unit) {
    var value by rememberSaveable { mutableStateOf(text) }
    HoldsDraft(value != text)
    Column(Modifier.testTag("comment-edit-box")) {
        OutlinedTextField(
            value = value,
            onValueChange = { value = it.take(CommentsViewModel.MAX_LENGTH) },
            maxLines = COMPOSER_LINES,
            modifier = Modifier.fillMaxWidth().testTag("comment-edit-field")
        )
        Row(Modifier.align(Alignment.End)) {
            TextButton(onClick = onDone) { Text(stringResource(R.string.viewer_cancel)) }
            TextButton(onClick = {
                onSave(value)
                onDone()
            }, enabled = value.isNotBlank(), modifier = Modifier.testTag("comment-edit-save")) {
                Text(stringResource(R.string.viewer_save_edit))
            }
        }
    }
}

/** The comment that is being answered. */
private data class ReplyTarget(val id: String, val name: String) {
    companion object {
        val Saver = listSaver<ReplyTarget?, String>({ target -> target?.let { listOf(it.id, it.name) }.orEmpty() }) { saved ->
            if (saved.isEmpty()) null else ReplyTarget(saved[0], saved[1])
        }
    }
}

@Composable
private fun Composer(
    state: CommentsState,
    replyTo: ReplyTarget?,
    identity: ComposerIdentity?,
    onCancelReply: () -> Unit,
    actions: CommentsActions,
    onSent: () -> Unit
) {
    var text by rememberSaveable { mutableStateOf("") }
    HoldsDraft(text.isNotBlank())
    val focus = LocalFocusManager.current
    // What was typed stays until it is posted
    var posted by remember { mutableIntStateOf(state.posted) }
    LaunchedEffect(state.posted) {
        if (state.posted == posted) return@LaunchedEffect
        posted = state.posted
        text = ""
        focus.clearFocus()
        onSent()
    }
    Column(Modifier.padding(horizontal = FanousTokens.Spacing.md, vertical = FanousTokens.Spacing.sm)) {
        when {
            !state.canWrite -> Unit
            !state.signedIn -> FanousButton(
                stringResource(R.string.viewer_comments_sign_in),
                onClick = actions.onSignIn,
                modifier = Modifier.fillMaxWidth().testTag("comments-sign-in")
            )
            else -> {
                if (replyTo != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            aunString(R.string.viewer_replying_to, isolate(replyTo.name)),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onCancelReply) {
                            Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.viewer_cancel))
                        }
                    }
                }
                if (state.tooOften) {
                    Text(
                        stringResource(R.string.viewer_error_slow_down),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .padding(bottom = FanousTokens.Spacing.sm)
                            .semantics { liveRegion = LiveRegionMode.Polite }
                            .testTag("comment-too-often")
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
                    identity?.let { ComposerAvatar(it) }
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it.take(CommentsViewModel.MAX_LENGTH) },
                        placeholder = {
                            Text(
                                stringResource(
                                    if (replyTo !=
                                        null
                                    ) {
                                        R.string.viewer_reply_hint
                                    } else {
                                        R.string.viewer_comment_hint
                                    }
                                )
                            )
                        },
                        maxLines = COMPOSER_LINES,
                        readOnly = state.posting,
                        modifier = Modifier.weight(1f).testTag("comment-field")
                    )
                    IconButton(
                        onClick = { actions.onPost(text, replyTo?.id) },
                        enabled = text.isNotBlank() && !state.posting,
                        modifier = Modifier.testTag("comment-send")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.viewer_send))
                    }
                }
            }
        }
    }
}

/**
 * Who a comment, reply or post goes under: the identity chosen in the account menu's "Acting as" (your profile or a
 * channel you manage). Composers show only its avatar, never a picker of their own.
 */
data class ComposerIdentity(val name: String, val avatarUrl: String?)

/** The acting identity's picture (or initial) beside a composer; screen readers read the identity's name. */
@Composable
fun ComposerAvatar(identity: ComposerIdentity, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(AVATAR.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer)
            .semantics { contentDescription = identity.name }
            .testTag("comment-identity"),
        contentAlignment = Alignment.Center
    ) {
        val photo = identity.avatarUrl?.takeIf { it.isNotBlank() }
        if (photo != null) {
            AsyncImage(model = photo, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        } else {
            Text(
                avatarInitial(identity.name),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}

private const val SHEET_HEIGHT = 0.85f
private const val AVATAR = 36
private const val AVATAR_SMALL = 28
private const val REPLY_INDENT = 64
private const val COMPOSER_LINES = 4
