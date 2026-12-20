package net.alummahnow.tv

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.format.FormatStyle
import net.alummahnow.design.components.FanousCard
import net.alummahnow.design.components.FanousMaterialKind
import net.alummahnow.design.components.fanousMaterial
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.clockTimeLabel
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.dateLabel
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.joinMeta
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.feature.viewer.R as ViewerR
import net.alummahnow.feature.viewer.islamic.AsrMethod
import net.alummahnow.feature.viewer.islamic.IslamicExperience
import net.alummahnow.feature.viewer.islamic.IslamicPrefs
import net.alummahnow.feature.viewer.islamic.Prayer
import net.alummahnow.feature.viewer.islamic.PrayerMethodCard
import net.alummahnow.feature.viewer.islamic.asrLabel
import net.alummahnow.feature.viewer.islamic.countdownLabel
import net.alummahnow.feature.viewer.islamic.hijriLabel
import net.alummahnow.feature.viewer.islamic.methodLabel
import net.alummahnow.feature.viewer.islamic.next
import net.alummahnow.feature.viewer.islamic.nextPrayerHighlight
import net.alummahnow.feature.viewer.islamic.nextPrayerLine
import net.alummahnow.feature.viewer.islamic.prayerName
import net.alummahnow.feature.viewer.islamic.shiftLabel
import net.alummahnow.feature.viewer.islamic.visibility

private val TileShape = RoundedCornerShape(FanousTokens.Radius.lg)

/** Home's prayer strip on TV: one focusable card (the D-pad lands on it like a button) that opens the prayer page. */
@Composable
internal fun TvPrayerStrip(experience: IslamicExperience, onOpen: () -> Unit) {
    val line = nextPrayerLine(experience) ?: return
    val f = LocalFanous.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        Modifier
            .widthIn(max = 720.dp)
            .fanousMaterial(if (focused) FanousMaterialKind.Selected else FanousMaterialKind.Raised, TileShape)
            .border(if (focused) 3.dp else 1.dp, if (focused) f.colors.focusRing.color else f.colors.divider.color, TileShape)
            .clip(TileShape)
            .focusProperties { canFocus = true }
            .clickable(interaction, indication = null, role = Role.Button, onClick = onOpen)
            .padding(horizontal = 20.dp, vertical = 14.dp)
            .testTag("tv-prayer-strip"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(Icons.Filled.AccessTime, contentDescription = null, tint = f.colors.accent.color)
        Text(line, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
    }
}

/** The prayer page on TV: six tiles across, the next one marked; the Qibla as a number only (no compass on a TV). */
@Composable
internal fun TvPrayerScreen(experience: IslamicExperience, onBack: () -> Unit) {
    val prefs by experience.prefs.collectAsState()
    val vis = experience.visibility(prefs)
    val day = experience.day ?: return
    val f = LocalFanous.current
    val locale = currentLocale()
    val next = day.next(experience.now())
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        TvAction(stringResource(ViewerR.string.discovery_back), initialFocus = true, onClick = onBack)
        Text(stringResource(ViewerR.string.islamic_prayer_times), style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End) {
            Text(dateLabel(day.date, FormatStyle.FULL), style = MaterialTheme.typography.titleMedium)
            Text(
                joinMeta(if (vis.hijri) hijriLabel(day.date, prefs.hijriShift) else null, prefs.city?.name?.resolve(locale)),
                style = MaterialTheme.typography.bodyLarge,
                color = f.colors.textSecondary.color
            )
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Prayer.entries.forEach { prayer ->
            val time = day.times[prayer] ?: return@forEach
            val countdown = next?.takeIf { it.first == prayer }?.second
            Column(
                Modifier
                    .weight(1f)
                    .fanousMaterial(FanousMaterialKind.Card, TileShape)
                    .then(if (countdown != null) Modifier.nextPrayerHighlight(TileShape) else Modifier)
                    .padding(16.dp)
                    .testTag("tv-prayer-${prayer.name.lowercase()}"),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val ink = if (prayer.isPrayer) f.colors.textPrimary.color else f.colors.textSecondary.color
                Text(prayerName(prayer), style = MaterialTheme.typography.titleMedium, color = ink)
                Text(clockTimeLabel(time), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = ink)
                // "Next" over the countdown; every tile keeps two lines so the row stays one height.
                Text(
                    countdown?.let { listOf(stringResource(ViewerR.string.islamic_next), countdownLabel(it)).joinToString("\n") }.orEmpty(),
                    style = MaterialTheme.typography.labelLarge,
                    color = f.colors.accent.color,
                    minLines = 2
                )
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        val city = prefs.city
        if (vis.qibla && city != null) {
            FanousCard(Modifier.weight(1f).testTag("tv-qibla")) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.Explore, contentDescription = null, tint = f.colors.accent.color, modifier = Modifier.size(28.dp))
                    Text(
                        aunString(ViewerR.string.islamic_qibla_from_city, city.name.resolve(locale)),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        isolate(aunString(ViewerR.string.islamic_qibla_degrees, city.qiblaDegrees)),
                        style = MaterialTheme.typography.displayMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        stringResource(ViewerR.string.islamic_qibla_from_north),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(bottom = 10.dp)
                    )
                }
            }
        }
        PrayerMethodCard(day, prefs, onOpenCredit = null, modifier = Modifier.weight(1f))
    }
}

/** The one "Islamic features" row in TV Settings (UNIFY §1): "Islamic features: On" with its subtitle; opens the page. */
@Composable
internal fun TvIslamicSettingsRow(experience: IslamicExperience, onOpen: () -> Unit) {
    if (!experience.switches.any) return
    val prefs by experience.prefs.collectAsState()
    val title = stringResource(ViewerR.string.islamic_title)
    val state = stringResource(if (prefs.enabled) ViewerR.string.islamic_on else ViewerR.string.islamic_off)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TvAction(AunFormat.format(stringResource(ViewerR.string.islamic_row_value), currentLocale(), title, state), Modifier.testTag("tv-islamic-row"), onClick = onOpen)
        Text(
            stringResource(ViewerR.string.islamic_subtitle),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * The Islamic features page on TV: Back, the master switch at the top, then its rows as focusable buttons in a
 * wrapping grid. Choices cycle on each press (Asr, the Hijri shift). A TV has no location and no notifications, so
 * "Use my location" and reminders are phone and tablet only.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TvIslamicSettings(experience: IslamicExperience, onBack: () -> Unit) {
    val s = experience.switches
    if (!s.any) return
    val prefs by experience.prefs.collectAsState()
    val locale = currentLocale()
    val on = stringResource(ViewerR.string.islamic_on)
    val off = stringResource(ViewerR.string.islamic_off)
    val pattern = stringResource(ViewerR.string.islamic_row_value)
    fun state(value: Boolean) = if (value) on else off
    fun row(title: String, value: String) = AunFormat.format(pattern, locale, title, value)
    Column(verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.testTag("tv-islamic-settings")) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            TvAction(stringResource(ViewerR.string.discovery_back), onClick = onBack)
            Text(stringResource(ViewerR.string.islamic_title), style = MaterialTheme.typography.headlineLarge)
        }
        TvAction(row(stringResource(ViewerR.string.islamic_title), state(prefs.enabled)), Modifier.testTag("tv-islamic-master"), initialFocus = true) {
            experience.update { it.copy(enabled = !it.enabled) }
        }
        Text(
            stringResource(ViewerR.string.islamic_subtitle),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (prefs.enabled) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (s.prayerTimes || s.qibla) {
                    TvAction(row(stringResource(ViewerR.string.islamic_city), prefs.city?.name?.resolve(locale).orEmpty())) {}
                }
                if (s.prayerTimes) {
                    TvAction(row(stringResource(ViewerR.string.islamic_method), methodLabel(experience.day, prefs))) {}
                    TvAction(row(stringResource(ViewerR.string.islamic_asr), asrLabel(prefs.asr)), Modifier.testTag("tv-islamic-asr")) {
                        experience.update { it.copy(asr = AsrMethod.entries[(it.asr.ordinal + 1) % AsrMethod.entries.size]) }
                    }
                    TvAction(row(stringResource(ViewerR.string.islamic_pause), state(prefs.pauseAtPrayer))) {
                        experience.update { it.copy(pauseAtPrayer = !it.pauseAtPrayer) }
                    }
                }
                if (s.qibla) {
                    TvAction(row(stringResource(ViewerR.string.islamic_qibla), state(prefs.qibla))) { experience.update { it.copy(qibla = !it.qibla) } }
                }
                if (s.hijriCalendar) {
                    TvAction(row(stringResource(ViewerR.string.islamic_hijri), state(prefs.hijri))) { experience.update { it.copy(hijri = !it.hijri) } }
                    if (prefs.hijri) {
                        TvAction(row(stringResource(ViewerR.string.islamic_hijri_shift), shiftLabel(prefs.hijriShift))) {
                            experience.update { it.copy(hijriShift = nextShift(it.hijriShift)) }
                        }
                    }
                }
                if (s.ramadanMode && s.prayerTimes && s.hijriCalendar) {
                    TvAction(row(stringResource(ViewerR.string.islamic_ramadan), state(prefs.ramadan))) {
                        experience.update { it.copy(ramadan = !it.ramadan) }
                    }
                }
            }
            if (s.prayerTimes) {
                Text(
                    stringResource(ViewerR.string.islamic_asr_helper),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** −2 … +2, then back to −2. */
private fun nextShift(shift: Int): Int =
    IslamicPrefs.HIJRI_SHIFTS.let { if (shift >= it.last) it.first else shift + 1 }
