package net.alummahnow.player.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.media3.common.C
import androidx.media3.common.Player
import java.util.Locale
import net.alummahnow.core.bridge.media.QURAN_CREDIT_AR
import net.alummahnow.core.bridge.media.QURAN_CREDIT_EN
import net.alummahnow.core.bridge.media.QURAN_FOUNDATION_URL
import net.alummahnow.core.bridge.model.AudioTrackInfo
import net.alummahnow.core.bridge.model.AudioTrackKind
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.player.AudioOption
import net.alummahnow.player.MediaItems
import net.alummahnow.player.PlaybackSpeeds
import net.alummahnow.player.R
import net.alummahnow.player.TrackOptions

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerSettingsSheet(
    player: Player,
    ui: PlayerUiState,
    onDismiss: () -> Unit,
    extras: PlayerExtras = PlayerExtras(),
    captionStyle: CaptionStyleState? = null
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        PlayerSettingsContent(player, ui, extras, captionStyle, onDismiss)
    }
}

/**
 * The website's settings menu as one sheet: Quality ("Auto (720p)" while adapting), Speed (0.25× to 2×), the audio
 * track when there are several, then Captions with "Download captions", the Quran credit and Caption style.
 */
@Composable
fun PlayerSettingsContent(
    player: Player,
    ui: PlayerUiState,
    extras: PlayerExtras = PlayerExtras(),
    captionStyle: CaptionStyleState? = null,
    onDismiss: () -> Unit = {}
) {
    val locale = currentLocale()
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp).testTag("player-settings")) {
        val qualities = TrackOptions.qualities(ui.tracks)
        val selectedQuality = TrackOptions.selectedQuality(ui.params, ui.tracks)
        val autoLabel = stringResource(R.string.aun_player_quality_auto)
        // "Auto (720p)", «تلقائي، ٧٢٠ بكسل», while adapting, as the website's Quality row.
        val playing = ui.playingHeight?.takeIf { selectedQuality.isAuto }?.let { aunString(R.string.aun_player_quality_auto_p, it) }
        SectionTitle(stringResource(R.string.aun_player_quality))
        qualities.forEach { q ->
            val label = if (q.isAuto) {
                playing ?: autoLabel
            } else {
                aunString(R.string.aun_player_quality_p, q.height!!)
            }
            Choice(label, selected = q.height == selectedQuality.height) {
                player.trackSelectionParameters = TrackOptions.applyQuality(player.trackSelectionParameters, ui.tracks, q)
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        SectionTitle(stringResource(R.string.aun_player_speed))
        PlaybackSpeeds.forEach { s ->
            val label = if (s == 1f) {
                stringResource(R.string.aun_player_speed_normal)
            } else {
                aunString(R.string.aun_player_speed_x, AunFormat.number(s.toDouble(), locale, maxFraction = 2))
            }
            Choice(label, selected = ui.speed == s) { player.setPlaybackSpeed(s) }
        }
        AudioSection(player, ui, extras.audioTracks)
        CaptionsSection(player, ui, extras, captionStyle, locale, onDismiss)
    }
}

@Composable
private fun AudioSection(player: Player, ui: PlayerUiState, meta: List<AudioTrackInfo>) {
    val audios = TrackOptions.audios(ui.tracks)
    if (audios.isEmpty()) return
    HorizontalDivider(Modifier.padding(vertical = 8.dp))
    SectionTitle(stringResource(R.string.aun_player_audio_track))
    val selected = TrackOptions.selectedAudio(ui.tracks)
    // In the creator's order (the API's), whatever order the stream lists them in.
    val ordered = audios.map { it to matchAudio(it, meta) }.sortedBy { (_, info) -> info?.let(meta::indexOf) ?: Int.MAX_VALUE }
    ordered.forEach { (option, info) ->
        val name = info?.label ?: option.label ?: option.language ?: ""
        val kind = info?.kind?.let { stringResource(it.labelRes()) }
        val label = if (kind == null ||
            name.contains(kind, ignoreCase = true)
        ) {
            name
        } else {
            AunFormat.joinMeta(listOf(name, kind), currentLocale())
        }
        Choice(label, selected = selected == option.groupIndex) {
            player.trackSelectionParameters = TrackOptions.applyAudio(player.trackSelectionParameters, ui.tracks, option)
        }
    }
}

private fun matchAudio(option: AudioOption, meta: List<AudioTrackInfo>): AudioTrackInfo? {
    val language = option.language ?: return null
    return meta.firstOrNull { it.language.equals(language, ignoreCase = true) && it.label == option.label }
        ?: meta.firstOrNull { it.language.equals(language, ignoreCase = true) }
}

private fun AudioTrackKind.labelRes(): Int = when (this) {
    AudioTrackKind.ORIGINAL -> R.string.aun_player_audio_original
    AudioTrackKind.DUB -> R.string.aun_player_audio_dub
    AudioTrackKind.COMMENTARY -> R.string.aun_player_audio_commentary
    AudioTrackKind.DESCRIPTION -> R.string.aun_player_audio_description
}

@Composable
private fun CaptionsSection(
    player: Player,
    ui: PlayerUiState,
    extras: PlayerExtras,
    captionStyle: CaptionStyleState?,
    locale: Locale,
    onDismiss: () -> Unit
) {
    val subtitles = TrackOptions.subtitles(ui.tracks)
    if (subtitles.size <= 1) return
    HorizontalDivider(Modifier.padding(vertical = 8.dp))
    SectionTitle(stringResource(R.string.aun_player_subtitles))
    val selected = TrackOptions.selectedSubtitle(ui.params, ui.tracks)
    subtitles.forEach { option ->
        val label = option.label ?: option.language ?: stringResource(R.string.aun_player_subtitles_off)
        Choice(label, selected = option == selected) {
            player.trackSelectionParameters = TrackOptions.applySubtitle(player.trackSelectionParameters, ui.tracks, option)
        }
    }
    val shownIndex = TrackOptions.selectedCaptionIndex(ui.params, ui.tracks)
    val download = shownIndex?.let { extras.captionDownloadUrl?.invoke(it) }
    val open = extras.onOpenUrl
    if (download != null && open != null) {
        ActionRow(stringResource(R.string.aun_player_download_captions), "player-download-captions", {
            Icon(Icons.Filled.Download, null)
        }) {
            onDismiss()
            open(download)
        }
    }
    val showingQuran = ui.tracks.groups.any { group ->
        group.type == C.TRACK_TYPE_TEXT &&
            group.isSelected &&
            (0 until group.length).any { group.isTrackSelected(it) && MediaItems.hasQuranText(group.getTrackFormat(it).id) }
    }
    if (extras.credits && showingQuran && open != null) {
        ActionRow(
            if (locale.language == "ar") QURAN_CREDIT_AR else QURAN_CREDIT_EN,
            "player-menu-quran-credit",
            { Icon(Icons.AutoMirrored.Filled.MenuBook, null) }
        ) {
            onDismiss()
            open(QURAN_FOUNDATION_URL)
        }
    }
    if (captionStyle != null) CaptionStyleSection(captionStyle, TrackOptions.hasArabicCaptions(ui.tracks))
}

@Composable
private fun CaptionStyleSection(state: CaptionStyleState, arabicCaptions: Boolean) {
    val style = state.style
    val locale = currentLocale()
    HorizontalDivider(Modifier.padding(vertical = 8.dp))
    Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        SectionTitle(stringResource(R.string.aun_player_caption_style), Modifier.weight(1f))
        if (style != CaptionStyle()) {
            TextButton(onClick = { state.update(CaptionStyle()) }, modifier = Modifier.testTag("player-caption-style-reset")) {
                Text(stringResource(R.string.aun_player_caption_reset))
            }
        }
    }
    ChipRow(stringResource(R.string.aun_player_caption_size)) {
        CaptionStyle.SCALES.forEach { scale ->
            StyleChip(
                selected = style.scale == scale,
                onClick = { state.update(style.copy(scale = scale)) },
                label = { Text(AunFormat.percent(scale.toDouble(), locale)) }
            )
        }
    }
    ChipRow(stringResource(R.string.aun_player_caption_color)) {
        CaptionColor.entries.forEach { color ->
            StyleChip(
                selected = style.color == color,
                onClick = { state.update(style.copy(color = color)) },
                label = { Text(stringResource(color.label)) }
            )
        }
    }
    ChipRow(stringResource(R.string.aun_player_caption_background)) {
        CaptionBackground.entries.forEach { background ->
            StyleChip(
                selected = style.background == background,
                onClick = { state.update(style.copy(background = background)) },
                label = { Text(stringResource(background.label)) }
            )
        }
    }
    if (arabicCaptions) {
        ChipRow(stringResource(R.string.aun_player_caption_font)) {
            listOf(false, true).forEach { vowelMarks ->
                StyleChip(
                    selected = style.vowelMarks == vowelMarks,
                    onClick = { state.update(style.copy(vowelMarks = vowelMarks)) },
                    label = { Text(stringResource(captionFontLabel(vowelMarks))) },
                    modifier = Modifier.testTag(if (vowelMarks) "player-caption-font-vowel-marks" else "player-caption-font-usual")
                )
            }
        }
        VowelMarksNote(Modifier.padding(horizontal = 24.dp))
    }
}

private fun captionFontLabel(vowelMarks: Boolean) =
    if (vowelMarks) R.string.aun_player_caption_font_vowel_marks else R.string.aun_player_caption_font_usual

@Composable
private fun VowelMarksNote(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.aun_player_caption_font_vowel_marks_note),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
    )
}

/**
 * The captions of a player with its own controls (the TV's): which ones, and the font of Arabic ones. The TV draws
 * captions in the size and colours of the device's own caption settings, so those are not here.
 */
@Composable
fun CaptionSettingsDialog(player: Player, captionStyle: CaptionStyleState, onDismiss: () -> Unit) {
    val ui = rememberPlayerUiState(player)
    val style = captionStyle.style
    val shown = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.widthIn(max = 480.dp).testTag("player-caption-settings")) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 16.dp)) {
                SectionTitle(stringResource(R.string.aun_player_subtitles))
                val selected = TrackOptions.selectedSubtitle(ui.params, ui.tracks)
                TrackOptions.subtitles(ui.tracks).forEach { option ->
                    val label = option.label ?: option.language ?: stringResource(R.string.aun_player_subtitles_off)
                    val isSelected = option == selected
                    Choice(label, isSelected, if (isSelected) Modifier.focusRequester(shown) else Modifier) {
                        player.trackSelectionParameters = TrackOptions.applySubtitle(player.trackSelectionParameters, ui.tracks, option)
                    }
                }
                if (TrackOptions.hasArabicCaptions(ui.tracks)) {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    SectionTitle(stringResource(R.string.aun_player_caption_font))
                    listOf(false, true).forEach { vowelMarks ->
                        Choice(
                            stringResource(captionFontLabel(vowelMarks)),
                            style.vowelMarks == vowelMarks,
                            Modifier.testTag(if (vowelMarks) "player-caption-font-vowel-marks" else "player-caption-font-usual")
                        ) { captionStyle.update(style.copy(vowelMarks = vowelMarks)) }
                    }
                    VowelMarksNote(Modifier.padding(start = 48.dp, end = 24.dp))
                }
            }
        }
        LaunchedEffect(Unit) { shown.requestFocus() }
    }
}

@Composable
private fun ChipRow(title: String, chips: @Composable () -> Unit) {
    Column(Modifier.padding(horizontal = 24.dp, vertical = 4.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)
        ) { chips() }
    }
}

@Composable
private fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = modifier.padding(horizontal = 24.dp, vertical = 8.dp))
}

@Composable
private fun ActionRow(label: String, tag: String, icon: @Composable () -> Unit, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 12.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(Modifier.size(24.dp)) { icon() }
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
            modifier = Modifier.padding(start = 16.dp)
        )
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
            modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 12.dp)
        )
    }
}

/** A caption style choice; the chosen one is filled in the lantern colour and ticked, as on the website. */
@Composable
private fun StyleChip(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit, modifier: Modifier = Modifier) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = label,
        modifier = modifier,
        leadingIcon = if (selected) {
            { Icon(Icons.Filled.Check, null, Modifier.size(16.dp)) }
        } else {
            null
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
        )
    )
}
