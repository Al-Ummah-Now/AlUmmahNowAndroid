package net.alummahnow.feature.viewer.subscriptions

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.HowToReg
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.alummahnow.core.bridge.viewer.SubscribedChannel
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousMaterialKind
import net.alummahnow.design.components.fanousMaterial
import net.alummahnow.design.components.focusRing
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.listLabel
import net.alummahnow.design.format.relativeTimeLabel
import net.alummahnow.design.format.subscribersLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.feature.viewer.R

/** Every line is as high as the style says, whatever its letters: a card with Arabic is as high as one without. */
private val EVEN = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

/*
 * The whole card or row opens the channel. For a finger that is its surface; for a keyboard, a remote and a screen reader
 * it is the part beside the button, so that the button is never inside another one and both can be reached.
 */

/** As a card: its lines keep their place when one is missing, so the cards of a row are equally high. */
@Composable
internal fun ChannelCard(channel: SubscribedChannel, busy: Boolean, onOpen: () -> Unit, onUnsubscribe: () -> Unit, focus: Modifier) {
    val shape = MaterialTheme.shapes.large
    Column(
        Modifier
            .fillMaxWidth()
            .opensOnTap(onOpen)
            .fanousMaterial(FanousMaterialKind.Card, shape)
            .padding(FanousTokens.Spacing.sm)
            .testTag("subscription-item"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        val subscribers = channel.subscribers()
        Column(
            focus
                .fillMaxWidth()
                .focusRing(shape)
                .opens(listOfNotNull(channel.spokenName(), subscribers), onOpen)
                .padding(FanousTokens.Spacing.xs),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)
        ) {
            SubscribedAvatar(channel, 88.dp, MaterialTheme.colorScheme.surfaceContainer)
            Text(
                channel.shownName(),
                Modifier.padding(top = FanousTokens.Spacing.sm).heightIn(min = nameHeight()),
                style = MaterialTheme.typography.titleSmall.copy(lineHeightStyle = EVEN),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Muted(subscribers.orEmpty())
        }
        FanousButton(
            stringResource(R.string.viewer_subscribed),
            onUnsubscribe,
            Modifier.focusRing(CircleShape).unsubscribes(channel),
            icon = Icons.Outlined.HowToReg,
            enabled = !busy
        )
    }
}

/** Room for two lines in any script; Arabic ones stand a little higher than `minLines` counts */
@Composable
private fun nameHeight() = with(LocalDensity.current) { (MaterialTheme.typography.titleSmall.lineHeight * 2).toDp() } + 4.dp

/** As a row, with the handle and the newest video too. On a phone the button is its icon. */
@Composable
internal fun ChannelLine(
    channel: SubscribedChannel,
    wide: Boolean,
    busy: Boolean,
    onOpen: () -> Unit,
    onUnsubscribe: () -> Unit,
    focus: Modifier
) {
    val shape = MaterialTheme.shapes.large
    Row(
        Modifier
            .fillMaxWidth()
            .opensOnTap(onOpen)
            .fanousMaterial(FanousMaterialKind.Card, shape)
            .padding(FanousTokens.Spacing.sm)
            .testTag("subscription-item"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        val subscribers = channel.subscribers()
        val latest = relativeTimeLabel(channel.latestVideoAt)?.let {
            aunString(if (channel.hasNew) R.string.subs_new_video else R.string.subs_latest_video, it)
        }
        Row(
            focus
                .weight(1f)
                .focusRing(shape)
                .opens(listOfNotNull(channel.spokenName(), subscribers, latest), onOpen)
                .padding(FanousTokens.Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
        ) {
            SubscribedAvatar(channel, 56.dp, MaterialTheme.colorScheme.surfaceContainer)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    channel.shownName(),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                channel.handleLabel?.let { Muted(isolate(it)) }
                subscribers?.let { Muted(it) }
                latest?.let { Muted(it) }
            }
        }
        if (wide) {
            FanousButton(
                stringResource(R.string.viewer_subscribed),
                onUnsubscribe,
                Modifier.focusRing(CircleShape).unsubscribes(channel),
                icon = Icons.Outlined.HowToReg,
                enabled = !busy
            )
        } else {
            IconButton(
                onUnsubscribe,
                Modifier
                    .focusRing(CircleShape)
                    .unsubscribes(channel)
                    .border(1.dp, LocalFanous.current.parts.buttonSecondaryBorder.color, CircleShape),
                enabled = !busy
            ) { Icon(Icons.Outlined.HowToReg, contentDescription = null) }
        }
    }
}

/** The subscriber count; none is never shown as zero. */
@Composable
private fun SubscribedChannel.subscribers(): String? = subscriberCount.takeIf { it > 0 }?.let { subscribersLabel(it) }

@Composable
private fun Muted(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall.copy(lineHeightStyle = EVEN),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun Modifier.opensOnTap(onOpen: () -> Unit): Modifier {
    val open by rememberUpdatedState(onOpen)
    return pointerInput(Unit) { detectTapGestures { open() } }
}

@Composable
private fun Modifier.opens(spoken: List<String>, onOpen: () -> Unit): Modifier {
    val label = listLabel(spoken)
    return clickable(onClick = onOpen).clearAndSetSemantics {
        contentDescription = label
        role = Role.Button
        testTag = "subscription-open"
        onClick {
            onOpen()
            true
        }
    }
}

@Composable
private fun Modifier.unsubscribes(channel: SubscribedChannel): Modifier {
    val label = aunString(R.string.subs_unsubscribe_from, isolate(channel.shownName()))
    return semantics { contentDescription = label }.testTag("subscription-unsubscribe")
}

@Composable
private fun Modifier.placeholder(first: Boolean): Modifier {
    val loading = stringResource(DesignR.string.aun_loading)
    return fanousMaterial(FanousMaterialKind.Card, MaterialTheme.shapes.large).clearAndSetSemantics {
        // Said once, not for every card
        if (first) contentDescription = loading
        testTag = "subscriptions-placeholder"
    }
}

@Composable
private fun Bar(width: Int) =
    Box(Modifier.width(width.dp).height(12.dp).background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.small))

@Composable
internal fun CardPlaceholder(first: Boolean) {
    Column(
        Modifier.fillMaxWidth().placeholder(first).padding(FanousTokens.Spacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
    ) {
        Box(Modifier.size(88.dp).background(MaterialTheme.colorScheme.surfaceVariant, CircleShape))
        Bar(96)
        Bar(64)
        Box(Modifier.size(112.dp, 44.dp).background(MaterialTheme.colorScheme.surfaceVariant, CircleShape))
    }
}

@Composable
internal fun LinePlaceholder(first: Boolean) {
    Row(
        Modifier.fillMaxWidth().placeholder(first).padding(FanousTokens.Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
    ) {
        Box(Modifier.size(56.dp).background(MaterialTheme.colorScheme.surfaceVariant, CircleShape))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
            Bar(140)
            Bar(90)
        }
        Box(Modifier.size(44.dp).background(MaterialTheme.colorScheme.surfaceVariant, CircleShape))
    }
}
