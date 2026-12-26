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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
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

/**
 * Renders active cues from the same listener that updates the player chrome. [maxHeight] is the room the controls leave
 * while they show: a caption that needs more is drawn smaller, so all of it stays readable; null leaves its size alone.
 */
@Composable
internal fun CueOverlay(
    cues: List<QuranCaptionCredit>,
    linkCredits: Boolean,
    modifier: Modifier,
    bottomPadding: Dp,
    maxHeight: Dp?,
    onOpenCredit: (Context, String) -> Unit,
    style: CaptionStyle = CaptionStyle()
) {
    // Over the shade behind the controls, which would dim it. Text takes no touches, so the timeline keeps its own.
    val band = modifier.zIndex(1f).padding(bottom = bottomPadding, start = 24.dp, end = 24.dp)
        .then(if (maxHeight == null) Modifier else Modifier.heightIn(max = maxHeight))
    val fit = maxHeight != null
    if (!linkCredits) {
        val text = cues.joinToString("\n") { it.text }
        if (text.isNotBlank()) CaptionText(text, style, fit, band)
        return
    }

    Column(band, horizontalAlignment = Alignment.CenterHorizontally) {
        for (cue in cues) {
            if (cue.credited) {
                CreditedCue(cue, style, fit, onOpenCredit, Modifier.weight(1f, fill = false))
            } else if (cue.text.isNotBlank()) {
                CaptionText(cue.text, style, fit, Modifier.weight(1f, fill = false))
            }
        }
    }
}

@Composable
private fun CaptionText(text: String, style: CaptionStyle, fit: Boolean, modifier: Modifier = Modifier) {
    val base = MaterialTheme.typography.bodyLarge
    val size = base.fontSize * style.scale
    Text(
        text = text,
        color = style.color.color,
        autoSize = if (fit) TextAutoSize.StepBased(minFontSize = SMALLEST_CAPTION, maxFontSize = size, stepSize = 0.5.sp) else null,
        style = base.copy(
            textDirection = TextDirection.Content,
            fontSize = size,
            // Relative, so the lines close up with the letters.
            lineHeight = (base.lineHeight.value / base.fontSize.value).em
        ),
        textAlign = TextAlign.Center,
        modifier = modifier
            .background(Color.Black.copy(alpha = style.background.alpha), MaterialTheme.shapes.small)
            .padding(horizontal = 10.dp, vertical = if (fit) 2.dp else 4.dp)
    )
}

private val SMALLEST_CAPTION = 8.sp

@Composable
private fun CreditedCue(
    cue: QuranCaptionCredit,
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
        if (cue.text.isNotBlank()) CaptionText(cue.text, style, fit, Modifier.weight(1f, fill = false))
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
