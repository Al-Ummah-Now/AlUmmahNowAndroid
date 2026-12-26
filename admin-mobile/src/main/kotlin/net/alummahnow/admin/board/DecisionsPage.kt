package net.alummahnow.admin.board

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import net.alummahnow.admin.R
import net.alummahnow.admin.ui.Labels
import net.alummahnow.core.bridge.admin.AdminCheck
import net.alummahnow.core.bridge.admin.AdminDecision
import net.alummahnow.core.bridge.admin.AdminDecision.Kind
import net.alummahnow.core.bridge.admin.ReviewTab
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousCard
import net.alummahnow.design.components.FanousCardShape
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.numberLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

/** Everything a person decides, in one list with a filter by kind. On a wide window the item lies beside the list. */
@Composable
internal fun DecisionsPage(state: BoardState, wide: Boolean, ways: BoardWays) {
    val decisions = state.decisions
    LaunchedEffect(state) { decisions.load(ifOlderThan = LIST_FRESH_S) }
    // With nothing to pick the list says why, across the whole page.
    val beside = if (wide) decisions.beside else null
    Row(Modifier.fillMaxSize().testTag("page-decisions")) {
        Column(if (beside != null) Modifier.width(400.dp) else Modifier.weight(1f)) {
            KindFilter(state)
            DecisionList(state, selected = beside?.id) { item ->
                if (wide) decisions.picked = item.id else state.show(BoardPage.Decision(item.id))
            }
        }
        if (beside != null) {
            VerticalDivider(color = LocalFanous.current.colors.divider.color)
            Box(Modifier.weight(1f)) { DecisionPage(state, beside.id, ways) }
        }
    }
}

@Composable
private fun KindFilter(state: BoardState) {
    val decisions = state.decisions
    ChipRow(listOf<Kind?>(null) + decisions.kinds, decisions.kind, { decisions.kind = it }) { kind ->
        val name = stringResource(kind?.label ?: R.string.board_kind_all)
        val count = if (kind == null) numberLabel(state.decisionCount.toLong()) else count(decisions, kind)
        (kind?.name?.lowercase() ?: "all") to if (count == null) name else "$name $count"
    }
}

@Composable
private fun count(decisions: DecisionsModel, kind: Kind): String? {
    val count = decisions.count(kind)
    // A check that is off may still have older items waiting: then their number says more.
    val isOff = kind.check?.let(decisions::state) == AdminCheck.State.OFF
    if (isOff && (count ?: 0) == 0) return stringResource(R.string.board_check_off)
    return count?.let { numberLabel(it.toLong()) + if (decisions.isAtLeast(kind)) "+" else "" }
}

@Composable
private fun DecisionList(state: BoardState, selected: String?, onOpen: (AdminDecision) -> Unit) {
    val decisions = state.decisions
    val items = decisions.open
    Refreshable({ decisions.load() }) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(FanousTokens.Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
        ) {
            notes(state, items.isEmpty())
            items(items, key = { it.id }) { item -> DecisionRow(item, state.now, item.id == selected) { onOpen(item) } }
            if (decisions.hasMore && items.isNotEmpty()) {
                item { MoreLine(stringResource(R.string.board_decisions_more), "decisions-more") }
            }
            if (decisions.kind == Kind.VIDEOS) item { NeedNobody(state) }
        }
    }
}

/** The videos that need nobody, to answer what the check said about them. */
@Composable
private fun NeedNobody(state: BoardState) {
    BoardCard(stringResource(R.string.reviews_others), Icons.Outlined.Checklist) {
        DividedRows(ReviewTab.MORE) { tab ->
            BoardRow(
                stringResource(Labels.reviewTab(tab)),
                Modifier.testTag("reviews-${tab.wire}"),
                onClick = { state.show(BoardPage.Reviews(tab)) }
            )
        }
    }
}

/** Why the list is short or empty: still loading, not readable, a check that is off, or nothing to do. */
private fun LazyListScope.notes(state: BoardState, isEmpty: Boolean) {
    val decisions = state.decisions
    val check = decisions.kind?.check
    val set = check?.let(decisions::state)
    val note = set?.let { check.note(it) }
    if (note != null) item { CheckNote(note) { state.show(BoardPage.Checks) } }
    val failure = decisions.failure
    if (failure != null && isEmpty) {
        item { FailureCard(failure) { state.launch { decisions.load() } } }
        return
    }
    items(decisions.failed) { unread ->
        val text = aunString(R.string.board_decisions_unread, stringResource(unread.kind.label))
        NoteLine(unread.failure.icon, text, "unread-${unread.kind.name.lowercase()}") { state.launch { decisions.load(unread.kind) } }
    }
    if (!isEmpty) return
    if (decisions.isWaiting) {
        item { LoadingCard() }
    } else if (decisions.failed.isEmpty() && set != AdminCheck.State.OFF) {
        val message = if (decisions.kind == null) R.string.board_decisions_none_message else R.string.board_decisions_none_of_kind
        item { NothingCard(Icons.Outlined.TaskAlt, stringResource(R.string.board_decisions_none), stringResource(message)) }
    }
}

/** A check that is off or only records: what that means, and the way to its setting. */
@Composable
private fun CheckNote(note: Pair<Int, Int>, onOpen: () -> Unit) {
    NothingCard(
        Icons.Outlined.PowerSettingsNew,
        stringResource(note.first),
        stringResource(note.second),
        Modifier.testTag("check-note")
    ) { FanousButton(stringResource(R.string.board_check_open), onOpen) }
}

/** One item: what kind, what it is about, why, and how long it has waited. */
@Composable
private fun DecisionRow(item: AdminDecision, now: Instant, selected: Boolean, onClick: () -> Unit) {
    val res = LocalResources.current
    val ring = if (selected) Modifier.border(2.dp, gold, FanousCardShape) else Modifier
    val late = item.isLate(now)
    FanousCard(
        Modifier.fillMaxWidth().then(ring).clip(FanousCardShape).clickable(role = Role.Button, onClick = onClick)
            .testTag("decision-${item.id}")
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(item.kind.icon, contentDescription = null, tint = gold, modifier = Modifier.size(16.dp))
            Text(
                stringResource(item.kind.label),
                style = MaterialTheme.typography.bodySmall,
                color = gold,
                modifier = Modifier.weight(1f)
            )
            Text(
                if (late) stringResource(R.string.board_late) else item.since?.let { ago(it, now) }.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = if (late) bad else muted
            )
        }
        Text(
            item.name(res),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        val about = item.about(res)
        if (about.isNotEmpty()) {
            Text(about, style = MaterialTheme.typography.bodyMedium, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Reasons(item, Modifier.padding(top = FanousTokens.Spacing.sm), limit = 2)
        if (item.isUnsent) UnsentLine(Modifier.padding(top = FanousTokens.Spacing.sm))
    }
}

@Composable
internal fun UnsentLine(modifier: Modifier = Modifier) {
    IconLine(Icons.Outlined.ErrorOutline, stringResource(R.string.board_unsent), modifier.testTag("unsent"), alert = true)
}

/** Why it is here; rows show the first [limit] only. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Reasons(item: AdminDecision, modifier: Modifier = Modifier, limit: Int = Int.MAX_VALUE) {
    if (item.reasons.isEmpty() && item.reports < 2) return
    val res = LocalResources.current
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item.reasons.take(limit).forEach { Tag(res.reason(it)) }
        if (item.reports > 1) Tag(res.counted(R.plurals.board_reports, item.reports))
    }
}
