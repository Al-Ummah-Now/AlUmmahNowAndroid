package net.alummahnow.feature.studio.live

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.sp
import net.alummahnow.core.bridge.studio.LiveChatLine
import net.alummahnow.design.components.FanousMaterialKind
import net.alummahnow.design.components.fanousMaterial
import net.alummahnow.design.format.avatarInitial
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.feature.studio.R

@Composable
private fun ChatLine(
    line: LiveChatLine,
    nameColor: Color,
    textColor: Color,
    modifier: Modifier = Modifier,
    avatarColor: Color = FanousTokens.NightSurfaceHigh
) {
    val name = line.localizedAuthor(currentLocale().language)
    // The circle grows with the letters in it
    val avatar = with(LocalDensity.current) { max(28.dp, 24.sp.toDp()) }
    Row(modifier.semantics(mergeDescendants = true) { }, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Box(
            Modifier.size(avatar).clip(CircleShape).background(avatarColor).clearAndSetSemantics { },
            contentAlignment = Alignment.Center
        ) { Text(avatarInitial(name), color = textColor, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold) }
        Column {
            Text(name, color = nameColor, fontSize = 13.sp, lineHeight = 18.sp)
            Text(line.text, color = textColor, fontSize = 15.sp, lineHeight = 22.sp)
        }
    }
}

/** The last messages over the picture. */
@Composable
internal fun ChatBubbles(lines: List<LiveChatLine>, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        lines.takeLast(BUBBLES).forEach { line ->
            ChatLine(
                line,
                GlassInkMuted,
                GlassInk,
                Modifier
                    .clip(RoundedCornerShape(FanousTokens.Radius.lg))
                    .background(FanousTokens.Night.copy(alpha = 0.8f))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }
    }
}

/** The whole chat, with the field to write to viewers. [onClose] is for the panel that covers the picture on a phone. */
@Composable
internal fun ChatCard(state: LiveSessionState, actions: GoLiveActions, modifier: Modifier = Modifier, onClose: (() -> Unit)? = null) {
    val f = LocalFanous.current
    val list = rememberLazyListState()
    // The newest stays in sight, unless the creator scrolled up to read
    LaunchedEffect(state.chat.lastOrNull()?.id) {
        val last = state.chat.lastIndex
        val seen = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: last
        if (last >= 0 && last - seen <= NEAR_END) list.scrollToItem(last)
    }
    Column(
        modifier.fanousMaterial(FanousMaterialKind.Card, LiveCardShape).padding(16.dp).testTag("live-chat"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.studio_live_chat_switch),
                Modifier.weight(1f).semantics { heading() },
                color = f.colors.textPrimary.color,
                fontSize = 17.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight.SemiBold
            )
            if (onClose != null) {
                GlassIconButton(
                    Icons.Outlined.Close,
                    stringResource(R.string.studio_live_close),
                    onClose,
                    Modifier.testTag("live-chat-close"),
                    fill = Color.Transparent,
                    ink = f.colors.textPrimary.color
                )
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (state.chat.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.studio_live_chat_empty),
                        color = f.colors.textSecondary.color,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            items(state.chat, key = { it.id }) {
                ChatLine(
                    it,
                    f.colors.textSecondary.color,
                    f.colors.textPrimary.color,
                    avatarColor = f.colors.textPrimary.color.copy(alpha = 0.16f)
                )
            }
        }
        state.chatProblem?.let { LiveProblemText(stringResource(it.text())) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val write = stringResource(R.string.studio_live_chat_write)
            LiveTextField(
                state.chatText,
                actions.onChatText,
                write,
                Modifier.weight(1f).testTag("live-chat-field"),
                hint = write,
                imeAction = ImeAction.Send,
                onImeAction = actions.onSendChat
            )
            val send = stringResource(R.string.studio_live_chat_send)
            val canSend = state.chatText.isNotBlank() && !state.isSendingChat
            Box(
                Modifier
                    .size(48.dp)
                    .fanousMaterial(FanousMaterialKind.Primary, RoundedCornerShape(FanousTokens.Radius.lg))
                    .clip(RoundedCornerShape(FanousTokens.Radius.lg))
                    .clickable(enabled = canSend, role = Role.Button, onClick = actions.onSendChat)
                    .semantics { contentDescription = send }
                    .testTag("live-chat-send"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.AutoMirrored.Outlined.Send,
                    contentDescription = null,
                    tint = f.colors.onPrimary.color,
                    modifier = Modifier.size(22.dp).alpha(if (canSend) 1f else 0.6f)
                )
            }
        }
    }
}

private const val BUBBLES = 3
private const val NEAR_END = 3
