package net.alummahnow.admin.review

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PanTool
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import net.alummahnow.admin.R
import net.alummahnow.admin.board.PlayFrom
import net.alummahnow.admin.media.PlayerPosition
import net.alummahnow.admin.media.PrivateMedia
import net.alummahnow.admin.ui.Labels
import net.alummahnow.admin.ui.MinTarget
import net.alummahnow.core.bridge.admin.FlagMoment
import net.alummahnow.core.bridge.admin.HoldCause
import net.alummahnow.core.bridge.admin.MarkedText
import net.alummahnow.core.bridge.admin.ReviewDetail
import net.alummahnow.core.bridge.admin.ReviewFinding
import net.alummahnow.core.bridge.admin.ReviewItem
import net.alummahnow.core.bridge.admin.ReviewSubject
import net.alummahnow.core.bridge.admin.Sureness
import net.alummahnow.core.bridge.admin.decisive
import net.alummahnow.core.bridge.admin.isAboutPicture
import net.alummahnow.core.bridge.admin.moment
import net.alummahnow.core.bridge.admin.orderedFindings
import net.alummahnow.core.bridge.admin.sureness
import net.alummahnow.core.bridge.admin.wasFoundInAnotherThan
import net.alummahnow.core.bridge.admin.words
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousCard
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.joinMeta
import net.alummahnow.design.format.numberLabel
import net.alummahnow.design.format.percentLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

/** Why a picture that was checked cannot be shown. */
enum class LostPicture { GONE, FAILED }

private const val MS = 1000L

/** A check of a long video can find a hundred frames. */
private const val FIRST_FLAGS = 12
private val PICTURE_WIDTH = 240.dp
private val SIDE_BY_SIDE = 560.dp
private val quiet: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant

/** Everything the check found, each with what it is about. Without [onPlay] nothing can be played, or not before it is shown. */
@Composable
internal fun FlagList(
    detail: ReviewDetail,
    state: ReviewUiState,
    blurred: Boolean,
    online: Boolean,
    onPlay: ((Long) -> Unit)?,
    position: PlayerPosition,
    actions: AnswerActions
) {
    val flags = remember(detail) { detail.orderedFindings }
    val decisive = remember(detail) { detail.decisive }
    var showsAll by rememberSaveable(detail.item.id) { mutableStateOf(false) }
    if (flags.isEmpty()) Text(stringResource(nothingFound(detail.item)), color = quiet, modifier = Modifier.testTag("flags-none"))
    PicturesLine(detail.item)
    if (detail.answers != null) AnswersIntro(detail)
    Column(Modifier.padding(top = FanousTokens.Spacing.sm), verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)) {
        (if (showsAll) flags else flags.take(FIRST_FLAGS)).forEach { flag ->
            key(flag.id) {
                val held = if (detail.item.isOnlyRecorded) R.string.flag_would_hold else R.string.flag_held
                FlagCard(flag, detail.subject, held.takeIf { flag.id in decisive }, state, blurred, onPlay) {
                    if (detail.answers != null) FlagAnswerRow(flag, state, online, actions)
                }
            }
        }
        if (!showsAll && flags.size > FIRST_FLAGS) {
            FanousButton(
                aunString(R.string.flags_more, numberLabel((flags.size - FIRST_FLAGS).toLong())),
                { showsAll = true },
                Modifier.heightIn(min = MinTarget).testTag("flags-more")
            )
        }
        detail.answers?.let { WholeAnswers(detail, it, state, online, onPlay, position.takeIf { onPlay != null }, actions) }
    }
}

private fun nothingFound(item: ReviewItem): Int = when {
    item.holdCause == HoldCause.CHECK_FAILED || item.holdCause == HoldCause.BUDGET -> R.string.flags_unfinished
    item.status == "checking" -> R.string.flags_not_yet
    else -> R.string.flags_none
}

/** How many pictures were checked and why some were not; nothing from a server that does not say, and for words alone. */
@Composable
private fun PicturesLine(item: ReviewItem) {
    val checked = item.picturesChecked ?: 0
    val skipped = item.picturesSkipped ?: 0
    if (checked + skipped == 0) return
    val line = aunPlural(R.plurals.flags_pictures, checked, checked)
    val left = if (skipped > 0) " " + aunString(R.string.flags_skipped, numberLabel(skipped.toLong())) else ""
    Text(line + left, style = MaterialTheme.typography.bodySmall, color = quiet, modifier = Modifier.testTag("flags-pictures"))
}

/**
 * One thing the check found: the picture or the words it is about, when that is, how sure the check was and its own
 * sentence. Pictures and spoken words of a sensitive item stay covered until it is shown.
 */
@Composable
private fun FlagCard(
    flag: ReviewFinding,
    subject: ReviewSubject?,
    held: Int?,
    state: ReviewUiState,
    blurred: Boolean,
    onPlay: ((Long) -> Unit)?,
    /** Whether it is right, on a server that takes answers. */
    answer: @Composable () -> Unit
) {
    FanousCard(Modifier.fillMaxWidth().testTag("flag-${flag.id}")) {
        Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)) {
            if (held != null) {
                val color = LocalFanous.current.colors.accent.color
                MarkLine(Icons.Outlined.PanTool, stringResource(held), color, Modifier.testTag("flag-held"))
            }
            if (!flag.isAboutPicture) {
                FlagFacts(flag, subject, blurred, onPlay)
            } else {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    if (maxWidth >= SIDE_BY_SIDE) {
                        Row(horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg)) {
                            FlagPicture(flag, state, blurred, Modifier.width(PICTURE_WIDTH))
                            Box(Modifier.weight(1f)) { FlagFacts(flag, subject, blurred, onPlay) }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)) {
                            FlagPicture(flag, state, blurred, Modifier.fillMaxWidth())
                            FlagFacts(flag, subject, blurred, onPlay)
                        }
                    }
                }
            }
            answer()
        }
    }
}

@Composable
private fun FlagPicture(flag: ReviewFinding, state: ReviewUiState, blurred: Boolean, modifier: Modifier) {
    val bytes = state.frames[flag.mediaKey]
    val lost = if (flag.mediaKey == null) LostPicture.GONE else state.lost[flag.mediaKey]
    val bitmap = remember(bytes, blurred) { bytes?.let { PrivateMedia.decode(it, blurred)?.asImageBitmap() } }
    val shape = Modifier.clip(MaterialTheme.shapes.small)
    // Bytes that are no picture count as not loaded.
    val why = if (bitmap == null && bytes != null) LostPicture.FAILED else lost
    if (why != null) {
        Box(
            modifier.then(shape).background(MaterialTheme.colorScheme.surfaceVariant).heightIn(min = 96.dp)
                .padding(FanousTokens.Spacing.md).testTag("flag-no-picture"),
            contentAlignment = Alignment.Center
        ) {
            Text(
                stringResource(if (why == LostPicture.GONE) R.string.flag_no_picture else R.string.flag_picture_failed),
                style = MaterialTheme.typography.bodySmall,
                color = quiet,
                textAlign = TextAlign.Center
            )
        }
        return
    }
    val label = if (blurred) stringResource(R.string.flag_covered) else flagPlace(flag)
    Box(
        modifier.then(shape).aspectRatio(16f / 9f).background(Color.Black).semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        if (bitmap == null) {
            CircularProgressIndicator(Modifier.size(30.dp))
        } else {
            Image(
                bitmap,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                filterQuality = if (blurred) FilterQuality.Low else FilterQuality.Medium
            )
        }
    }
}

@Composable
private fun FlagFacts(flag: ReviewFinding, subject: ReviewSubject?, blurred: Boolean, onPlay: ((Long) -> Unit)?) {
    Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
        Column {
            Text(
                Labels.category(flag.category),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { heading() }
            )
            Text(joinMeta(flagPlace(flag), surenessLabel(flag)), style = MaterialTheme.typography.bodySmall, color = quiet)
        }
        flag.moment?.let { moment ->
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                Text(momentLabel(moment), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("flag-time"))
                if (onPlay != null) PlayFrom(moment.play / MS) { onPlay(moment.play) }
            }
        }
        val quran = flag.quranRef
        val words = flag.words
        if (quran != null) {
            Text(aunString(R.string.flag_quran, isolate(quran)), style = MaterialTheme.typography.bodyMedium)
        } else if (words != null) {
            if (flag.wasFoundInAnotherThan(subject)) EarlierText()
            if (blurred && flag.source == "transcript") {
                Text(stringResource(R.string.flag_covered), color = quiet, modifier = Modifier.testTag("flag-covered"))
            } else {
                MarkedPassage(words)
            }
            if (words.isCut) Text(stringResource(R.string.flag_cut), style = MaterialTheme.typography.bodySmall, color = quiet)
        }
        flag.rationale?.takeIf { it.isNotBlank() }?.let { CheckSaid(it) }
    }
}

private val FIELDS = mapOf(
    "title" to R.string.flag_field_title,
    "description" to R.string.flag_field_description,
    "tags" to R.string.flag_field_tags
)

@Composable
private fun flagPlace(flag: ReviewFinding): String =
    FIELDS[flag.field].takeIf { flag.source == "metadata" }?.let { stringResource(it) } ?: Labels.source(flag.source)

/** "Very sure (91%)". */
@Composable
internal fun surenessLabel(flag: ReviewFinding): String {
    val words = when (flag.sureness) {
        Sureness.VERY -> R.string.flag_sure_very
        Sureness.FAIRLY -> R.string.flag_sure_fairly
        Sureness.UNSURE -> R.string.flag_sure_unsure
        Sureness.WEAK -> R.string.flag_sure_weak
    }
    return aunString(R.string.flag_sure, stringResource(words), percentLabel(flag.score))
}

/** "0:24 to 0:29", "About 0:24" or "Somewhere from 0:00 to 1:10". */
@Composable
internal fun momentLabel(moment: FlagMoment): String {
    val from = isolate(Labels.position(moment.from))
    val range = moment.to?.let { aunString(R.string.flag_range, from, isolate(Labels.position(it))) } ?: from
    return when (moment.kind) {
        FlagMoment.Kind.EXACT -> range
        FlagMoment.Kind.ABOUT -> aunString(R.string.flag_time_about, range)
        FlagMoment.Kind.PASSAGE -> aunString(R.string.flag_time_passage, range)
    }
}

/**
 * A checked passage in its own reading direction, with the flagged words marked in it by weight, a line under them and
 * colour. TalkBack reads the passage whole, then the marked words.
 */
@Composable
internal fun MarkedPassage(words: MarkedText, isQuoted: Boolean = true) {
    val mark = SpanStyle(
        fontWeight = FontWeight.Bold,
        textDecoration = TextDecoration.Underline,
        background = LocalFanous.current.colors.accent.color.copy(alpha = 0.22f)
    )
    val text = buildAnnotatedString {
        append(words.before)
        withStyle(mark) { append(words.words) }
        append(words.after)
        if (words.isCut) append("…")
    }
    val marked = if (words.words.isEmpty()) null else aunString(R.string.flag_marked, isolate(words.words))
    CompositionLocalProvider(LocalLayoutDirection provides if (isRightToLeft(words.whole)) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)) {
            if (isQuoted) Box(Modifier.width(3.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outline))
            Text(
                text,
                style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                modifier = Modifier.weight(1f).testTag("flag-words").semantics { marked?.let { stateDescription = it } }
            )
        }
    }
}

/** By the first letter that has a direction, as the web's `dir="auto"`. */
internal fun isRightToLeft(text: String): Boolean = text.codePoints().toArray().asList().firstNotNullOfOrNull {
    when (Character.getDirectionality(it)) {
        Character.DIRECTIONALITY_LEFT_TO_RIGHT -> false
        Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> true
        else -> null
    }
} ?: false

/** The flag was made before the text was changed. */
@Composable
internal fun EarlierText() =
    MarkLine(Icons.Outlined.History, stringResource(R.string.flag_earlier_text), quiet, Modifier.testTag("flag-earlier-text"))

@Composable
private fun MarkLine(icon: ImageVector, words: String, color: Color, modifier: Modifier) {
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
        Text(words, style = MaterialTheme.typography.labelLarge, color = color)
    }
}

/** The check's own [sentence]. It writes in English only, and an Arabic page says so. */
@Composable
internal fun CheckSaid(sentence: String) {
    Column(Modifier.fillMaxWidth().padding(top = FanousTokens.Spacing.sm).semantics(mergeDescendants = true) {}.testTag("flag-said")) {
        Text(
            stringResource(if (isRightToLeft(sentence)) R.string.flag_said else R.string.flag_said_in_english),
            style = MaterialTheme.typography.bodySmall,
            color = quiet
        )
        Text(
            sentence,
            style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
            modifier = Modifier.fillMaxWidth()
        )
    }
}
