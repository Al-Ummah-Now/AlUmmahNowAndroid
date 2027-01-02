package net.alummahnow.viewer.ads

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.LocalDate
import java.time.format.FormatStyle
import net.alummahnow.core.bridge.ads.AdItem
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FanousCardShape
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.dateLabel
import net.alummahnow.design.format.isolate
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.viewer.R

/** "About this ad": who it is from and who paid, why it is shown, and what is not used. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AboutAdDialog(ad: AdItem, onReport: () -> Unit, onHide: () -> Unit, onDismiss: () -> Unit) {
    val title = stringResource(R.string.ad_about)
    val sponsor = isolate(ad.sponsor.name)
    val paidBy = ad.paidBy
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.padding(16.dp).widthIn(max = 480.dp).fillMaxWidth().semantics { paneTitle = title }.testTag("ad-about-dialog"),
            shape = FanousCardShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 12.dp, top = 12.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    IconButton(onClick = onDismiss, modifier = Modifier.testTag("ad-about-close")) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.ad_close))
                    }
                }
                Part(
                    R.string.ad_about_from,
                    when {
                        paidBy != null -> aunString(R.string.ad_about_paid_by, sponsor, isolate(paidBy))
                        ad.sponsor.isOwn -> aunString(R.string.ad_about_own, sponsor)
                        else -> aunString(R.string.ad_about_paid, sponsor)
                    }
                )
                val (first, last) = ad.days
                val hasYear = first.year != last.year
                Part(R.string.ad_about_why, aunString(R.string.ad_about_why_body, dayLabel(first, hasYear), dayLabel(last, hasYear)))
                val unused = stringResource(R.string.ad_about_not_used_body)
                Part(
                    R.string.ad_about_not_used,
                    if (ad.sponsor.isOwn) unused else unused + " " + aunString(R.string.ad_about_totals, sponsor)
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FanousButton(
                        stringResource(R.string.ad_report),
                        onReport,
                        Modifier.testTag("ad-about-report"),
                        icon = Icons.Outlined.Flag,
                        wrap = true
                    )
                    FanousButton(
                        stringResource(R.string.ad_hide),
                        onHide,
                        Modifier.testTag("ad-about-hide"),
                        kind = FanousButtonKind.Ghost,
                        wrap = true
                    )
                }
            }
        }
    }
}

@Composable
private fun Part(title: Int, body: String) {
    val colors = LocalFanous.current.colors
    Column(Modifier.padding(end = 12.dp).semantics(mergeDescendants = true) {}) {
        Text(stringResource(title), style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary.color)
        Text(body, style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary.color)
    }
}

/** "January 5"; with the year only when the ad runs into another one. */
@Composable
private fun dayLabel(day: LocalDate, hasYear: Boolean): String =
    if (hasYear) dateLabel(day, FormatStyle.LONG) else AunFormat.monthDay(day, currentLocale())
