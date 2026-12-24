package net.alummahnow.admin.board

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Mail
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import net.alummahnow.admin.R
import net.alummahnow.core.bridge.admin.AdminAccountAction
import net.alummahnow.core.bridge.admin.AdminAnswer
import net.alummahnow.core.bridge.admin.AdminChoice
import net.alummahnow.core.bridge.admin.AdminDecision
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.format.aunString
import net.alummahnow.design.theme.FanousTokens

/** What a sheet holds until it is sent: words and a choice. */
internal class Draft(text: String = "", choice: String? = null) {
    var text by mutableStateOf(text)
    var choice by mutableStateOf(choice)
    val written: String get() = text.trim()
}

/**
 * Asks before something is done, and for what it needs. It stays open until the server has taken it, so nothing written is lost: it
 * closes by Cancel once something is written, and not at all while it is on its way.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AskSheet(draft: Draft, action: ServerAction, tag: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val sheet = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { it != SheetValue.Hidden || (action.sending == null && draft.written.isEmpty()) }
    )
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, modifier = Modifier.testTag(tag)) { content() }
}

@Composable
private fun SheetPage(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(FanousTokens.Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
    ) { content() }
}

@Composable
private fun SheetButtons(id: String, label: String, isReady: Boolean, action: ServerAction, onCancel: () -> Unit, onSend: () -> Unit) {
    val idle = action.sending == null
    RefusalLine(id, action)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)) {
        FanousButton(stringResource(R.string.cancel), onCancel, Modifier.weight(1f).testTag("sheet-cancel"), enabled = idle)
        FanousButton(
            label,
            onSend,
            Modifier.weight(1f).testTag("sheet-send"),
            kind = FanousButtonKind.Primary,
            enabled = idle && isReady
        )
    }
}

@Composable
private fun WordsField(draft: Draft, name: String, longest: Int = Int.MAX_VALUE) {
    OutlinedTextField(
        draft.text,
        { draft.text = it.take(longest) },
        Modifier.fillMaxWidth().testTag("sheet-text"),
        label = { Text(name) },
        minLines = 3,
        maxLines = 10
    )
}

@Composable
private fun Choices(draft: Draft, options: List<AdminChoice>) {
    DividedRows(options) { option ->
        ChoiceRow(option.name, option.id == draft.choice, Modifier.testTag("choice-${option.id}")) { draft.choice = option.id }
    }
}

/** Before an answer that takes something away, and for what an answer needs: a reply, a reason or a category. */
@Composable
internal fun AnswerSheet(state: BoardState, item: AdminDecision, answer: AdminAnswer, onDismiss: () -> Unit) {
    val draft = remember(item.id, answer) { Draft() }
    AskSheet(draft, state.action, "answer-sheet", onDismiss) { AnswerForm(state, item, answer, draft, onDismiss) }
}

@Composable
internal fun AnswerForm(state: BoardState, item: AdminDecision, answer: AdminAnswer, draft: Draft, onDismiss: () -> Unit) {
    SheetPage {
        AnswerQuestion(item, answer)
        val needs = item.needs(answer)
        if (needs == AdminAnswer.Needs.TEXT || needs == AdminAnswer.Needs.TEXT_OR_NOTHING) {
            WordsField(draft, answerField(answer, isNeeded = needs == AdminAnswer.Needs.TEXT))
        }
        if (needs == AdminAnswer.Needs.CHOICE) Choices(draft, item.choices)
        if (answer.mayNeedSignIn(item)) IconLine(Icons.Outlined.Key, stringResource(R.string.board_answer_sign_in))
        val isReady = when (needs) {
            AdminAnswer.Needs.NOTHING, AdminAnswer.Needs.TEXT_OR_NOTHING -> true
            AdminAnswer.Needs.TEXT -> draft.written.isNotEmpty()
            AdminAnswer.Needs.CHOICE -> draft.choice != null
        }
        SheetButtons(item.id, stringResource(answer.label), isReady, state.action, onDismiss) {
            state.launch {
                val text = draft.written.takeIf { it.isNotEmpty() }
                if (state.decisions.answer(item, answer, text, draft.choice)) onDismiss()
            }
        }
    }
}

@Composable
private fun AnswerQuestion(item: AdminDecision, answer: AdminAnswer) {
    Text(stringResource(answer.label), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
    answer.question?.let { Text(aunString(it, item.name(LocalResources.current)), color = muted) }
}

@Composable
private fun answerField(answer: AdminAnswer, isNeeded: Boolean): String = stringResource(
    when {
        answer == AdminAnswer.REPLY -> R.string.board_answer_reply_text
        isNeeded -> R.string.board_answer_decline_text
        else -> R.string.board_answer_decline_optional
    }
)

/** Something done to a person or a channel, and what it needs: a reason, a tier, words for the record. */
class AccountAsk(val action: AdminAccountAction, val target: AccountTarget, val tier: String? = null)

@Composable
internal fun AccountSheet(state: BoardState, ask: AccountAsk, onDismiss: () -> Unit) {
    val draft = remember(ask) { Draft() }
    LaunchedEffect(ask) {
        state.action.forgetRefusal()
        if (ask.action == AdminAccountAction.TIER) state.people.loadTiers()
    }
    AskSheet(draft, state.action, "account-sheet", onDismiss) { AccountForm(state, ask, draft, onDismiss) }
}

@Composable
internal fun AccountForm(state: BoardState, ask: AccountAsk, draft: Draft, onDismiss: () -> Unit) = SheetPage {
    val action = ask.action
    val words = action.words
    Text(stringResource(words.name), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
    Text(ask.target.name, style = MaterialTheme.typography.titleMedium)
    Text(stringResource(words.about), color = muted)
    AccountChoices(state, ask, draft)
    if (action.text != AdminAccountAction.Need.NOTHING) {
        val isNeeded = action.text == AdminAccountAction.Need.ALWAYS
        WordsField(draft, stringResource(if (isNeeded) R.string.board_account_reason else R.string.board_account_note), LONGEST)
        action.reader?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = muted) }
    }
    if (action == AdminAccountAction.WARN) {
        val isArabic = state.people.emailLanguage(ask.target) == "ar"
        IconLine(
            Icons.Outlined.Mail,
            stringResource(if (isArabic) R.string.board_person_warn_email_ar else R.string.board_person_warn_email_en)
        )
    }
    val isWritten = action.text != AdminAccountAction.Need.ALWAYS || draft.written.isNotEmpty()
    val isReady = isWritten && (!action.isChosen || draft.choice != null)
    SheetButtons(ask.target.id, stringResource(words.name), isReady, state.action, onDismiss) {
        state.launch {
            val text = draft.written.takeIf { it.isNotEmpty() }
            if (state.people.change(action, ask.target, draft.choice, text)) onDismiss()
        }
    }
}

@Composable
private fun AccountChoices(state: BoardState, ask: AccountAsk, draft: Draft) {
    val res = LocalResources.current
    when (ask.action) {
        AdminAccountAction.WARN -> Choices(draft, WARNING_REASONS.map { AdminChoice(it, res.word(BoardCodes.WHY, "reports.$it")) })
        AdminAccountAction.VERIFY -> Choices(
            draft,
            listOf(
                AdminChoice("scholar", stringResource(R.string.board_channel_kind_scholar)),
                AdminChoice("institution", stringResource(R.string.board_channel_kind_institution))
            )
        )
        AdminAccountAction.TIER -> {
            val tiers = state.people.tiers
            val failure = tiers.failure
            when {
                tiers.value != null -> Choices(draft, tiers.value.orEmpty().filter { it.id != ask.tier })
                failure != null -> FailureCard(failure) { state.launch { state.people.loadTiers() } }
                else -> LoadingCard()
            }
        }
        else -> Unit
    }
}

/** The server's own list. */
private val WARNING_REASONS = listOf("inappropriate", "spam", "harassment", "copyright", "misinformation", "other")

/** The server refuses longer ones. */
private const val LONGEST = 500
