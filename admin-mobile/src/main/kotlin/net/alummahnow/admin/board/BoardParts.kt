package net.alummahnow.admin.board

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.FormatStyle
import kotlinx.coroutines.launch
import net.alummahnow.admin.R
import net.alummahnow.admin.ui.MinTarget
import net.alummahnow.design.components.FanousCard
import net.alummahnow.design.components.FanousCardShape
import net.alummahnow.design.components.FanousChip
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.clockLabel
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.dateLabel
import net.alummahnow.design.format.numberLabel
import net.alummahnow.design.format.percentLabel
import net.alummahnow.design.format.relativeTimeLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

internal val muted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
internal val good: Color @Composable get() = LocalFanous.current.colors.successText.color
internal val bad: Color @Composable get() = LocalFanous.current.colors.errorText.color
internal val gold: Color @Composable get() = MaterialTheme.colorScheme.primary

/** A page's cards: one column on a phone, as many as fit on a wide window. Pulled down, it reads again. */
@Composable
internal fun CardGrid(modifier: Modifier = Modifier, onRefresh: (suspend () -> Unit)? = null, content: LazyStaggeredGridScope.() -> Unit) {
    Refreshable(onRefresh, modifier) {
        LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Adaptive(340.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(FanousTokens.Spacing.lg),
            verticalItemSpacing = FanousTokens.Spacing.lg,
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg),
            content = content
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Refreshable(onRefresh: (suspend () -> Unit)?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    if (onRefresh == null) {
        Box(modifier) { content() }
        return
    }
    val scope = rememberCoroutineScope()
    var isPulled by remember { mutableStateOf(false) }
    PullToRefreshBox(
        isRefreshing = isPulled,
        onRefresh = {
            scope.launch {
                isPulled = true
                try {
                    onRefresh()
                } finally {
                    isPulled = false
                }
            }
        },
        modifier = modifier
    ) { content() }
}

/** A card with its title; with [onClick] the whole card opens the page it counts. */
@Composable
internal fun BoardCard(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val tap = if (onClick == null) Modifier else Modifier.clip(FanousCardShape).clickable(role = Role.Button, onClick = onClick)
    FanousCard(modifier.fillMaxWidth().then(tap)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
            Icon(icon, contentDescription = null, tint = gold, modifier = Modifier.size(20.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).semantics { heading() })
            if (onClick != null) OpenMark()
        }
        Column(
            Modifier.fillMaxWidth().padding(top = FanousTokens.Spacing.md),
            verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
            content = content
        )
    }
}

@Composable
private fun OpenMark() {
    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = muted, modifier = Modifier.size(20.dp))
}

/** A row that opens something: what it is, a detail under it and a count or value at the end. */
@Composable
internal fun BoardRow(
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    icon: ImageVector? = null,
    alert: Boolean = false,
    onClick: (() -> Unit)? = null,
    end: @Composable () -> Unit = {}
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = MinTarget)
            .then(if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick))
            .padding(vertical = FanousTokens.Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = if (alert) bad else muted, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!detail.isNullOrEmpty()) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = if (alert) bad else muted, maxLines = 2)
            }
        }
        end()
        if (onClick != null) OpenMark()
    }
}

/** What a page over a section's first one is about: its name, and a line over and under it. */
@Composable
internal fun PageHead(title: String, over: String, under: String? = null, alert: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)) {
        Text(over, style = MaterialTheme.typography.titleSmall, color = if (alert) bad else gold)
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        if (!under.isNullOrEmpty()) Text(under, style = MaterialTheme.typography.bodyLarge, color = muted)
    }
}

/** Choices in one row that scrolls and opens at the chosen one, with the one before it in sight. [name] is its tag and text. */
@Composable
internal fun <T> ChipRow(choices: List<T>, chosen: T, onChoose: (T) -> Unit, name: @Composable (T) -> Pair<String, String>) {
    val place = maxOf(choices.indexOf(chosen) - 1, 0)
    val list = rememberLazyListState(place)
    LaunchedEffect(place) { list.animateScrollToItem(place) }
    LazyRow(
        Modifier.fillMaxWidth().selectableGroup().testTag("chips"),
        state = list,
        contentPadding = PaddingValues(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        items(choices) { choice ->
            val (tag, text) = name(choice)
            FanousChip(text, choice == chosen, { onChoose(choice) }, Modifier.testTag("chip-$tag"))
        }
    }
}

/** Rows with a line between them. */
@Composable
internal fun <T> DividedRows(items: List<T>, row: @Composable (T) -> Unit) {
    Column {
        items.forEachIndexed { index, item ->
            if (index > 0) HorizontalDivider(color = LocalFanous.current.colors.divider.color)
            row(item)
        }
    }
}

@Composable
internal fun CountPill(count: Int, alert: Boolean = false, hasMore: Boolean = false) {
    Text(
        numberLabel(count.toLong()) + if (hasMore) "+" else "",
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = if (alert) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary,
        modifier = Modifier.clip(CircleShape).background(if (alert) MaterialTheme.colorScheme.error else gold)
            .padding(horizontal = 10.dp, vertical = 2.dp)
    )
}

@Composable
internal fun Tag(text: String, color: Color = MaterialTheme.colorScheme.onSurface) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = color,
        modifier = Modifier.clip(CircleShape).background(LocalFanous.current.colors.divider.color)
            .padding(horizontal = 10.dp, vertical = 2.dp)
    )
}

@Composable
internal fun FactLine(name: String, value: String, alert: Boolean = false) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)) {
        Text(name, style = MaterialTheme.typography.bodyMedium, color = muted, modifier = Modifier.weight(1f))
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = if (alert) bad else MaterialTheme.colorScheme.onSurface
        )
    }
}

/** What an empty page says: why there is nothing, and what to do about it. */
@Composable
internal fun NothingCard(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    action: @Composable () -> Unit = {}
) {
    FanousCard(modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
            Icon(icon, contentDescription = null, tint = gold, modifier = Modifier.size(30.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Text(message, style = MaterialTheme.typography.bodyMedium, color = muted)
            action()
        }
    }
}

/** Up or down against the period before, with a word a screen reader can say. */
@Composable
internal fun ChangeMark(change: Double?, moreIsWorse: Boolean = false) {
    if (change == null) return
    val text = aunString(if (change < 0) R.string.board_change_down else R.string.board_change_up, percentLabel(kotlin.math.abs(change)))
    Text(text, style = MaterialTheme.typography.bodySmall, color = if (change < 0 != moreIsWorse) bad else good)
}

@Composable
internal fun ago(at: Instant, now: Instant): String = relativeTimeLabel(at.toEpochMilli(), now.toEpochMilli())

@Composable
internal fun clock(at: Instant): String = LocalResources.current.clockLabel(at.atZone(ZoneId.systemDefault()))

/** "Aug 11, 2025" / «١١ أغسطس ٢٠٢٥»: the month by its name, as on the charts. */
@Composable
internal fun day(at: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
    dateLabel(at.atZone(zone).toLocalDate(), if (AunFormat.isArabic(currentLocale())) FormatStyle.LONG else FormatStyle.MEDIUM)

/** One bar a value, oldest first in reading direction; [faded] draws the last one, a day that has only begun, lighter. */
@Composable
internal fun Bars(values: List<Double>, modifier: Modifier = Modifier, faded: Boolean = true, colors: ((Int) -> Color)? = null) {
    val bar = gold
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(modifier.fillMaxWidth().height(54.dp).clearAndSetSemantics {}) {
        val top = values.maxOrNull()?.takeIf { it > 0 } ?: return@Canvas
        val slot = size.width / values.size
        val width = slot * 0.72f
        values.forEachIndexed { index, value ->
            val height = maxOf((value / top * size.height).toFloat(), 1.dp.toPx())
            val place = if (rtl) values.size - 1 - index else index
            drawRoundRect(
                color = colors?.invoke(index) ?: bar.copy(alpha = if (faded && index == values.lastIndex) 0.45f else 0.9f),
                topLeft = Offset(place * slot + (slot - width) / 2, size.height - height),
                size = Size(width, height),
                cornerRadius = CornerRadius(width / 3)
            )
        }
    }
}

/** How much of the budget is used, with a mark where the month is heading. */
@Composable
internal fun MeterBar(share: Double, mark: Double? = null) {
    val fill = if (share > 1 || (mark ?: 0.0) > 1) bad else gold
    val track = LocalFanous.current.colors.divider.color
    val tick = MaterialTheme.colorScheme.onSurface
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(Modifier.fillMaxWidth().height(14.dp).clearAndSetSemantics {}) {
        val bar = 8.dp.toPx()
        val y = (size.height - bar) / 2
        val round = CornerRadius(bar / 2)
        val used = size.width * share.coerceIn(0.0, 1.0).toFloat()
        drawRoundRect(track, Offset(0f, y), Size(size.width, bar), round)
        drawRoundRect(fill, Offset(if (rtl) size.width - used else 0f, y), Size(used, bar), round)
        if (mark != null) {
            val at = size.width * mark.coerceIn(0.0, 1.0).toFloat()
            val x = (if (rtl) size.width - at else at).coerceIn(1.dp.toPx(), size.width - 1.dp.toPx())
            drawLine(tick, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
        }
    }
}

/** A named share with its bar: a source, a vendor. */
@Composable
internal fun ShareLine(name: String, value: String, share: Double) {
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        FactLine(name, value)
        Box(Modifier.padding(top = 2.dp)) { MeterBar(share) }
    }
}

/** A line that a list is not all there is. */
@Composable
internal fun MoreLine(text: String, tag: String = "list-more") {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = muted,
        modifier = Modifier.fillMaxWidth().padding(vertical = FanousTokens.Spacing.sm).testTag(tag)
    )
}

/** One of several choices, with what it means. */
@Composable
internal fun ChoiceRow(
    title: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    about: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = MinTarget)
            .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = FanousTokens.Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
    ) {
        RadioButton(selected, onClick = null, enabled = enabled)
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (about != null) Text(about, style = MaterialTheme.typography.bodySmall, color = muted)
        }
    }
}
