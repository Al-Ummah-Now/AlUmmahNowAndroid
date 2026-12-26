package net.alummahnow.admin.review

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import net.alummahnow.admin.R
import net.alummahnow.admin.board.PlayFrom
import net.alummahnow.admin.media.PlayerPosition
import net.alummahnow.admin.ui.Labels
import net.alummahnow.admin.ui.MinTarget
import net.alummahnow.core.bridge.admin.AnsweredBy
import net.alummahnow.core.bridge.admin.FlagAnswer
import net.alummahnow.core.bridge.admin.FlagVerdict
import net.alummahnow.core.bridge.admin.LONGEST_ANSWER
import net.alummahnow.core.bridge.admin.MissedDraft
import net.alummahnow.core.bridge.admin.MissedFlag
import net.alummahnow.core.bridge.admin.ReviewAnswers
import net.alummahnow.core.bridge.admin.ReviewDetail
import net.alummahnow.core.bridge.admin.ReviewFinding
import net.alummahnow.core.bridge.admin.ReviewItem
import net.alummahnow.core.bridge.admin.count
import net.alummahnow.core.bridge.admin.mayBeClean
import net.alummahnow.core.bridge.admin.unanswered
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FanousCard
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.numberLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

private const val SECOND = 1000L
private val quiet: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
private val wrong: Color @Composable get() = LocalFanous.current.colors.errorText.color

private val FlagVerdict.label: Int get() = if (this == FlagVerdict.RIGHT) R.string.answer_right else R.string.answer_wrong
private val FlagVerdict.icon: ImageVector get() = if (this == FlagVerdict.RIGHT) Icons.Filled.Check else Icons.Filled.Close

/** How many findings are right, wrong or open, and that an answer changes nothing on the video. */
@Composable
internal fun AnswersIntro(detail: ReviewDetail) {
    Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)) {
        if (detail.item.escalate) {
            Row(
                Modifier.testTag("answers-senior"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
            ) {
                val color = LocalFanous.current.colors.accent.color
                Icon(Icons.Outlined.Shield, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.answers_senior_only), color = color)
            }
        }
        Text(stringResource(if (detail.findings.isEmpty()) R.string.answers_intro_none else R.string.answers_intro))
        if (detail.findings.isNotEmpty()) {
            val counts = listOf(detail.count(FlagVerdict.RIGHT), detail.count(FlagVerdict.WRONG), detail.unanswered)
            val (right, wrong, open) = counts.map { numberLabel(it.toLong()) }
            Text(aunString(R.string.answers_count, right, wrong, open), color = quiet, modifier = Modifier.testTag("answers-count"))
        }
    }
}

/**
 * "Is this right?" under a finding: right or wrong, who said so and when, and why. The same button again takes the answer
 * back.
 */
@Composable
internal fun FlagAnswerRow(flag: ReviewFinding, state: ReviewUiState, online: Boolean, actions: AnswerActions) {
    var reason by rememberSaveable(flag.id) { mutableStateOf<String?>(null) }
    val isSaving = flag.id in state.saving
    val enabled = online && !isSaving
    Column(Modifier.testTag("answer-${flag.id}"), verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
        HorizontalDivider(color = LocalFanous.current.colors.divider.color)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md),
            verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            Text(stringResource(R.string.answer_question), style = MaterialTheme.typography.labelLarge)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
            ) {
                FlagVerdict.entries.forEach { verdict ->
                    val isGiven = flag.answer?.verdict == verdict
                    FanousButton(
                        stringResource(verdict.label),
                        {
                            reason = null
                            actions.answer(flag.id, verdict.takeUnless { isGiven })
                        },
                        Modifier.heightIn(min = MinTarget).semantics { selected = isGiven }.testTag("${verdict.wire}-${flag.id}"),
                        if (isGiven) FanousButtonKind.Primary else FanousButtonKind.Secondary,
                        verdict.icon,
                        enabled = enabled
                    )
                }
            }
            status(flag.answer, isSaving)?.let { Said(it, Modifier.testTag("answer-status")) }
        }
        flag.earlierAnswer?.takeIf { flag.answer == null }?.let {
            val words = if (it.verdict == FlagVerdict.RIGHT) R.string.answer_earlier_right else R.string.answer_earlier_wrong
            Said(aunString(words, it.by.whenSaid()), Modifier.testTag("answer-earlier"))
        }
        if (flag.id in state.unsaved && !isSaving) Failure(stringResource(R.string.answer_failed), "answer-failed")
        flag.answer?.let { answer ->
            Why(
                answer,
                reason,
                enabled,
                onChange = { reason = it },
                onSave = { written ->
                    reason = null
                    actions.answer(flag.id, answer.verdict, written)
                }
            )
        }
    }
}

@Composable
private fun status(answer: FlagAnswer?, isSaving: Boolean): String? = when {
    isSaving -> stringResource(R.string.answer_saving)
    answer == null -> null
    answer.by.isMine -> stringResource(R.string.answer_saved)
    else -> answer.by.line()
}

@Composable
private fun Said(text: String, modifier: Modifier = Modifier) = Text(
    text,
    style = MaterialTheme.typography.bodySmall,
    color = quiet,
    modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite }
)

@Composable
private fun Failure(text: String, tag: String) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    color = wrong,
    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag(tag)
)

/** Why the answer was given: written by whoever gave it, and read by everyone. [written] is what is being typed. */
@Composable
private fun Why(answer: FlagAnswer, written: String?, enabled: Boolean, onChange: (String?) -> Unit, onSave: (String) -> Unit) {
    val reason = answer.reason
    if (written != null) {
        NoteField(stringResource(R.string.answer_why_label), written, onChange, "answer-why")
        Row(horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
            Send(R.string.answer_save, "answer-why-save", enabled) { onSave(written) }
            FanousButton(stringResource(R.string.cancel), { onChange(null) }, Modifier.heightIn(min = MinTarget))
        }
        return
    }
    if (!reason.isNullOrEmpty()) {
        Text(
            aunString(R.string.answer_why, isolate(reason)),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag("answer-reason")
        )
    }
    if (answer.by.isMine) {
        val words = if (reason.isNullOrEmpty()) R.string.answer_why_add else R.string.answer_why_change
        SmallAction(words, "answer-why-add", enabled) { onChange(reason.orEmpty()) }
    }
}

@Composable
private fun Send(words: Int, tag: String, enabled: Boolean, onClick: () -> Unit) =
    FanousButton(
        stringResource(words),
        onClick,
        Modifier.heightIn(min = MinTarget).testTag(tag),
        FanousButtonKind.Primary,
        enabled = enabled
    )

/** A small action in a line of text, as high as a finger needs. */
@Composable
private fun SmallAction(words: Int, tag: String, enabled: Boolean = true, onClick: () -> Unit) =
    TextButton(onClick, Modifier.heightIn(min = MinTarget).testTag(tag), enabled = enabled) { Text(stringResource(words)) }

/** A few lines a reviewer writes, as long as the server keeps them. */
@Composable
private fun NoteField(name: String, text: String, onChange: (String) -> Unit, tag: String) = OutlinedTextField(
    value = text,
    onValueChange = { onChange(it.take(LONGEST_ANSWER)) },
    label = { Text(name) },
    minLines = 2,
    maxLines = 6,
    modifier = Modifier.fillMaxWidth().testTag(tag)
)

@Composable
private fun AnsweredBy.whenSaid(): String = at?.let { Labels.dayAndTime(it) }.orEmpty()

/** "Answered by Amina Saleh, Dec 24, 2026, 5:00 PM". */
@Composable
private fun AnsweredBy.line(): String = name(currentLocale().language)?.let { aunString(R.string.answer_by, isolate(it), whenSaid()) }
    ?: stringResource(R.string.answer_by_someone)

/** The one that is changed is [missed]; null for a new one. */
private data class Editing(val draft: MissedDraft, val missed: String?)

private val EditingSaver = listSaver<Editing?, Any?>(
    save = { it?.run { listOf(missed, draft.category, draft.atMs, draft.note) }.orEmpty() },
    restore = { Editing(MissedDraft(it[1] as String?, it[2] as Long?, it[3] as String), it[0] as String?) }
)

/** What is said of the check as a whole: the rest is wrong, something was missed or nothing was. */
@Composable
internal fun WholeAnswers(
    detail: ReviewDetail,
    answers: ReviewAnswers,
    state: ReviewUiState,
    online: Boolean,
    onPlay: ((Long) -> Unit)?,
    /** Null where nothing plays. */
    position: PlayerPosition?,
    actions: AnswerActions
) {
    var editing by rememberSaveable(detail.item.id, stateSaver = EditingSaver) { mutableStateOf(null) }
    val enabled = online && !state.isSavingWhole
    fun edit(what: Editing?) {
        actions.dismissFailure()
        editing = what
    }
    Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)) {
        answers.clean?.let { NothingMissed(it, enabled) { actions.setClean(false) } }
        when (state.wholeFailure) {
            WholeFailure.FAILED -> Failure(stringResource(R.string.missed_failed), "missed-failed")
            WholeFailure.TOO_MANY -> Failure(stringResource(R.string.missed_too_many), "missed-failed")
            null -> Unit
        }
        val shown = editing
        if (shown == null) {
            WholeButtons(detail, enabled, actions) { edit(Editing(MissedDraft(atMs = position?.ms), null)) }
        } else {
            MissedForm(shown, enabled, state.isSavingWhole, position, { editing = shown.copy(draft = it) }, { edit(null) }) {
                actions.saveMissed(shown.draft, shown.missed) { editing = null }
            }
        }
        if (answers.missed.isNotEmpty()) {
            Text(
                stringResource(R.string.missed_title),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { heading() }
            )
            answers.missed.forEach { missed ->
                key(missed.id) {
                    MissedCard(missed, enabled, onPlay, onChange = { edit(Editing(missed.draft, missed.id)) }) {
                        if (editing?.missed == missed.id) editing = null
                        actions.removeMissed(missed.id)
                    }
                }
            }
        }
    }
}

@Composable
private fun WholeButtons(detail: ReviewDetail, enabled: Boolean, actions: AnswerActions, onMissed: () -> Unit) {
    @Composable
    fun Choice(words: Int, tag: String, onClick: () -> Unit) =
        FanousButton(stringResource(words), onClick, Modifier.heightIn(min = MinTarget).testTag(tag), enabled = enabled, wrap = true)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        if (detail.unanswered > 1) {
            val words = if (detail.unanswered < detail.findings.size) R.string.answers_rest_wrong else R.string.answers_all_wrong
            Choice(words, "answers-all-wrong", actions::answerRestWrong)
        }
        if (detail.mayBeClean) Choice(R.string.missed_nothing, "answers-clean") { actions.setClean(true) }
        Choice(R.string.missed_open, "answers-missed", onMissed)
    }
}

@Composable
private fun NothingMissed(clean: AnsweredBy, enabled: Boolean, onTakeBack: () -> Unit) {
    val name = clean.name(currentLocale().language)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.TaskAlt, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(
                if (clean.isMine || name == null) {
                    aunString(R.string.missed_nothing_at, clean.whenSaid())
                } else {
                    aunString(R.string.missed_nothing_by, isolate(name), clean.whenSaid())
                },
                modifier = Modifier.testTag("answers-clean-said")
            )
        }
        SmallAction(R.string.missed_take_back, "answers-clean-undo", enabled, onTakeBack)
    }
}

@Composable
private fun MissedForm(
    editing: Editing,
    enabled: Boolean,
    isSaving: Boolean,
    position: PlayerPosition?,
    onChange: (MissedDraft) -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit
) {
    val draft = editing.draft
    FanousCard(Modifier.fillMaxWidth().testTag("missed-form")) {
        Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)) {
            Text(
                stringResource(if (editing.missed == null) R.string.missed_open else R.string.missed_edit),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { heading() }
            )
            CategoryMenu(draft.category) { onChange(draft.copy(category = it)) }
            if (position != null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
                    itemVerticalAlignment = Alignment.CenterVertically
                ) {
                    val at = draft.atMs
                    Text(
                        if (at == null) stringResource(R.string.missed_no_time) else timeLabel(at),
                        modifier = Modifier.testTag("missed-time")
                    )
                    SmallAction(R.string.missed_take_time, "missed-take-time") { onChange(draft.copy(atMs = position.ms)) }
                    if (at != null) SmallAction(R.string.missed_clear_time, "missed-clear-time") { onChange(draft.copy(atMs = null)) }
                }
            }
            NoteField(stringResource(R.string.missed_note), draft.note, { onChange(draft.copy(note = it)) }, "missed-note")
            Text(stringResource(R.string.missed_child_safety), style = MaterialTheme.typography.bodySmall, color = quiet)
            Row(horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
                Send(R.string.answer_save, "missed-save", enabled && draft.category != null, onSave)
                FanousButton(
                    stringResource(R.string.cancel),
                    onCancel,
                    Modifier.heightIn(min = MinTarget).testTag("missed-cancel"),
                    enabled = !isSaving
                )
            }
        }
    }
}

@Composable
private fun CategoryMenu(category: String?, onChoose: (String) -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    val question = stringResource(R.string.missed_category)
    val chosen = if (category == null) stringResource(R.string.missed_choose) else Labels.category(category)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        Text(question)
        Box {
            FanousButton(
                chosen,
                { isOpen = true },
                Modifier.heightIn(min = MinTarget).testTag("missed-category").semantics {
                    contentDescription = question
                    stateDescription = chosen
                },
                wrap = true,
                trailingIcon = Icons.Filled.ArrowDropDown
            )
            DropdownMenu(isOpen, onDismissRequest = { isOpen = false }) {
                MissedFlag.CATEGORIES.forEach { code ->
                    DropdownMenuItem(
                        text = { Text(Labels.category(code)) },
                        onClick = {
                            isOpen = false
                            onChoose(code)
                        },
                        modifier = Modifier.testTag("missed-category-$code")
                    )
                }
            }
        }
    }
}

@Composable
private fun timeLabel(ms: Long): String = aunString(R.string.missed_at, isolate(Labels.position(ms)))

@Composable
private fun MissedCard(missed: MissedFlag, enabled: Boolean, onPlay: ((Long) -> Unit)?, onChange: () -> Unit, onRemove: () -> Unit) {
    FanousCard(Modifier.fillMaxWidth().testTag("missed-${missed.id}")) {
        Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)) {
            Text(Labels.category(missed.category), style = MaterialTheme.typography.titleSmall)
            missed.note?.takeIf { it.isNotEmpty() }?.let {
                Text(it, style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content))
            }
            Text(
                if (missed.by.isMine) aunString(R.string.missed_by_me, missed.by.whenSaid()) else missed.by.line(),
                style = MaterialTheme.typography.bodySmall,
                color = quiet
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                missed.atMs?.let { Text(timeLabel(it)) }
                val start = missed.playMs
                if (start != null && onPlay != null) PlayFrom(start / SECOND) { onPlay(start) }
                SmallAction(R.string.missed_change, "missed-change-${missed.id}", enabled, onChange)
                SmallAction(R.string.missed_remove, "missed-remove-${missed.id}", enabled, onRemove)
            }
        }
    }
}

/** What the check made of a review that waits for nobody: it only recorded, or let the video through. */
@Composable
internal fun CheckedByItself(item: ReviewItem) {
    if (!item.isOnlyRecorded && !item.passedByItself) return
    FanousCard(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.testTag("checked-by-itself")) {
        Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)) {
            if (item.passedByItself) {
                val at = item.checkedAt
                Text(if (at == null) stringResource(R.string.passed) else aunString(R.string.passed_at, Labels.dayAndTime(at)))
            } else {
                Text(stringResource(R.string.recorded_nothing_held))
                Text(stringResource(if (item.route == "approve") R.string.recorded_would_pass else R.string.recorded_would_hold))
                Text(stringResource(R.string.recorded_no_decision))
            }
        }
    }
}
