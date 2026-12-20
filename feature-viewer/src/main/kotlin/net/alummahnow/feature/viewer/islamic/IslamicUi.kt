package net.alummahnow.feature.viewer.islamic

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.FormatStyle
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FanousCard
import net.alummahnow.design.components.FanousChip
import net.alummahnow.design.components.FanousChipRow
import net.alummahnow.design.components.FanousMaterialKind
import net.alummahnow.design.components.VideoCard
import net.alummahnow.design.components.VideoCardData
import net.alummahnow.design.components.fanousMaterial
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.clockTimeLabel
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.dateLabel
import net.alummahnow.design.format.hijriDateLabel
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.joinMeta
import net.alummahnow.design.format.numberLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.feature.viewer.R

private const val MINUTES_PER_HOUR = 60L
private const val SCRIM_ALPHA = 0.8f
private const val NEXT_TINT_ALPHA = 0.14f
private const val NEXT_BORDER_ALPHA = 0.6f
private val StripShape = RoundedCornerShape(FanousTokens.Radius.lg)

@Composable
fun prayerName(prayer: Prayer): String = stringResource(
    when (prayer) {
        Prayer.FAJR -> R.string.islamic_prayer_fajr
        Prayer.SUNRISE -> R.string.islamic_prayer_sunrise
        Prayer.DHUHR -> R.string.islamic_prayer_dhuhr
        Prayer.ASR -> R.string.islamic_prayer_asr
        Prayer.MAGHRIB -> R.string.islamic_prayer_maghrib
        Prayer.ISHA -> R.string.islamic_prayer_isha
    }
)

/** "in 47 min" / «بعد ٤٧ دقيقة»; an hour or more as "in 1 h 12 min". */
@Composable
fun countdownLabel(minutes: Long): String = if (minutes < MINUTES_PER_HOUR) {
    aunPlural(R.plurals.islamic_in_minutes, minutes.toInt(), minutes.toInt())
} else {
    aunString(R.string.islamic_in_hours, (minutes / MINUTES_PER_HOUR).toInt(), (minutes % MINUTES_PER_HOUR).toInt())
}

/** The Hijri date with the viewer's shift and the era: "3 Rajab 1448 AH" / «٣ رجب ١٤٤٨ هـ». */
@Composable
fun hijriLabel(date: LocalDate, shift: Int): String =
    aunString(R.string.islamic_hijri_ah, hijriDateLabel(date.plusDays(shift.toLong())))

/**
 * The Hijri date shown beside a video's full date ("Published on December 15, 2026 · 6 Rajab 1448 AH"), or null when
 * the viewer has no Hijri date on. Gregorian stays the stored value and the sort key (E21 §4, 21.2).
 */
@Composable
fun hijriSecondaryDate(experience: IslamicExperience?, date: LocalDate): String? {
    experience ?: return null
    val prefs by experience.prefs.collectAsState()
    if (!experience.visibility(prefs).hijri) return null
    return hijriLabel(date, prefs.hijriShift)
}

/**
 * "Asr 2:47 PM · in 47 min · Cairo" for the next prayer, prayer name first (UNIFY §7); null when the strip does not
 * show. Arabic joins with the shared formatter's «،».
 */
@Composable
fun nextPrayerLine(experience: IslamicExperience): String? {
    val prefs by experience.prefs.collectAsState()
    val day = experience.day
    if (!experience.visibility(prefs).prayerTimes || day == null) return null
    val (prayer, minutes) = day.next(experience.now()) ?: return null
    val time = day.times[prayer]?.let { clockTimeLabel(it) }
    val city = prefs.city?.name?.resolve(currentLocale())
    return joinMeta(listOfNotNull(prayerName(prayer), time).joinToString(" "), countdownLabel(minutes), city)
}

/** Home's compact prayer strip (master switch on, a city chosen): one line, opening the prayer page. */
@Composable
fun PrayerStrip(experience: IslamicExperience, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val line = nextPrayerLine(experience) ?: return
    val f = LocalFanous.current
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.xs)
            .fanousMaterial(FanousMaterialKind.Card, StripShape)
            .clip(StripShape)
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.islamic_open_prayer_times), onClick = onOpen)
            .padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.md)
            .testTag("islamic-prayer-strip"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
    ) {
        Icon(Icons.Filled.AccessTime, contentDescription = null, tint = f.colors.accent.color, modifier = Modifier.size(22.dp))
        Text(
            line,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = f.colors.textPrimary.color,
            modifier = Modifier.weight(1f)
        )
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = f.colors.textSecondary.color)
    }
}

/**
 * The prayer card / detail page: today's five prayers and sunrise with the next one marked, the Hijri date, the
 * method and the provider credit, and the Qibla. [showCompass] is false where there is no compass (TV, desktop).
 */
@Composable
fun PrayerTimesPage(
    experience: IslamicExperience,
    showCompass: Boolean,
    onOpenCredit: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onShowCompass: () -> Unit = {}
) {
    val prefs by experience.prefs.collectAsState()
    val vis = experience.visibility(prefs)
    val day = experience.day ?: return
    BoxWithConstraints(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).testTag("islamic-prayer-page")) {
        val wide = maxWidth >= 600.dp
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(FanousTokens.Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg)
        ) {
            val times: @Composable (Modifier) -> Unit = { m -> PrayerTimesCard(experience, day, prefs, vis, m) }
            val side: @Composable (Modifier) -> Unit = { m ->
                Column(m, verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg)) {
                    if (vis.qibla) QiblaCard(prefs, showCompass, onShowCompass)
                    PrayerMethodCard(day, prefs, onOpenCredit)
                }
            }
            if (wide) {
                Row(horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg)) {
                    times(Modifier.weight(1.2f))
                    side(Modifier.weight(1f))
                }
            } else {
                times(Modifier.fillMaxWidth())
                side(Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun PrayerTimesCard(experience: IslamicExperience, day: PrayerDay, prefs: IslamicPrefs, vis: IslamicVisibility, modifier: Modifier) {
    val f = LocalFanous.current
    val locale = currentLocale()
    val next = day.next(experience.now())
    FanousCard(modifier) {
        Text(dateLabel(day.date, FormatStyle.FULL), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        if (vis.hijri) {
            Text(
                hijriLabel(day.date, prefs.hijriShift),
                style = MaterialTheme.typography.bodyMedium,
                color = f.colors.textSecondary.color,
                modifier = Modifier.testTag("islamic-hijri-line")
            )
        }
        prefs.city?.let { city ->
            Row(
                Modifier.padding(top = FanousTokens.Spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)
            ) {
                Icon(Icons.Filled.Place, contentDescription = null, tint = f.colors.textSecondary.color, modifier = Modifier.size(16.dp))
                Text(city.name.resolve(locale), style = MaterialTheme.typography.bodyMedium, color = f.colors.textSecondary.color)
            }
        }
        Spacer(Modifier.height(FanousTokens.Spacing.md))
        Prayer.entries.forEach { prayer ->
            val time = day.times[prayer] ?: return@forEach
            PrayerRow(prayer, time, countdown = next?.takeIf { it.first == prayer }?.second)
        }
    }
}

/** The next prayer's mark: an accent tint with an accent edge, so its accent label keeps its contrast in every theme. */
@Composable
fun Modifier.nextPrayerHighlight(shape: Shape): Modifier {
    val accent = LocalFanous.current.colors.accent.color
    return clip(shape)
        .background(accent.copy(alpha = NEXT_TINT_ALPHA))
        .border(1.dp, accent.copy(alpha = NEXT_BORDER_ALPHA), shape)
}

@Composable
private fun PrayerRow(prayer: Prayer, time: LocalTime, countdown: Long?) {
    val f = LocalFanous.current
    val shape = RoundedCornerShape(FanousTokens.Radius.md)
    val isNext = countdown != null
    val ink = when {
        !prayer.isPrayer -> f.colors.textSecondary.color
        else -> f.colors.textPrimary.color
    }
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (isNext) Modifier.nextPrayerHighlight(shape) else Modifier)
            .padding(horizontal = FanousTokens.Spacing.md, vertical = 10.dp)
            .testTag("islamic-prayer-${prayer.name.lowercase()}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        Text(
            prayerName(prayer),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (isNext) FontWeight.SemiBold else FontWeight.Normal,
            color = ink,
            modifier = Modifier.weight(1f)
        )
        if (countdown != null) {
            Text(
                joinMeta(stringResource(R.string.islamic_next), countdownLabel(countdown)),
                style = MaterialTheme.typography.labelMedium,
                color = f.colors.accent.color
            )
        }
        Text(clockTimeLabel(time), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = ink)
    }
}

/** The Qibla as a number (works everywhere); the live needle is a separate action where a compass exists. */
@Composable
fun QiblaCard(prefs: IslamicPrefs, showCompass: Boolean, onShowCompass: () -> Unit, modifier: Modifier = Modifier) {
    val city = prefs.city ?: return
    val f = LocalFanous.current
    FanousCard(modifier.testTag("islamic-qibla")) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
            Icon(Icons.Filled.Explore, contentDescription = null, tint = f.colors.accent.color)
            Text(stringResource(R.string.islamic_qibla), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        Text(
            isolate(aunString(R.string.islamic_qibla_degrees, city.qiblaDegrees)),
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = FanousTokens.Spacing.sm)
        )
        Text(stringResource(R.string.islamic_qibla_from_north), style = MaterialTheme.typography.bodyMedium)
        Text(
            aunString(R.string.islamic_qibla_from_city, city.name.resolve(currentLocale())),
            style = MaterialTheme.typography.bodySmall,
            color = f.colors.textSecondary.color
        )
        if (showCompass) {
            FanousButton(
                stringResource(R.string.islamic_show_compass),
                onShowCompass,
                Modifier.padding(top = FanousTokens.Spacing.md).testTag("islamic-show-compass"),
                icon = Icons.Filled.Explore
            )
        }
    }
}

/** The method, the Asr choice, a note that these are calculated times, and the provider credit. */
@Composable
fun PrayerMethodCard(day: PrayerDay, prefs: IslamicPrefs, onOpenCredit: (() -> Unit)?, modifier: Modifier = Modifier) {
    val f = LocalFanous.current
    FanousCard(modifier.fillMaxWidth()) {
        Text(aunString(R.string.islamic_method_line, methodLabel(day, prefs)), style = MaterialTheme.typography.bodyMedium)
        Text(aunString(R.string.islamic_asr_line, asrLabel(prefs.asr)), style = MaterialTheme.typography.bodyMedium)
        Text(
            stringResource(R.string.islamic_calculated_note),
            style = MaterialTheme.typography.bodySmall,
            color = f.colors.textSecondary.color,
            modifier = Modifier.padding(top = FanousTokens.Spacing.xs)
        )
        Text(
            stringResource(R.string.islamic_credit),
            style = MaterialTheme.typography.bodyMedium,
            color = f.colors.link.color,
            modifier = Modifier
                .padding(top = FanousTokens.Spacing.sm)
                .then(if (onOpenCredit != null) Modifier.clickable(role = Role.Button, onClick = onOpenCredit) else Modifier)
                .testTag("islamic-credit")
        )
    }
}

@Composable
fun methodLabel(day: PrayerDay?, prefs: IslamicPrefs): String {
    val name = day?.method?.resolve(currentLocale()).orEmpty()
    return if (prefs.methodAutomatic) aunString(R.string.islamic_method_automatic, name) else name
}

@Composable
fun asrLabel(asr: AsrMethod): String =
    stringResource(if (asr == AsrMethod.HANAFI) R.string.islamic_asr_hanafi else R.string.islamic_asr_standard)

/**
 * "Time for Maghrib" over the paused player (E21 §4, 21.1, UNIFY §4): shown once per prayer where auto-pause is on, with
 * no adhan audio. "Resume later" keeps the video paused at its saved place; "Keep watching" closes the card and plays.
 * On TV ([large]) the card covers the whole screen and takes focus on "Resume later".
 */
@Composable
fun TimeForSalahCard(
    prayer: Prayer,
    time: LocalTime?,
    onResumeLater: () -> Unit,
    onKeepWatching: () -> Unit,
    modifier: Modifier = Modifier,
    large: Boolean = false
) {
    val f = LocalFanous.current
    val primary = remember { FocusRequester() }
    if (large) LaunchedEffect(Unit) { primary.requestFocus() }
    val shape = RoundedCornerShape(FanousTokens.Radius.lg)
    Box(
        modifier.fillMaxSize().background(Color.Black.copy(alpha = SCRIM_ALPHA)).padding(FanousTokens.Spacing.md),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .widthIn(max = if (large) 640.dp else 420.dp)
                .fillMaxWidth()
                .fanousMaterial(FanousMaterialKind.Card, shape)
                .padding(if (large) FanousTokens.Spacing.xl else FanousTokens.Spacing.md)
                .testTag("islamic-salah-card"),
            verticalArrangement = Arrangement.spacedBy(if (large) FanousTokens.Spacing.sm else FanousTokens.Spacing.xs)
        ) {
            Text(
                aunString(R.string.islamic_time_for, prayerName(prayer)),
                style = if (large) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = f.colors.textPrimary.color
            )
            Text(
                joinMeta(time?.let { clockTimeLabel(it) }, stringResource(R.string.islamic_video_paused)),
                style = if (large) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodySmall,
                color = f.colors.textSecondary.color
            )
            Row(
                Modifier.fillMaxWidth().padding(top = if (large) FanousTokens.Spacing.md else FanousTokens.Spacing.xs),
                horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FanousButton(
                    stringResource(R.string.islamic_keep_watching),
                    onKeepWatching,
                    Modifier.tvFocusRing(large).testTag("islamic-keep-watching"),
                    kind = FanousButtonKind.Secondary,
                    small = !large
                )
                FanousButton(
                    stringResource(R.string.islamic_resume_later),
                    onResumeLater,
                    Modifier.tvFocusRing(large).focusRequester(primary).testTag("islamic-resume-later"),
                    kind = FanousButtonKind.Primary,
                    small = !large
                )
            }
        }
    }
}

/** On TV ([on]) a D-pad focus ring around a button, as TV actions draw; nothing elsewhere. */
@Composable
private fun Modifier.tvFocusRing(on: Boolean): Modifier {
    if (!on) return this
    var focused by remember { mutableStateOf(false) }
    val ring = LocalFanous.current.colors.focusRing.color
    return onFocusChanged { focused = it.hasFocus }
        .border(3.dp, if (focused) ring else Color.Transparent, CircleShape)
        .padding(3.dp)
        // Focusable even in touch mode, as the other TV controls are: a plain clickable is not.
        .focusProperties { canFocus = true }
}

/**
 * The salah card for [experience], when a prayer's time has come and auto-pause is on; nothing otherwise.
 * [onResumeLater] keeps the player paused (its place is saved as on any pause); [onKeepWatching] plays at once.
 */
@Composable
fun SalahOverlay(
    experience: IslamicExperience?,
    onResumeLater: () -> Unit = {},
    onKeepWatching: () -> Unit = {},
    large: Boolean = false
) {
    experience ?: return
    val prefs by experience.prefs.collectAsState()
    val due by experience.salah.collectAsState()
    val prayer = due ?: return
    if (!experience.visibility(prefs).pause) return
    TimeForSalahCard(
        prayer,
        experience.day?.times?.get(prayer),
        onResumeLater = {
            experience.dismissSalah()
            onResumeLater()
        },
        onKeepWatching = {
            experience.dismissSalah()
            onKeepWatching()
        },
        large = large
    )
}

/** Home's "Ramadan" rail, only during the season and with Ramadan mode on; iftar (Maghrib) and suhoor (Fajr) markers. */
@Composable
fun RamadanRail(experience: IslamicExperience, onVideo: (String) -> Unit, cardWidth: Dp, modifier: Modifier = Modifier) {
    val prefs by experience.prefs.collectAsState()
    val videos = experience.seasonRail
    if (!experience.visibility(prefs).ramadan || videos.isEmpty()) return
    val f = LocalFanous.current
    val locale = currentLocale()
    val day = experience.day
    Column(modifier.fillMaxWidth().padding(vertical = FanousTokens.Spacing.sm).testTag("islamic-ramadan-rail")) {
        Row(
            Modifier.padding(horizontal = FanousTokens.Spacing.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
        ) {
            Icon(Icons.Filled.NightsStay, contentDescription = null, tint = f.colors.accent.color)
            Text(stringResource(R.string.islamic_ramadan_rail), style = MaterialTheme.typography.titleLarge, color = f.colors.textPrimary.color)
        }
        if (day != null) {
            val iftar = day.times[Prayer.MAGHRIB]?.let { aunString(R.string.islamic_iftar, clockTimeLabel(it)) }
            val suhoor = day.times[Prayer.FAJR]?.let { aunString(R.string.islamic_suhoor, clockTimeLabel(it)) }
            Text(
                joinMeta(iftar, suhoor),
                style = MaterialTheme.typography.bodyMedium,
                color = f.colors.textSecondary.color,
                modifier = Modifier.padding(start = FanousTokens.Spacing.lg, end = FanousTokens.Spacing.lg, bottom = FanousTokens.Spacing.sm)
            )
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = FanousTokens.Spacing.lg),
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
        ) {
            items(videos, key = { it.id }) { video ->
                VideoCard(video.card(locale), onClick = { onVideo(video.id) }, width = cardWidth)
            }
        }
    }
}

private fun VideoSummary.card(locale: java.util.Locale) = VideoCardData(
    id = id,
    title = title.resolve(locale),
    thumbnailUrl = thumbnailUrl,
    durationSeconds = durationSeconds,
    channelName = localizedChannelName?.resolve(locale) ?: channelName,
    views = views
)

/**
 * The one "Islamic features" row in Settings (UNIFY §1): title, subtitle and On/Off, opening [IslamicSettingsPage].
 * Nothing when every admin switch is off.
 */
@Composable
fun IslamicSettingsRow(experience: IslamicExperience, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    if (!experience.switches.any) return
    val prefs by experience.prefs.collectAsState()
    Row(
        modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(start = 24.dp, end = 16.dp, top = 12.dp, bottom = 12.dp)
            .testTag("islamic-settings-row"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(stringResource(R.string.islamic_title), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            Text(
                stringResource(R.string.islamic_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            stringResource(if (prefs.enabled) R.string.islamic_on else R.string.islamic_off),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The "Islamic features" page: the master switch at the top and its rows under it, scrolling on the page background. */
@Composable
fun IslamicSettingsPage(experience: IslamicExperience, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(vertical = FanousTokens.Spacing.sm)
            .testTag("islamic-settings-page")
    ) {
        IslamicSettingsSection(experience)
    }
}

/** The Settings section: the master switch, and under it the rows whose admin switches are on (E21 §6). */
@Composable
fun IslamicSettingsSection(
    experience: IslamicExperience,
    modifier: Modifier = Modifier,
    onChangeCity: () -> Unit = {},
    onUseLocation: () -> Unit = {},
    onChangeMethod: () -> Unit = {}
) {
    val s = experience.switches
    if (!s.any) return
    val prefs by experience.prefs.collectAsState()
    val locale = currentLocale()
    Column(modifier.fillMaxWidth().testTag("islamic-settings")) {
        SettingSwitch(
            stringResource(R.string.islamic_title),
            stringResource(R.string.islamic_subtitle),
            prefs.enabled,
            "islamic-master",
            heading = true
        ) { on -> experience.update { it.copy(enabled = on) } }
        if (!prefs.enabled) return@Column
        if (s.prayerTimes || s.qibla) {
            Row(
                Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, top = 12.dp).testTag("islamic-city"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.islamic_city), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        prefs.city?.name?.resolve(locale).orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FanousButton(stringResource(R.string.islamic_city_change), onChangeCity, kind = FanousButtonKind.Ghost, small = true)
            }
            FanousButton(
                stringResource(R.string.islamic_use_location),
                onUseLocation,
                Modifier.padding(start = 24.dp, top = FanousTokens.Spacing.sm),
                icon = Icons.Filled.MyLocation,
                small = true
            )
            Note(stringResource(R.string.islamic_location_note))
        }
        if (s.prayerTimes) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClick = onChangeMethod)
                    .padding(start = 24.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.islamic_method), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        methodLabel(experience.day, prefs),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Label(stringResource(R.string.islamic_asr))
            FanousChipRow(sidePadding = 24.dp) {
                AsrMethod.entries.forEach { asr ->
                    FanousChip(asrLabel(asr), prefs.asr == asr, { experience.update { it.copy(asr = asr) } })
                }
            }
            Note(stringResource(R.string.islamic_asr_helper))
            Label(
                stringResource(R.string.islamic_reminders),
                aunPlural(R.plurals.islamic_reminders_before, prefs.reminderMinutes, prefs.reminderMinutes)
            )
            FanousChipRow(sidePadding = 24.dp, modifier = Modifier.testTag("islamic-reminders")) {
                Prayer.prayers.forEach { prayer ->
                    val on = prayer in prefs.reminders
                    FanousChip(prayerName(prayer), on, {
                        experience.update { it.copy(reminders = if (on) it.reminders - prayer else it.reminders + prayer) }
                    })
                }
            }
            SettingSwitch(stringResource(R.string.islamic_pause), stringResource(R.string.islamic_pause_note), prefs.pauseAtPrayer, "islamic-pause") { on ->
                experience.update { it.copy(pauseAtPrayer = on) }
            }
        }
        if (s.qibla) {
            SettingSwitch(stringResource(R.string.islamic_qibla), stringResource(R.string.islamic_qibla_note), prefs.qibla, "islamic-qibla-switch") { on ->
                experience.update { it.copy(qibla = on) }
            }
        }
        if (s.hijriCalendar) {
            SettingSwitch(stringResource(R.string.islamic_hijri), stringResource(R.string.islamic_hijri_note), prefs.hijri, "islamic-hijri") { on ->
                experience.update { it.copy(hijri = on) }
            }
            if (prefs.hijri) {
                Label(stringResource(R.string.islamic_hijri_shift))
                FanousChipRow(sidePadding = 24.dp, modifier = Modifier.testTag("islamic-hijri-shift")) {
                    IslamicPrefs.HIJRI_SHIFTS.forEach { shift ->
                        FanousChip(shiftLabel(shift), prefs.hijriShift == shift, { experience.update { it.copy(hijriShift = shift) } })
                    }
                }
            }
        }
        if (s.ramadanMode && s.prayerTimes && s.hijriCalendar) {
            SettingSwitch(stringResource(R.string.islamic_ramadan), stringResource(R.string.islamic_ramadan_note), prefs.ramadan, "islamic-ramadan") { on ->
                experience.update { it.copy(ramadan = on) }
            }
        }
    }
}

/** −2 … +2 with the app's digits, kept left-to-right in Arabic so the sign stays before the number. */
@Composable
fun shiftLabel(shift: Int): String {
    val number = numberLabel(kotlin.math.abs(shift).toLong())
    return isolate(
        when {
            shift > 0 -> "+$number"
            shift < 0 -> "−$number"
            else -> number
        }
    )
}

@Composable
private fun SettingSwitch(title: String, subtitle: String?, checked: Boolean, tag: String, heading: Boolean = false, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Switch) { onChange(!checked) }
            .padding(horizontal = 24.dp, vertical = 12.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                title,
                style = if (heading) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun Label(title: String, subtitle: String? = null) {
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        if (subtitle != null) {
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Note(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = FanousTokens.Spacing.xs, bottom = FanousTokens.Spacing.sm)
)
