package net.alummahnow.player.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import java.util.Locale
import net.alummahnow.core.bridge.SafeInput
import net.alummahnow.core.bridge.media.QURAN_CREDIT_AR
import net.alummahnow.core.bridge.media.QURAN_CREDIT_EN
import net.alummahnow.core.bridge.media.QuranCaptionCredit
import net.alummahnow.player.R
import net.alummahnow.player.captions.JOINING_SPACE
import net.alummahnow.player.captions.rememberVowelMarkFont

/** A cue on screen, and the parts of its text the vowel marks font may draw. */
internal data class CaptionCue(val credit: QuranCaptionCredit, val vowelMarks: List<IntRange> = emptyList())

/**
 * Renders active cues from the same listener that updates the player chrome. [maxHeight] is the room the controls leave
 * while they show: a caption that needs more is drawn smaller, never under [SMALLEST_CAPTION], and without its credit where
 * both have no room; the credit is back when the controls go. Null leaves its size alone.
 */
@Composable
internal fun CueOverlay(
    cues: List<CaptionCue>,
    linkCredits: Boolean,
    modifier: Modifier,
    bottomPadding: Dp,
    sidePadding: Dp,
    maxHeight: Dp?,
    onOpenCredit: (Context, String) -> Unit,
    style: CaptionStyle = CaptionStyle()
) {
    val font = rememberVowelMarkFont(style.vowelMarks)?.let { remember(it) { FontFamily(it) } }
    // Over the shade behind the controls, which would dim it. Text takes no touches, so the timeline keeps its own.
    val band = modifier.zIndex(1f).padding(bottom = bottomPadding, start = sidePadding, end = sidePadding)
        .then(if (maxHeight == null) Modifier else Modifier.heightIn(max = maxHeight))
    val fit = maxHeight != null
    if (!linkCredits) {
        val text = buildAnnotatedString {
            cues.forEachIndexed { index, cue ->
                if (index > 0) append("\n")
                append(cue.drawnWith(font))
            }
        }
        if (text.isNotBlank()) CaptionText(text, style, fit, band)
        return
    }

    val creditFits = maxHeight == null ||
        maxHeight >= (TWO_SMALLEST_LINES + with(LocalDensity.current) { CREDIT_LINE.toDp() }) * cues.size
    Column(band, horizontalAlignment = Alignment.CenterHorizontally) {
        for (cue in cues) {
            if (cue.credit.credited && creditFits) {
                CreditedCue(cue.credit, cue.drawnWith(font), style, fit, onOpenCredit, Modifier.weight(1f, fill = false))
            } else if (cue.credit.text.isNotBlank()) {
                CaptionText(cue.drawnWith(font), style, fit, Modifier.weight(1f, fill = false))
            }
        }
    }
}

private fun CaptionCue.drawnWith(font: FontFamily?): AnnotatedString {
    if (font == null || vowelMarks.isEmpty()) return AnnotatedString(credit.text)
    val drawn = StringBuilder(credit.text)
    for (run in vowelMarks) run.filter { drawn[it] == ' ' }.forEach { drawn[it] = JOINING_SPACE }
    return AnnotatedString(drawn.toString(), vowelMarks.map { AnnotatedString.Range(SpanStyle(fontFamily = font), it.first, it.last + 1) })
}

@Composable
private fun CaptionText(text: AnnotatedString, style: CaptionStyle, fit: Boolean, modifier: Modifier = Modifier) {
    val base = MaterialTheme.typography.bodyLarge
    val size = base.fontSize * style.scale
    // The height of the letters as they are seen: with a larger system text this is fewer sp.
    val smallest = with(LocalDensity.current) { SMALLEST_CAPTION.toSp() }.let { if (it < size) it else size }
    Text(
        text = text,
        color = style.color.color,
        autoSize = if (fit) FitText(smallest, size) else null,
        style = base.copy(
            textDirection = TextDirection.Content,
            fontSize = size,
            // Relative, so the lines close up with the letters.
            lineHeight = when {
                text.spanStyles.isEmpty() -> (base.lineHeight.value / base.fontSize.value).em
                fit -> VOWEL_MARKS_LINE_CLOSE
                else -> VOWEL_MARKS_LINE
            },
            // The first row keeps its whole height, so its highest marks stay inside the box
            lineHeightStyle = if (text.spanStyles.isEmpty()) base.lineHeightStyle else KEEP_FIRST_ROW
        ),
        textAlign = TextAlign.Center,
        overflow = if (fit) TextOverflow.Ellipsis else TextOverflow.Clip,
        modifier = modifier
            .semantics { this.text = AnnotatedString(text.text.replace(JOINING_SPACE, ' ')) }
            .background(Color.Black.copy(alpha = style.background.alpha), MaterialTheme.shapes.small)
            .padding(horizontal = 10.dp, vertical = if (fit) 2.dp else 4.dp)
    )
}

/**
 * The largest size at which the whole text fits; at [smallest] the end of a longer one is left out. Compose's own steps
 * take a text that ends in "…" for one that fits, however tall it is.
 */
internal data class FitText(private val smallest: TextUnit, private val largest: TextUnit) : TextAutoSize {
    override fun TextAutoSizeLayoutScope.getFontSize(constraints: Constraints, text: AnnotatedString): TextUnit {
        var size = largest.value
        while (size > smallest.value) {
            val laid = performLayout(constraints, text, size.sp)
            val isWhole = !laid.hasVisualOverflow && !laid.isLineEllipsized(laid.lineCount - 1)
            if (isWhole && laid.multiParagraph.height <= constraints.maxHeight) return size.sp
            size -= STEP
        }
        return smallest
    }

    private companion object {
        const val STEP = 0.5f
    }
}

private val SMALLEST_CAPTION = 12.dp

/** The vowel marks font's own line: marks stand well above and below the letters. */
private val VOWEL_MARKS_LINE = 2.25.em

private val KEEP_FIRST_ROW =
    LineHeightStyle(LineHeightStyle.Alignment.Proportional, LineHeightStyle.Trim.FirstLineTop)

/** The same between the controls, where the letters keep more of the room. */
private val VOWEL_MARKS_LINE_CLOSE = 1.6.em

/** Two lines of [SMALLEST_CAPTION] in their box, Arabic ones, which are the taller. */
private val TWO_SMALLEST_LINES = 48.dp
private val CREDIT_LINE = 22.sp

@Composable
private fun CreditedCue(
    cue: QuranCaptionCredit,
    text: AnnotatedString,
    style: CaptionStyle,
    fit: Boolean,
    onOpenCredit: (Context, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val language = checkNotNull(cue.language)
    val url = checkNotNull(cue.url)
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val description = remember(context, configuration, language) {
        val config = Configuration(configuration).apply { setLocale(Locale.forLanguageTag(language)) }
        context.createConfigurationContext(config).getString(R.string.aun_player_quran_credit_browser)
    }
    val arabic = language == "ar"
    Column(modifier, horizontalAlignment = if (arabic) AbsoluteAlignment.Left else AbsoluteAlignment.Right) {
        if (text.isNotBlank()) CaptionText(text, style, fit, Modifier.weight(1f, fill = false))
        Box(
            Modifier
                // Between the controls the row is as low as its text; Compose still takes touches 48 dp around it.
                .sizeIn(minWidth = 48.dp, minHeight = if (fit) 0.dp else 48.dp)
                .clickable { onOpenCredit(context, url) }
                .semantics { contentDescription = description },
            contentAlignment = Alignment.TopCenter
        ) {
            Text(
                text = if (arabic) QURAN_CREDIT_AR else QURAN_CREDIT_EN,
                color = Color.White,
                style = MaterialTheme.typography.labelSmall.copy(textDirection = TextDirection.Content),
                textDecoration = TextDecoration.Underline,
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.8f), MaterialTheme.shapes.small)
                    .padding(horizontal = 10.dp, vertical = 2.dp)
            )
        }
    }
}

internal fun openQuranCredit(context: Context, url: String) {
    if (!SafeInput.isSafeBrowserUrl(url)) return
    val uri = Uri.parse(url)
    try {
        CustomTabsIntent.Builder().build().launchUrl(context, uri)
    } catch (_: ActivityNotFoundException) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: ActivityNotFoundException) {
            // Some devices have no browser installed.
        }
    }
}
