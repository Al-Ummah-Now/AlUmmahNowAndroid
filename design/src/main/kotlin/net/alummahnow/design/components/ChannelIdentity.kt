package net.alummahnow.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import net.alummahnow.design.R
import net.alummahnow.design.format.avatarInitial
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

/**
 * A channel's round logo, as the website's watch page draws it: the logo, or with none the name's first letter on the
 * raised surface (never a stock silhouette). [contentDescription] is null when the name next to it already says it.
 */
@Composable
fun ChannelAvatar(
    url: String?,
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    contentDescription: String? = null,
    /** How much of the start another picture lies over: the letter stands in the rest. */
    covered: Dp = 0.dp
) {
    val f = LocalFanous.current
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(f.colors.surfaceRaised.color)
            .border(1.dp, f.colors.divider.color.copy(alpha = AVATAR_RING_ALPHA), CircleShape)
            .then(if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription } else Modifier)
            .testTag("channel-avatar"),
        contentAlignment = Alignment.Center
    ) {
        if (url.isNullOrBlank()) {
            Text(
                avatarInitial(name),
                color = f.colors.textSecondary.color,
                fontSize = (size.value * INITIAL_SCALE).sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = covered).testTag("channel-avatar-letter")
            )
        } else {
            AsyncImage(url, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        }
    }
}

/** The scholar / institution badge after a channel name (the website's `VerifiedBadge`), read as "Verified". */
@Composable
fun VerifiedBadge(modifier: Modifier = Modifier, size: Dp = 16.dp) {
    Icon(
        Icons.Filled.Verified,
        contentDescription = stringResource(R.string.aun_verified),
        tint = LocalFanous.current.colors.verifiedIcon.color,
        modifier = modifier.size(size).testTag("verified-badge")
    )
}

/**
 * One of the watch page's action buttons (`.watch-actions` on the website): a 36dp pill filled with a faint tint of the
 * text colour, icon then label. [active] (liked, saved) draws the content in the primary colour, as `aria-pressed` does
 * on the web. Without a [label] it is a round icon button, read by [contentDescription].
 *
 * In a [FittingActionRow] short of room a [collapsible] pill (one whose label names the action: Share, Save) drops the
 * word and keeps the icon, read by its label, as the website's `.wa-label` does; a count (Like) stays and, in
 * [ActionRowFit.TIGHT], loses some padding.
 */
@Composable
fun WatchActionPill(
    icon: ImageVector,
    label: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    enabled: Boolean = true,
    contentDescription: String? = null,
    collapsible: Boolean = false
) {
    val fit = LocalActionRowFit.current
    val iconOnly = label == null || (collapsible && fit != ActionRowFit.FULL)
    val shown = label.takeUnless { iconOnly }
    val description = contentDescription ?: label.takeIf { iconOnly }
    val f = LocalFanous.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val base = f.colors.textPrimary.color
    val fill = when {
        !enabled -> f.parts.buttonSecondaryDisabledBg.color
        pressed -> base.copy(alpha = PILL_PRESSED_ALPHA)
        else -> base.copy(alpha = PILL_ALPHA)
    }
    val ink = when {
        !enabled -> f.parts.buttonSecondaryDisabledText.color
        active -> f.colors.link.color.takeUnless { f.dark } ?: f.colors.primary.color
        else -> base
    }
    Row(
        modifier
            .heightIn(min = PILL_HEIGHT)
            .then(if (iconOnly) Modifier.widthIn(min = PILL_HEIGHT) else Modifier)
            .clip(CircleShape)
            .background(fill)
            .border(1.dp, f.colors.divider.color, CircleShape)
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .then(if (description != null) Modifier.semantics { this.contentDescription = description } else Modifier)
            .padding(
                horizontal = when {
                    iconOnly -> 0.dp
                    fit == ActionRowFit.TIGHT -> TIGHT_PADDING
                    else -> PILL_PADDING
                }
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
    ) {
        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(18.dp))
        if (shown != null) {
            Text(shown, color = ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
        }
    }
}

private val PILL_HEIGHT = 36.dp
private val PILL_PADDING = 14.dp
private val TIGHT_PADDING = 10.dp
private const val PILL_ALPHA = 0.09f
private const val PILL_PRESSED_ALPHA = 0.16f
private const val AVATAR_RING_ALPHA = 0.7f
private const val INITIAL_SCALE = 0.45f
