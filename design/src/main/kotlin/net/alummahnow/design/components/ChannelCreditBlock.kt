package net.alummahnow.design.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.alummahnow.design.R
import net.alummahnow.design.format.creditMore
import net.alummahnow.design.format.creditRest
import net.alummahnow.design.format.creditText
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

/** The one button of a video of several channels: it opens their list, so it never subscribes by itself. */
data class CreditButton(val label: String, val subscribedToAll: Boolean)

/**
 * The channel block of a video of two channels or more, under a playing video: the pictures, the owner's name, and
 * under it "and B" or "and 3 more". The block and its [button] both open the list of channels. Without room for the
 * name beside it (a 320dp phone) the button moves to its own row.
 */
@Composable
fun ChannelCreditBlock(
    channels: List<CreditChannel>,
    button: CreditButton?,
    onOpen: (() -> Unit)?,
    modifier: Modifier = Modifier,
    nameColor: Color = MaterialTheme.colorScheme.onBackground,
    restColor: Color = LocalFanous.current.colors.textMuted.color
) {
    BoxWithConstraints(modifier.fillMaxWidth().testTag("watch-credit")) {
        val pictures = if (maxWidth >= WIDE) PICTURE_WIDE else PICTURE
        val hasBell = maxWidth >= BELL_FROM
        val names: @Composable (Modifier) -> Unit = { CreditNames(channels, pictures, onOpen, nameColor, restColor, it) }
        when {
            button == null || onOpen == null -> names(Modifier.fillMaxWidth())
            maxWidth < NARROW -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                names(Modifier.fillMaxWidth())
                OpenButton(button, onOpen, Modifier.fillMaxWidth())
            }
            else -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                names(Modifier.weight(1f))
                OpenButton(button, onOpen, hasBell = hasBell)
            }
        }
    }
}

@Composable
private fun CreditNames(
    channels: List<CreditChannel>,
    pictures: Dp,
    onOpen: (() -> Unit)?,
    nameColor: Color,
    restColor: Color,
    modifier: Modifier
) {
    val names = channels.map { it.name }
    val all = creditText(names)
    val open = if (onOpen != null) {
        Modifier.clip(MaterialTheme.shapes.small)
            .clickable(onClickLabel = stringResource(R.string.aun_credit_open), role = Role.Button, onClick = onOpen)
    } else {
        Modifier
    }
    Row(
        modifier.then(open).heightIn(min = TOUCH).semantics(mergeDescendants = true) { contentDescription = all }
            .testTag("watch-credit-names"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ChannelStack(channels, pictures)
        Column(Modifier.clearAndSetSemantics {}) {
            Text(
                names.first(),
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
                color = nameColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            CreditSecondLine(names, MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp), restColor)
        }
    }
}

/** "and B" when the name fits whole, else "and 1 more"; three channels or more always say how many. */
@Composable
fun CreditSecondLine(names: List<String>, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    Layout(
        content = {
            Text(creditRest(names), style = style, color = color, maxLines = 1, softWrap = false)
            Text(creditMore(names.size - 1), style = style, color = color, maxLines = 1, softWrap = false)
        },
        modifier = modifier.semantics { testTag = "credit-second-line" }
    ) { (full, more), constraints ->
        val fits = full.maxIntrinsicWidth(Constraints.Infinity) <= constraints.maxWidth
        val line = (if (fits) full else more).measure(Constraints(maxWidth = constraints.maxWidth))
        layout(line.width, line.height) { line.placeRelative(0, 0) }
    }
}

@Composable
private fun OpenButton(button: CreditButton, onOpen: () -> Unit, modifier: Modifier = Modifier, hasBell: Boolean = true) {
    FanousButton(
        button.label,
        onClick = onOpen,
        kind = if (button.subscribedToAll) FanousButtonKind.Secondary else FanousButtonKind.Primary,
        icon = Icons.Outlined.Notifications.takeIf { button.subscribedToAll && hasBell },
        trailingIcon = Icons.Filled.KeyboardArrowDown,
        small = true,
        modifier = modifier.testTag("watch-credit-subscribe")
    )
}

private val PICTURE = 32.dp
private val PICTURE_WIDE = 40.dp
private val TOUCH = 48.dp

/** The room inside the page's margins: of a 360dp phone, and of a tablet. */
private val NARROW = 320.dp
private val WIDE = 560.dp

/** With less, the bell would take its place from the owner's name. */
private val BELL_FROM = 360.dp
