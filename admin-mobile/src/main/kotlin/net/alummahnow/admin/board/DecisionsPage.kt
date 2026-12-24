package net.alummahnow.admin.board

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import net.alummahnow.admin.R
import net.alummahnow.core.bridge.admin.AdminCheck
import net.alummahnow.core.bridge.admin.AdminDecision
import net.alummahnow.core.bridge.admin.AdminDecision.Kind
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FanousCard
import net.alummahnow.design.components.FanousCardShape
import net.alummahnow.design.components.FanousChip
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.durationLabel
import net.alummahnow.design.format.joinMeta
import net.alummahnow.design.format.numberLabel
import net.alummahnow.design.format.percentLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

/** Everything a person decides, in one list with a filter by kind. On a wide window the item lies beside the list. */
@Composable
internal fun DecisionsPage(state: BoardState, wide: Boolean, onAnswer: (AdminDecision, Answer) -> Unit) {
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    val shown = state.listed.firstOrNull { it.id == picked } ?: state.listed.firstOrNull()
    Row(Modifier.fillMaxSize().testTag("page-decisions")) {
        Column(if (wide) Modifier.width(400.dp) else Modifier.weight(1f)) {
            KindFilter(state)
            DecisionList(state, selected = if (wide) shown?.id else null) { item ->
                if (wide) picked = item.id else state.show(BoardPage.Decision(item.id))
            }
        }
        if (wide) {
            VerticalDivider(color = LocalFanous.current.colors.divider.color)
            Box(Modifier.weight(1f)) { if (shown != null) DecisionPage(state, shown, onAnswer) }
        }
    }
}

@Composable
private fun KindFilter(state: BoardState) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup()
            .padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        val all = numberLabel(state.open.size.toLong())
        FanousChip("${stringResource(R.string.board_kind_all)} $all", state.kind == null, { state.kind = null })
        state.access.kinds.forEach { kind ->
            val off = kind.check?.let { state.state(it) } == AdminCheck.State.OFF
            val count = if (off) stringResource(R.string.board_check_off) else numberLabel(state.count(kind).toLong())
            FanousChip(
                "${stringResource(kind.label)} $count",
                state.kind == kind,
                { state.kind = kind },
                Modifier.testTag("kind-${kind.name.lowercase()}")
            )
        }
    }
}

@Composable
private fun DecisionList(state: BoardState, selected: String?, onOpen: (AdminDecision) -> Unit) {
    val check = state.kind?.check
    val note = check?.note(state.state(check))
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(FanousTokens.Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
    ) {
        if (note != null) {
            item {
                NothingCard(
                    Icons.Outlined.PowerSettingsNew,
                    stringResource(note.first),
                    stringResource(note.second),
                    Modifier.testTag("check-note")
                ) {
                    FanousButton(stringResource(R.string.board_check_open), { state.show(BoardPage.Checks) })
                }
            }
        } else if (state.listed.isEmpty()) {
            item {
                val message = if (state.kind == null) R.string.board_decisions_none_message else R.string.board_decisions_none_of_kind
                NothingCard(Icons.Outlined.TaskAlt, stringResource(R.string.board_decisions_none), stringResource(message))
            }
        }
        items(state.listed, key = { it.id }) { item ->
            DecisionRow(item, state.isLate(item), state.board.figures.asOf, item.id == selected) { onOpen(item) }
        }
    }
}

/** One item: what kind, what it is about, why, and how long it has waited. */
@Composable
private fun DecisionRow(item: AdminDecision, late: Boolean, now: Instant, selected: Boolean, onClick: () -> Unit) {
    val ring = if (selected) Modifier.border(2.dp, gold, FanousCardShape) else Modifier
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
                if (late) stringResource(R.string.board_late) else ago(item.since, now),
                style = MaterialTheme.typography.bodySmall,
                color = if (late) bad else muted
            )
        }
        Text(
            item.title,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(joinMeta(item.by, item.proposal), style = MaterialTheme.typography.bodyMedium, color = muted, maxLines = 1)
        Reasons(item, Modifier.padding(top = FanousTokens.Spacing.sm))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Reasons(item: AdminDecision, modifier: Modifier = Modifier) {
    if (item.reasons.isEmpty() && item.reports < 2) return
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item.reasons.forEach { Tag(stringResource(it.label)) }
        if (item.reports > 1) Tag(aunPlural(R.plurals.board_reports, item.reports, numberLabel(item.reports.toLong())))
    }
}

/** One item with all it takes to decide it; the answers stay in reach at the bottom. */
@Composable
internal fun DecisionPage(state: BoardState, item: AdminDecision, onAnswer: (AdminDecision, Answer) -> Unit) {
    Column(Modifier.fillMaxSize().testTag("page-decision"), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).widthIn(max = 760.dp).padding(FanousTokens.Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)) {
                Text(stringResource(item.kind.label), style = MaterialTheme.typography.titleSmall, color = gold)
                Text(item.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
                Text(item.by, style = MaterialTheme.typography.bodyLarge, color = muted)
                Reasons(item)
            }
            if (item.kind in PICTURED) CoveredFrame()
            if (item.evidence.isNotEmpty()) EvidenceCard(item)
            FactsCard(state, item)
        }
        AnswerBar(item, onAnswer)
    }
}

/** Where the video plays, covered until somebody asks to see it, as in the review page. */
@Composable
private fun CoveredFrame() {
    Column(
        Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(FanousCardShape).background(MaterialTheme.colorScheme.surfaceVariant),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm, Alignment.CenterVertically)
    ) {
        Icon(Icons.Outlined.VisibilityOff, contentDescription = null, tint = gold, modifier = Modifier.size(30.dp))
        Text(stringResource(R.string.board_still), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun EvidenceCard(item: AdminDecision) {
    BoardCard(stringResource(item.kind.evidence), Icons.Outlined.FormatQuote) {
        DividedRows(item.evidence) { line ->
            Column(Modifier.fillMaxWidth().padding(vertical = FanousTokens.Spacing.sm)) {
                Text(line.text, style = MaterialTheme.typography.bodyLarge)
                val source = joinMeta(line.by, line.seconds?.let { aunString(R.string.board_evidence_at, durationLabel(it)) })
                if (source.isNotEmpty()) Text(source, style = MaterialTheme.typography.bodySmall, color = muted)
            }
        }
    }
}

@Composable
private fun FactsCard(state: BoardState, item: AdminDecision) {
    val now = state.board.figures.asOf
    BoardCard(stringResource(R.string.board_facts), Icons.Outlined.Info) {
        item.proposal?.let { FactLine(stringResource(item.kind.proposal), it) }
        FactLine(stringResource(R.string.board_fact_since), ago(item.since, now))
        item.due?.let { FactLine(stringResource(R.string.board_fact_due), ago(it, now), alert = state.isLate(item)) }
        item.score?.let { FactLine(stringResource(R.string.board_fact_score), percentLabel(it)) }
    }
}

@Composable
private fun AnswerBar(item: AdminDecision, onAnswer: (AdminDecision, Answer) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(FanousTokens.Spacing.md),
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm, Alignment.CenterHorizontally)
    ) {
        item.kind.answers.forEachIndexed { index, answer ->
            FanousButton(
                stringResource(answer.label),
                { onAnswer(item, answer) },
                Modifier.weight(1f).widthIn(max = 320.dp).testTag("answer-${answer.name.lowercase()}"),
                kind = if (index == 0) FanousButtonKind.Primary else FanousButtonKind.Secondary
            )
        }
    }
}

private val PICTURED = setOf(Kind.VIDEOS, Kind.APPEALS, Kind.KIDS)
