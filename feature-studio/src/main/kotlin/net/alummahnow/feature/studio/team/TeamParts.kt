package net.alummahnow.feature.studio.team

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import net.alummahnow.core.bridge.studio.ChannelRole
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FanousCard
import net.alummahnow.design.components.FanousHeaderBar
import net.alummahnow.design.components.FanousHeaderButton
import net.alummahnow.design.components.FanousHeaderTitle
import net.alummahnow.design.components.FanousMaterialKind
import net.alummahnow.design.components.fanousMaterial
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.feature.studio.R

/** A page over Studio: its title with a way back, then its cards in one readable column. */
@Composable
internal fun TeamPage(title: String, onBack: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxSize().fanousMaterial(FanousMaterialKind.Page, RectangleShape)) {
        FanousHeaderBar {
            FanousHeaderButton(
                onClick = onBack,
                contentDescription = stringResource(R.string.studio_back_cd),
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                outlined = false,
                modifier = Modifier.testTag("team-back")
            )
            FanousHeaderTitle(title, Modifier.weight(1f), large = true)
        }
        Box(
            Modifier.weight(1f).fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                Modifier.widthIn(max = 820.dp).fillMaxWidth().padding(FanousTokens.Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg),
                content = content
            )
        }
    }
}

/** A card's title and its rows. */
@Composable
internal fun TeamCard(title: String, tag: String, content: @Composable ColumnScope.() -> Unit) {
    FanousCard(Modifier.fillMaxWidth().testTag(tag)) {
        Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            content()
        }
    }
}

@Composable
internal fun SecondaryText(text: String, modifier: Modifier = Modifier, small: Boolean = false) {
    val style = if (small) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium
    Text(text, modifier, color = LocalFanous.current.colors.textSecondary.color, style = style)
}

/** What the server said about a change, under the control that asked for it and read out by TalkBack. */
@Composable
internal fun TeamNotice(text: String, isError: Boolean, tag: String) {
    val colors = LocalFanous.current.colors
    val color = (if (isError) colors.errorText else colors.successText).color
    Row(
        Modifier.fillMaxWidth().testTag(tag).semantics(mergeDescendants = true) {
            liveRegion = if (isError) LiveRegionMode.Assertive else LiveRegionMode.Polite
        },
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        val icon = if (isError) Icons.Outlined.ErrorOutline else Icons.Outlined.CheckCircle
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
        Text(text, Modifier.weight(1f), color = color, style = MaterialTheme.typography.bodyMedium)
    }
}

/** A row's text with its controls beside it, or together under it when the width or the text size leaves no room. */
@Composable
internal fun TeamRow(main: @Composable () -> Unit, controls: @Composable () -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.padding(end = FanousTokens.Spacing.md)) { main() }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
            itemVerticalAlignment = Alignment.CenterVertically
        ) { controls() }
    }
}

@Composable
internal fun RoleBadge(role: ChannelRole) {
    val colors = LocalFanous.current.colors
    Text(
        stringResource(teamRole(role)),
        color = colors.textSecondary.color,
        style = MaterialTheme.typography.labelMedium,
        modifier = Modifier
            .border(1.dp, LocalFanous.current.parts.formInputBorder.color, RoundedCornerShape(FanousTokens.Radius.md))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    )
}

/** A role to choose: the roles this person may give, by name. */
@Composable
internal fun RoleMenu(
    label: String,
    roles: List<ChannelRole>,
    role: ChannelRole,
    tag: String,
    onChoose: (ChannelRole) -> Unit,
    enabled: Boolean = true
) {
    var open by remember { mutableStateOf(false) }
    val name = stringResource(teamRole(role))
    val shape = RoundedCornerShape(FanousTokens.Radius.lg)
    val parts = LocalFanous.current.parts
    Box {
        Row(
            Modifier
                .clip(shape)
                .border(1.dp, parts.formInputBorder.color, shape)
                .clickable(enabled = enabled, role = Role.DropdownList) { open = true }
                .semantics(mergeDescendants = true) {
                    contentDescription = label
                    stateDescription = name
                }
                .testTag(tag)
                .heightIn(min = 48.dp)
                .padding(start = FanousTokens.Spacing.md, end = FanousTokens.Spacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(name, color = parts.formInputText.color, style = MaterialTheme.typography.bodyMedium)
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = parts.formInputText.color)
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            // The card under it has the same colour in light mode: the edge tells them apart.
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            roles.forEach { choice ->
                DropdownMenuItem(
                    text = { Text(stringResource(teamRole(choice))) },
                    onClick = {
                        open = false
                        onChoose(choice)
                    },
                    trailingIcon = if (choice == role) ({ Icon(Icons.Filled.Check, contentDescription = null) }) else null,
                    modifier = Modifier.semantics { selected = choice == role }.testTag("$tag-${choice.apiValue}")
                )
            }
        }
    }
}

@Composable
internal fun TeamLoading(text: String) {
    Row(
        Modifier.semantics(mergeDescendants = true) { }.testTag("team-loading"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        SecondaryText(text)
    }
}

/** A failed read: what happened, and Try again. */
@Composable
internal fun TeamLoadFailure(text: String, onRetry: () -> Unit) {
    TeamNotice(text, isError = true, tag = "team-load-error")
    FanousButton(
        stringResource(DesignR.string.aun_retry),
        onRetry,
        Modifier.heightIn(min = 48.dp).testTag("team-retry"),
        kind = FanousButtonKind.Primary
    )
}
