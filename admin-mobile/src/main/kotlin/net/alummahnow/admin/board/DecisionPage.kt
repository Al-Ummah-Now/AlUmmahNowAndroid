package net.alummahnow.admin.board

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CompareArrows
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import net.alummahnow.admin.R
import net.alummahnow.admin.media.PrivateMedia
import net.alummahnow.core.bridge.admin.AdminAnswer
import net.alummahnow.core.bridge.admin.AdminDecision
import net.alummahnow.core.bridge.admin.AdminDecision.Kind
import net.alummahnow.core.bridge.admin.AdminDecision.Value
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FanousCardShape
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.durationLabel
import net.alummahnow.design.format.joinMeta
import net.alummahnow.design.format.numberLabel
import net.alummahnow.design.format.percentLabel
import net.alummahnow.design.theme.FanousTokens

/**
 * One item with all it takes to decide it; the answers stay in reach at the bottom. A video in review has its own page, with the player,
 * the frames and the claim.
 */
@Composable
internal fun DecisionPage(state: BoardState, id: String, ways: BoardWays) {
    val video = remember(id) { AdminDecision.parse(id)?.takeIf { it.first == Kind.VIDEOS }?.second }
    if (video != null) {
        key(video) { ways.review(video, Modifier.fillMaxSize().testTag("page-review")) }
    } else {
        key(id) { DecisionContent(state, id, ways) }
    }
}

@Composable
private fun DecisionContent(state: BoardState, id: String, ways: BoardWays) {
    val decisions = state.decisions
    val detail = decisions.detail(id)
    var asks by remember { mutableStateOf<AdminAnswer?>(null) }
    LaunchedEffect(state, id) {
        state.action.forgetRefusal()
        decisions.loadDetail(id)
    }
    val item = detail.value
    val gone = detail.failure == AdminFailure.MISSING
    Column(Modifier.fillMaxSize().testTag("page-decision"), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).widthIn(max = 760.dp).padding(FanousTokens.Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg)
        ) {
            if (gone) {
                GoneCard(R.string.board_decision_gone, R.string.board_decision_gone_message)
            } else {
                (item ?: decisions.listed(id))?.let { DecisionFacts(state, it, ways) }
                val failure = detail.failure
                if (failure != null) {
                    FailureCard(failure) { state.launch { decisions.loadDetail(id) } }
                } else if (item == null) {
                    LoadingCard()
                }
            }
        }
        // Answers come with the whole item: nobody decides from a row.
        if (item != null && !gone) AnswerBar(state, item) { asks = it }
    }
    val asked = asks
    if (asked != null && item != null) AnswerSheet(state, item, asked) { asks = null }
}

/** What the item is, what was said about it, and what an answer would change. */
@Composable
private fun ColumnScope.DecisionFacts(state: BoardState, item: AdminDecision, ways: BoardWays) {
    val res = LocalResources.current
    Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)) {
        Text(stringResource(item.kind.label), style = MaterialTheme.typography.titleSmall, color = gold)
        Text(item.name(res), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        val about = item.about(res)
        if (about.isNotEmpty()) Text(about, style = MaterialTheme.typography.bodyLarge, color = muted)
        Reasons(item)
    }
    item.picture?.let { DecisionPicture(it, state.picture) }
    if (item.evidence.isNotEmpty()) EvidenceCard(item)
    if (item.changes.isNotEmpty()) ChangesCard(item)
    FactsCard(state, item, ways)
}

/** The video's picture, covered until somebody asks to see it, as in the review page. Kept in memory only. */
@Composable
private fun DecisionPicture(address: String, load: suspend (String) -> ByteArray?) {
    var bytes by remember(address) { mutableStateOf<ByteArray?>(null) }
    var isShown by remember(address) { mutableStateOf(false) }
    LaunchedEffect(address) { bytes = load(address) }
    val image: Bitmap? = remember(bytes, isShown) { bytes?.let { PrivateMedia.decode(it, blurred = !isShown) } }
    val label = stringResource(if (isShown) R.string.board_still_hide else R.string.board_still)
    Box(
        Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(FanousCardShape).background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(role = Role.Button, onClickLabel = label) { isShown = !isShown }.testTag("decision-picture"),
        contentAlignment = Alignment.Center
    ) {
        if (image != null) {
            Image(image.asImageBitmap(), contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        if (!isShown) {
            Column(
                Modifier.clip(FanousCardShape).background(MaterialTheme.colorScheme.surface).padding(FanousTokens.Spacing.md),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
            ) {
                Icon(Icons.Outlined.VisibilityOff, contentDescription = null, tint = gold, modifier = Modifier.size(30.dp))
                Text(label, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun EvidenceCard(item: AdminDecision) {
    BoardCard(stringResource(item.kind.evidence), Icons.Outlined.FormatQuote) {
        DividedRows(item.evidence) { line ->
            Column(Modifier.fillMaxWidth().padding(vertical = FanousTokens.Spacing.sm)) {
                SelectionContainer { Text(line.text, style = MaterialTheme.typography.bodyLarge) }
                val source = joinMeta(line.by, line.seconds?.let { aunString(R.string.board_evidence_at, durationLabel(it)) })
                if (source.isNotEmpty()) Text(source, style = MaterialTheme.typography.bodySmall, color = muted)
            }
        }
    }
}

/** What an approval would change, line by line. */
@Composable
private fun ChangesCard(item: AdminDecision) {
    val res = LocalResources.current
    BoardCard(stringResource(R.string.board_changes), Icons.AutoMirrored.Outlined.CompareArrows) {
        DividedRows(item.changes) { change ->
            Column(Modifier.fillMaxWidth().padding(vertical = FanousTokens.Spacing.sm)) {
                Text(change.name, style = MaterialTheme.typography.bodySmall, color = muted)
                if (change.before != change.after && change.before != Value.None) {
                    Text(
                        aunString(R.string.board_change_from, change.before.text(res)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = muted
                    )
                }
                Text(change.after.text(res), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
private fun FactsCard(state: BoardState, item: AdminDecision, ways: BoardWays) {
    val now = state.now
    BoardCard(stringResource(R.string.board_facts), Icons.Outlined.Info) {
        item.proposal?.let { FactLine(stringResource(item.kind.proposal), it) }
        item.since?.let { FactLine(stringResource(R.string.board_fact_since), ago(it, now)) }
        item.due?.let { FactLine(stringResource(R.string.board_fact_due), ago(it, now), alert = item.isLate(now)) }
        if (item.reports > 0) FactLine(stringResource(R.string.board_fact_reports), numberLabel(item.reports.toLong()))
        item.score?.let { FactLine(stringResource(R.string.board_fact_score), percentLabel(it)) }
        item.sitePath?.let { path ->
            val language = currentLocale().language
            FanousButton(
                stringResource(R.string.board_open_on_site),
                { ways.open("${state.site.trimEnd('/')}/$language/$path") },
                Modifier.testTag("open-on-site")
            )
        }
    }
}

/** The answers, or why there are none; the reason an answer did not count stays above them. */
@Composable
private fun AnswerBar(state: BoardState, item: AdminDecision, onAsk: (AdminAnswer) -> Unit) {
    val res = LocalResources.current
    val decisions = state.decisions
    val closed = decisions.closed(item)
    val idle = state.action.sending == null

    fun give(answer: AdminAnswer) {
        if (answer.isAskedAgain(item) || item.needs(answer) != AdminAnswer.Needs.NOTHING) {
            state.action.forgetRefusal()
            onAsk(answer)
        } else {
            state.launch { decisions.answer(item, answer) }
        }
    }

    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(FanousTokens.Spacing.md),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        RefusalLine(item.id, state.action)
        if (closed != null) {
            IconLine(Icons.Outlined.Lock, res.word(BoardCodes.CLOSED, closed), Modifier.testTag("answers-closed"))
            return@Column
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            item.answers.forEachIndexed { index, answer ->
                FanousButton(
                    stringResource(answer.label),
                    { give(answer) },
                    Modifier.weight(1f).widthIn(max = 320.dp).testTag("answer-${answer.name.lowercase()}"),
                    kind = if (index == 0) FanousButtonKind.Primary else FanousButtonKind.Secondary,
                    enabled = idle
                )
            }
            if (item.moreAnswers.isNotEmpty()) MoreAnswers(item.moreAnswers, idle, ::give)
        }
    }
}

@Composable
private fun MoreAnswers(answers: List<AdminAnswer>, enabled: Boolean, onAnswer: (AdminAnswer) -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    Box {
        IconButton({ isOpen = true }, Modifier.testTag("answer-more"), enabled = enabled) {
            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.board_more))
        }
        DropdownMenu(isOpen, onDismissRequest = { isOpen = false }) {
            answers.forEach { answer ->
                DropdownMenuItem(
                    text = { Text(stringResource(answer.label)) },
                    onClick = {
                        isOpen = false
                        onAnswer(answer)
                    },
                    modifier = Modifier.testTag("answer-${answer.name.lowercase()}")
                )
            }
        }
    }
}
