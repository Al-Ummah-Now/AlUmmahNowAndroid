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
import androidx.compose.material.icons.outlined.PanTool
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import net.alummahnow.admin.R
import net.alummahnow.admin.media.PrivateMedia
import net.alummahnow.admin.review.CheckSaid
import net.alummahnow.admin.review.EarlierText
import net.alummahnow.admin.review.MarkedPassage
import net.alummahnow.core.bridge.admin.AdminAnswer
import net.alummahnow.core.bridge.admin.AdminDecision
import net.alummahnow.core.bridge.admin.AdminDecision.Kind
import net.alummahnow.core.bridge.admin.AdminDecision.Value
import net.alummahnow.core.bridge.admin.MarkedText
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FanousCard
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
    val video = remember(state, id) { decisions.video(id) }
    DisposableEffect(video) { onDispose(video::close) }
    // Left for another app: covered again, as in the review page.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { video.close() }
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
                (item ?: decisions.listed(id))?.let { DecisionFacts(state, it, video, ways) }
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
private fun ColumnScope.DecisionFacts(state: BoardState, item: AdminDecision, video: DecisionVideo, ways: BoardWays) {
    val res = LocalResources.current
    Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)) {
        Text(stringResource(item.kind.label), style = MaterialTheme.typography.titleSmall, color = gold)
        Text(item.name(res), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        val about = item.about(res)
        if (about.isNotEmpty()) Text(about, style = MaterialTheme.typography.bodyLarge, color = muted)
        Reasons(item)
    }
    if (item.isUnsent) UnsentCard(state, item)
    val play = { seconds: Long -> state.launch { video.open(seconds) } }
    when {
        item.isWithheld -> Unit
        item.isHeld -> HeldNotice()
        item.videoId != null -> DecisionVideoBox(video, item.picture, state.picture) { play(0) }
        else -> item.picture?.let { DecisionPicture(it, state.picture) }
    }
    if (item.evidence.isNotEmpty()) EvidenceCard(item, play.takeIf { item.videoId != null })
    if (item.changes.isNotEmpty()) ChangesCard(item)
    FactsCard(state, item, ways)
}

/** The item's picture, covered until somebody asks to see it, as in the review page. */
@Composable
private fun DecisionPicture(address: String, load: suspend (String) -> ByteArray?) {
    var isShown by remember(address) { mutableStateOf(false) }
    val label = stringResource(if (isShown) R.string.board_still_hide else R.string.board_still)
    CoveredStill(address, load, isShown, label, Modifier.testTag("decision-picture"), onClick = { isShown = !isShown }) {
        Icon(Icons.Outlined.VisibilityOff, contentDescription = null, tint = gold, modifier = Modifier.size(30.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

/** A video's picture in its frame, blurred under [cover] until it [isShown]. Kept in memory only. */
@Composable
internal fun CoveredStill(
    address: String?,
    load: suspend (String) -> ByteArray?,
    isShown: Boolean,
    label: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)?,
    cover: @Composable () -> Unit
) {
    var bytes by remember(address) { mutableStateOf<ByteArray?>(null) }
    LaunchedEffect(address) { bytes = address?.let { load(it) } }
    val image: Bitmap? = remember(bytes, isShown) { bytes?.let { PrivateMedia.decode(it, blurred = !isShown) } }
    Box(
        Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(FanousCardShape).background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick != null, role = Role.Button, onClickLabel = label) { onClick?.invoke() }.then(modifier),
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
            ) { cover() }
        }
    }
}

/** Sent to child safety: no picture and no video here, only where to look. */
@Composable
private fun HeldNotice() {
    FanousCard(Modifier.fillMaxWidth().testTag("decision-held")) {
        IconLine(Icons.Outlined.PanTool, stringResource(R.string.board_held), alert = true)
    }
}

/** An email about the message failed: which one, and the way to send it again. */
@Composable
private fun UnsentCard(state: BoardState, item: AdminDecision) {
    val decisions = state.decisions
    FanousCard(Modifier.fillMaxWidth().testTag("decision-unsent")) {
        Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
            UnsentLine()
            item.unsent.map { it.email }.distinct().forEach { Text(stringResource(it.label), style = MaterialTheme.typography.bodyMedium) }
            if (item.unsent.isNotEmpty() && decisions.closed(item) == null) {
                FanousButton(
                    stringResource(AdminAnswer.SEND_AGAIN.label),
                    { state.launch { decisions.answer(item, AdminAnswer.SEND_AGAIN) } },
                    Modifier.testTag("answer-send_again"),
                    kind = if (AdminAnswer.REPLY in item.answers) FanousButtonKind.Secondary else FanousButtonKind.Primary,
                    enabled = state.action.sending == null
                )
            }
        }
    }
}

@Composable
private fun EvidenceCard(item: AdminDecision, onPlay: ((Long) -> Unit)?) {
    val res = LocalResources.current
    BoardCard(stringResource(item.kind.evidence), Icons.Outlined.FormatQuote) {
        DividedRows(item.evidence) { line ->
            Column(Modifier.fillMaxWidth().padding(vertical = FanousTokens.Spacing.sm)) {
                if (line.isEarlier) EarlierText()
                if (line.isNow) Text(stringResource(R.string.flag_text_now), style = MaterialTheme.typography.bodySmall, color = muted)
                val quote = line.quote.orEmpty()
                // Words that are not in the text we have are shown by themselves, before it.
                if (quote.isNotEmpty()) MarkedPassage(MarkedText.of(line.text, quote) ?: MarkedText(words = quote), isQuoted = false)
                if (quote !in line.text || quote.isEmpty()) {
                    val words = line.text.ifEmpty { line.reason?.let(res::reason).orEmpty() }
                    SelectionContainer { Text(words, style = MaterialTheme.typography.bodyLarge) }
                }
                line.said?.takeIf { it.isNotBlank() }?.let { CheckSaid(it) }
                val time = line.seconds.takeIf { onPlay == null }?.let { aunString(R.string.board_evidence_at, durationLabel(it)) }
                val source = joinMeta(line.by, time)
                if (source.isNotEmpty()) Text(source, style = MaterialTheme.typography.bodySmall, color = muted)
                if (onPlay != null) line.seconds?.let { PlayFrom(it, onPlay) }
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
                    // Closing alone is not what to do first: that is to send the email again.
                    kind = if (index == 0 && answer != AdminAnswer.CLOSE) FanousButtonKind.Primary else FanousButtonKind.Secondary,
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
