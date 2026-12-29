package net.alummahnow.feature.collaborations

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Duration
import java.time.Instant
import net.alummahnow.core.bridge.studio.Collaboration
import net.alummahnow.core.bridge.studio.CollaborationChannel
import net.alummahnow.core.bridge.studio.CollaborationPreview
import net.alummahnow.core.bridge.studio.CollaborationsView
import net.alummahnow.design.components.ChannelAvatar
import net.alummahnow.design.components.ConfirmDialog
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FanousCard
import net.alummahnow.design.components.FanousMaterialKind
import net.alummahnow.design.components.LanternLoader
import net.alummahnow.design.components.NotificationCountBadge
import net.alummahnow.design.components.Thumbnail
import net.alummahnow.design.components.fanousMaterial
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.LocalNowMs
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.numberLabel
import net.alummahnow.design.format.ownDirection
import net.alummahnow.design.format.shortDateLabel
import net.alummahnow.design.format.shortDateTimeLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

class CollaborationsActions(
    val onView: (CollaborationsView) -> Unit,
    val onRetry: () -> Unit,
    val onLoadMore: () -> Unit,
    val onOpen: (Collaboration) -> Unit,
    val onClose: () -> Unit,
    val onAccept: (Collaboration) -> Unit,
    val onDecline: (Collaboration, Boolean) -> Unit,
    val onLeave: (Collaboration) -> Unit,
    /** Opens the numbers of a joined video whose channel shares them. */
    val onAnalytics: (Collaboration) -> Unit
)

@Composable
fun CollaborationsRoute(viewModel: CollaborationsViewModel, onAnalytics: (Collaboration) -> Unit, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    CollaborationsScreen(
        state,
        CollaborationsActions(
            onView = viewModel::show,
            onRetry = viewModel::load,
            onLoadMore = viewModel::loadMore,
            onOpen = viewModel::open,
            onClose = viewModel::close,
            onAccept = viewModel::accept,
            onDecline = viewModel::decline,
            onLeave = viewModel::leave,
            onAnalytics = onAnalytics
        ),
        modifier
    )
}

/** Content > Collaborations: the invitations waiting for the channel, and the videos it joined. */
@Composable
fun CollaborationsScreen(
    state: CollaborationsUiState,
    actions: CollaborationsActions,
    modifier: Modifier = Modifier,
    player: @Composable (CollaborationPreview, Map<String, String>) -> Unit = { preview, captions -> PreviewPlayer(preview, captions) }
) {
    val language = currentLocale().language
    var declining by remember { mutableStateOf<Collaboration?>(null) }
    var leaving by remember { mutableStateOf<Collaboration?>(null) }
    val card = CardActions(
        actions.onOpen,
        actions.onAccept,
        onDecline = { declining = it },
        onLeave = { leaving = it },
        onAnalytics = actions.onAnalytics
    )
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 900.dp).fillMaxSize().testTag("collaborations"),
            contentPadding = PaddingValues(FanousTokens.Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg)
        ) {
            item(key = "views") { Views(state, actions.onView) }
            state.notice?.let { notice ->
                item(key = "notice") {
                    val title = notice.about?.item?.localizedTitle(language).orEmpty()
                    Notice(aunString(notice.text, isolate(title)), notice.isError)
                }
            }
            when {
                state.status == CollaborationsUiState.Status.LOADING -> item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) { LanternLoader() }
                }
                state.status == CollaborationsUiState.Status.FAILED -> item(key = "failed") { LoadFailure(actions.onRetry) }
                state.items.isEmpty() -> item(key = "empty") { Empty(state.view) }
                else -> {
                    if (state.view == CollaborationsView.INVITATIONS) {
                        item(key = "help") { Help(stringResource(R.string.collab_invitations_help)) }
                    }
                    items(state.items, key = { it.id }) { CollaborationCard(it, state.view, isBusy = state.busy != null, card) }
                    if (state.cursor != null) {
                        item(key = "more") {
                            FanousButton(
                                stringResource(R.string.collab_load_more),
                                actions.onLoadMore,
                                Modifier.testTag("collab-more"),
                                enabled = !state.isLoadingMore
                            )
                        }
                    }
                }
            }
        }
    }
    state.opened?.takeIf { declining == null }?.let { PreviewSheet(it, state, actions, onDecline = { declining = it }, player) }
    declining?.let { item ->
        DeclineDialog(
            item,
            onDecline = { refuse ->
                declining = null
                actions.onDecline(item, refuse)
            },
            onDismiss = { declining = null }
        )
    }
    leaving?.let { item ->
        ConfirmDialog(
            title = stringResource(R.string.collab_leave_title),
            message = aunString(
                R.string.collab_leave_body,
                isolate(item.item?.localizedTitle(language).orEmpty()),
                isolate(item.ownerChannel.label(language))
            ),
            confirmLabel = stringResource(R.string.collab_leave),
            onConfirm = {
                leaving = null
                actions.onLeave(item)
            },
            onDismiss = { leaving = null }
        )
    }
}

@Composable
private fun Views(state: CollaborationsUiState, onView: (CollaborationsView) -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        CollaborationsView.entries.forEach { view ->
            val isInvitations = view == CollaborationsView.INVITATIONS
            ViewChip(
                stringResource(if (isInvitations) R.string.collab_invitations else R.string.collab_joined),
                count = if (isInvitations) state.waiting else 0,
                isSelected = view == state.view,
                onClick = { onView(view) },
                modifier = Modifier.testTag("collab-view-" + view.apiValue)
            )
        }
    }
}

/** A chip with the number of invitations that wait. */
@Composable
private fun ViewChip(text: String, count: Int, isSelected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val theme = LocalFanous.current
    val surface = if (isSelected) {
        Modifier.fanousMaterial(FanousMaterialKind.Primary, CircleShape)
    } else {
        Modifier.border(1.dp, theme.colors.outline.color, CircleShape)
    }
    Row(
        modifier.heightIn(min = 48.dp).then(surface).clip(CircleShape).clickable(role = Role.Tab, onClick = onClick)
            .semantics { selected = isSelected }.padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        Text(
            text,
            color = (if (isSelected) theme.colors.onPrimary else theme.colors.textPrimary).color,
            style = MaterialTheme.typography.labelLarge
        )
        if (count > 0) NotificationCountBadge(numberLabel(count.toLong()), textModifier = Modifier.testTag("collab-waiting"))
    }
}

private class CardActions(
    val onOpen: (Collaboration) -> Unit,
    val onAccept: (Collaboration) -> Unit,
    val onDecline: (Collaboration) -> Unit,
    val onLeave: (Collaboration) -> Unit,
    val onAnalytics: (Collaboration) -> Unit
)

@Composable
private fun CollaborationCard(item: Collaboration, view: CollaborationsView, isBusy: Boolean, actions: CardActions) {
    FanousCard(Modifier.fillMaxWidth().testTag("collaboration-" + item.id)) {
        BoxWithConstraints {
            if (maxWidth >= SIDE_BY_SIDE) {
                Row(horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg)) {
                    Picture(item, view, actions.onOpen, Modifier.width(230.dp))
                    Column(Modifier.weight(1f)) {
                        About(item, view)
                        Row(
                            Modifier.fillMaxWidth().padding(top = FanousTokens.Spacing.sm),
                            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md, Alignment.End)
                        ) { Buttons(item, view, isBusy, actions, Modifier) }
                    }
                }
            } else {
                Column {
                    Picture(item, view, actions.onOpen)
                    About(item, view, Modifier.padding(top = FanousTokens.Spacing.md))
                    Row(
                        Modifier.fillMaxWidth().padding(top = FanousTokens.Spacing.md),
                        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
                    ) { Buttons(item, view, isBusy, actions, Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun Picture(item: Collaboration, view: CollaborationsView, onOpen: (Collaboration) -> Unit, modifier: Modifier = Modifier) {
    val video = item.item
    val duration = video?.durationSeconds?.takeIf { it > 0 }?.toLong()
    if (video == null || view != CollaborationsView.INVITATIONS) {
        Thumbnail(video?.thumbnailUrl, duration, modifier)
        return
    }
    val title = video.localizedTitle(currentLocale().language)
    val watch = stringResource(R.string.collab_preview) + ": " + isolate(title)
    Box(
        modifier.clip(MaterialTheme.shapes.medium).clickable(role = Role.Button) { onOpen(item) }
            .semantics { contentDescription = watch }.testTag("collab-open-" + item.id)
    ) {
        Thumbnail(video.thumbnailUrl, duration)
        Row(
            Modifier.align(Alignment.BottomStart).padding(FanousTokens.Spacing.sm)
                .background(Color.Black.copy(alpha = PILL), CircleShape)
                .padding(horizontal = 10.dp, vertical = 5.dp).clearAndSetSemantics { },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
            Text(stringResource(R.string.collab_watch_first), color = Color.White, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun About(item: Collaboration, view: CollaborationsView, modifier: Modifier = Modifier) {
    val video = item.item
    Column(modifier, verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
        if (video == null) {
            Help(stringResource(R.string.collab_no_item))
        } else {
            Text(
                video.localizedTitle(currentLocale().language),
                Modifier.fillMaxWidth().semantics { heading() },
                style = MaterialTheme.typography.titleMedium.ownDirection(),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        val isInvitation = view == CollaborationsView.INVITATIONS
        OwnerLine(item.ownerChannel, if (isInvitation) R.string.collab_invited_by else R.string.collab_owned_by)
        val premiere = video?.scheduledFor?.takeIf { isAhead(it) }?.let { shortDateTimeLabel(it) }
        if (premiere != null) Help(aunString(R.string.collab_premieres, isolate(premiere)))
        if (isInvitation) {
            item.expiresAt?.let { Expires(it) }
        } else {
            shortDateLabel(video?.publishedAt)?.let { Help(it) }
        }
    }
}

@Composable
private fun Expires(at: String) {
    val end = AunFormat.parseInstant(at) ?: return
    val days = Duration.between(Instant.ofEpochMilli(LocalNowMs.current()), end).toDays().toInt()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(
            Icons.Outlined.Schedule,
            contentDescription = null,
            tint = LocalFanous.current.colors.textSecondary.color,
            modifier = Modifier.size(16.dp)
        )
        Help(if (days > 0) aunPlural(R.plurals.collab_expires_in, days, days) else stringResource(R.string.collab_expires_today))
    }
}

@Composable
private fun isAhead(iso: String): Boolean =
    AunFormat.parseInstant(iso)?.isAfter(Instant.ofEpochMilli(LocalNowMs.current())) == true

/** "{channel} invited you" beside the channel's picture: a long name is cut, never the words around it. */
@Composable
internal fun OwnerLine(channel: CollaborationChannel, template: Int) {
    val name = channel.label(currentLocale().language)
    val sentence = aunString(template, isolate(name))
    val parts = stringResource(template).split(PLACEHOLDER)
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = sentence },
        verticalAlignment = Alignment.CenterVertically
    ) {
        ChannelAvatar(channel.avatarUrl, name, Modifier.padding(end = FanousTokens.Spacing.sm), size = 28.dp)
        val style = MaterialTheme.typography.bodyMedium
        parts.first().takeIf { it.isNotBlank() }?.let { Text(it.trim() + "\u00A0", style = style, maxLines = 1, softWrap = false) }
        Text(name, Modifier.weight(1f, fill = false), style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
        parts.getOrNull(1)?.takeIf { it.isNotBlank() }?.let {
            Text("\u00A0" + it.trim(), style = style, maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun Buttons(item: Collaboration, view: CollaborationsView, isBusy: Boolean, actions: CardActions, width: Modifier) {
    when {
        view == CollaborationsView.INVITATIONS && item.canAnswer ->
            AnswerButtons(item, isBusy, onAccept = { actions.onAccept(item) }, onDecline = { actions.onDecline(item) }, width)
        view == CollaborationsView.INVITATIONS -> Help(stringResource(R.string.collab_owner_decides))
        item.canAnswer -> {
            if (item.showsAnalytics) {
                FanousButton(
                    stringResource(R.string.collab_analytics),
                    { actions.onAnalytics(item) },
                    width.heightIn(min = 48.dp).testTag("collab-numbers-" + item.id),
                    icon = Icons.Outlined.Insights
                )
            }
            FanousButton(
                stringResource(R.string.collab_leave),
                { actions.onLeave(item) },
                width.heightIn(min = 48.dp).testTag("collab-leave-" + item.id),
                icon = Icons.AutoMirrored.Outlined.Logout,
                enabled = !isBusy
            )
        }
    }
}

@Composable
internal fun AnswerButtons(item: Collaboration, isBusy: Boolean, onAccept: () -> Unit, onDecline: () -> Unit, width: Modifier) {
    FanousButton(
        stringResource(R.string.collab_decline),
        onDecline,
        width.heightIn(min = 48.dp).testTag("collab-decline-" + item.id),
        enabled = !isBusy
    )
    FanousButton(
        stringResource(R.string.collab_accept),
        onAccept,
        width.heightIn(min = 48.dp).testTag("collab-accept-" + item.id),
        kind = FanousButtonKind.Primary,
        enabled = !isBusy && item.item != null
    )
}

@Composable
private fun Empty(view: CollaborationsView) {
    val isInvitations = view == CollaborationsView.INVITATIONS
    FanousCard(Modifier.fillMaxWidth().testTag("collab-empty")) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = FanousTokens.Spacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
        ) {
            Icon(
                Icons.Outlined.Group,
                contentDescription = null,
                tint = LocalFanous.current.colors.textSecondary.color,
                modifier = Modifier.size(32.dp)
            )
            Text(
                stringResource(if (isInvitations) R.string.collab_no_invitations else R.string.collab_no_joined),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                textAlign = TextAlign.Center
            )
            Text(
                stringResource(if (isInvitations) R.string.collab_no_invitations_help else R.string.collab_no_joined_help),
                color = LocalFanous.current.colors.textSecondary.color,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center
            )
        }
    }
}

private const val PLACEHOLDER = "%1\$s"
private const val PILL = 0.8f

/** From here the picture stands beside the text. */
private val SIDE_BY_SIDE = 560.dp
