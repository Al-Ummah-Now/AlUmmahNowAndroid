package net.alummahnow.feature.viewer.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import java.util.Locale
import net.alummahnow.core.bridge.viewer.ProfileImage
import net.alummahnow.design.components.ConfirmDialog
import net.alummahnow.design.components.ErrorState
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.LanternLoader
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.avatarInitial
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.feature.viewer.R
import net.alummahnow.feature.viewer.library.LibraryScaffold

/** What the profile editor asks of the app: navigation, the photo picker and the sign-in account's settings. */
class ProfileActions(
    val onBack: () -> Unit,
    val onLanguage: (EditLanguage) -> Unit,
    val onEdit: (ProfileField, String) -> Unit,
    val onTimezone: (String) -> Unit,
    val onSave: () -> Unit,
    val onPick: (ProfileImage) -> Unit,
    val onRemove: (ProfileImage) -> Unit,
    val onRetry: () -> Unit,
    val onAccountSettings: () -> Unit
)

/** The website's profile editor: the pictures, names and bio in either language, the timezone and the email. */
@Composable
fun ProfileScreen(state: ProfileState, actions: ProfileActions, modifier: Modifier = Modifier) {
    var confirmRemove by remember { mutableStateOf<ProfileImage?>(null) }
    var timezonesOpen by remember { mutableStateOf(false) }
    LibraryScaffold(
        stringResource(R.string.viewer_profile_edit),
        actions.onBack,
        modifier.testTag("profile-screen"),
        actions = {
            if (state.draft != null) {
                FanousButton(
                    stringResource(if (state.saving) R.string.viewer_profile_saving else R.string.viewer_profile_save),
                    actions.onSave,
                    Modifier.padding(end = FanousTokens.Spacing.sm).testTag("profile-save"),
                    kind = FanousButtonKind.Primary,
                    enabled = state.canSave
                )
            }
        }
    ) {
        val draft = state.draft
        when {
            state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LanternLoader() }
            state.failed || draft == null || state.profile == null ->
                ErrorState(stringResource(R.string.viewer_profile_load_failed), actions.onRetry, Modifier.fillMaxSize())
            else -> Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = FanousTokens.Spacing.md)
                    .padding(bottom = FanousTokens.Spacing.xl),
                verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
            ) {
                Pictures(state, actions.onPick) { confirmRemove = it }
                LanguageToggle(state.language, actions.onLanguage)
                ProfileField.entries.forEach { field -> ProfileTextField(state, field, actions.onEdit) }
                HorizontalDivider()
                TimezoneRow(draft.timezone, state.timezoneChanged) { timezonesOpen = true }
                EmailRow(state.profile.email, actions.onAccountSettings)
            }
        }
    }
    confirmRemove?.let { kind ->
        ConfirmDialog(
            title = stringResource(R.string.viewer_profile_remove_title),
            message = stringResource(R.string.viewer_profile_remove_body),
            confirmLabel = stringResource(R.string.viewer_profile_remove),
            onConfirm = {
                confirmRemove = null
                actions.onRemove(kind)
            },
            onDismiss = { confirmRemove = null }
        )
    }
    if (timezonesOpen) {
        TimezoneSheet(state.draft?.timezone.orEmpty(), onPick = {
            timezonesOpen = false
            actions.onTimezone(it)
        }, onDismiss = { timezonesOpen = false })
    }
}

@Composable
private fun Pictures(state: ProfileState, onPick: (ProfileImage) -> Unit, onRemove: (ProfileImage) -> Unit) {
    val profile = state.profile ?: return
    Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
        Box(Modifier.fillMaxWidth()) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(ProfileImage.COVER.aspect).clip(RoundedCornerShape(COVER_CORNER.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant).testTag("profile-cover")
            ) {
                profile.coverUrl?.let {
                    AsyncImage(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
            Box(
                Modifier.align(Alignment.BottomStart).offset(x = FanousTokens.Spacing.md, y = (AVATAR / 2).dp).size(AVATAR.dp)
                    .border(AVATAR_RING.dp, MaterialTheme.colorScheme.background, CircleShape).padding(AVATAR_RING.dp)
                    .clip(CircleShape).background(MaterialTheme.colorScheme.tertiary).testTag("profile-avatar"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    avatarInitial(profile.displayName).ifEmpty { "?" },
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onTertiary
                )
                profile.avatarUrl?.let {
                    AsyncImage(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
        }
        Spacer(Modifier.height((AVATAR / 2).dp))
        PictureRow(ProfileImage.AVATAR, profile.avatarUrl != null, state.busyImage, onPick, onRemove)
        PictureRow(ProfileImage.COVER, profile.coverUrl != null, state.busyImage, onPick, onRemove)
    }
}

@Composable
private fun PictureRow(
    kind: ProfileImage,
    present: Boolean,
    busy: ProfileImage?,
    onPick: (ProfileImage) -> Unit,
    onRemove: (ProfileImage) -> Unit
) {
    val avatar = kind == ProfileImage.AVATAR
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
        ) {
            Text(
                stringResource(if (avatar) R.string.viewer_profile_photo else R.string.viewer_profile_cover),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f)
            )
            FanousButton(
                stringResource(if (avatar) R.string.viewer_profile_change_photo else R.string.viewer_profile_change_cover),
                { onPick(kind) },
                Modifier.testTag("profile-pick-${kind.name.lowercase()}"),
                icon = Icons.Filled.PhotoCamera,
                enabled = busy == null
            )
            if (present) {
                FanousButton(
                    stringResource(R.string.viewer_profile_remove),
                    { onRemove(kind) },
                    Modifier.testTag("profile-remove-${kind.name.lowercase()}"),
                    kind = FanousButtonKind.Ghost,
                    icon = Icons.Outlined.Delete,
                    enabled = busy == null
                )
            }
        }
        if (busy == kind) {
            LinearProgressIndicator(Modifier.fillMaxWidth().testTag("profile-uploading"))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LanguageToggle(language: EditLanguage, onLanguage: (EditLanguage) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)) {
        Text(stringResource(R.string.viewer_profile_language), style = MaterialTheme.typography.titleSmall)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            EditLanguage.entries.forEachIndexed { i, l ->
                SegmentedButton(
                    selected = l == language,
                    onClick = { onLanguage(l) },
                    shape = SegmentedButtonDefaults.itemShape(i, EditLanguage.entries.size),
                    modifier = Modifier.testTag("profile-lang-${l.name.lowercase()}")
                ) { Text(stringResource(languageName(l))) }
            }
        }
        Text(
            stringResource(R.string.viewer_profile_language_help),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun languageName(l: EditLanguage) = if (l ==
    EditLanguage.AR
) {
    R.string.viewer_profile_language_ar
} else {
    R.string.viewer_profile_language_en
}

@Composable
private fun ProfileTextField(state: ProfileState, field: ProfileField, onEdit: (ProfileField, String) -> Unit) {
    val draft = state.draft ?: return
    val label = stringResource(fieldLabel(field))
    val uiArabic = currentLocale().language == "ar"
    val editingArabic = state.language == EditLanguage.AR
    // The web adds the language to the label when it is not the page's language.
    val shownLabel = if (uiArabic !=
        editingArabic
    ) {
        aunString(R.string.viewer_profile_field_in, label, stringResource(languageName(state.language)))
    } else {
        label
    }
    val changed = state.changed(field)
    OutlinedTextField(
        value = draft.value(field, state.language),
        onValueChange = { onEdit(field, it) },
        label = { Text(shownLabel) },
        supportingText = when {
            changed -> ({ Text(stringResource(R.string.viewer_profile_unsaved)) })
            field == ProfileField.DISPLAY_NAME -> ({ Text(stringResource(R.string.viewer_profile_display_name_help)) })
            else -> null
        },
        singleLine = field != ProfileField.BIO,
        minLines = if (field == ProfileField.BIO) BIO_LINES else 1,
        textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = if (editingArabic) TextDirection.Rtl else TextDirection.Ltr),
        modifier = Modifier.fillMaxWidth().testTag("profile-field-${field.name.lowercase()}")
    )
}

private fun fieldLabel(field: ProfileField) = when (field) {
    ProfileField.FIRST_NAME -> R.string.viewer_profile_first_name
    ProfileField.LAST_NAME -> R.string.viewer_profile_last_name
    ProfileField.DISPLAY_NAME -> R.string.viewer_profile_display_name
    ProfileField.BIO -> R.string.viewer_profile_bio
}

@Composable
private fun TimezoneRow(zone: String, changed: Boolean, onOpen: () -> Unit) {
    val locale = currentLocale()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(COVER_CORNER.dp))
            .clickable(role = Role.Button, onClick = onOpen).padding(vertical = FanousTokens.Spacing.sm).testTag("profile-timezone"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.viewer_profile_timezone), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(R.string.viewer_profile_timezone_help),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (changed) Text(stringResource(R.string.viewer_profile_unsaved), style = MaterialTheme.typography.bodySmall)
        }
        Text(
            timezoneLabel(zone, locale),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = FanousTokens.Spacing.sm)
        )
    }
}

@Composable
private fun EmailRow(email: String?, onAccountSettings: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs), modifier = Modifier.testTag("profile-email")) {
        Text(stringResource(R.string.viewer_profile_email), style = MaterialTheme.typography.titleSmall)
        if (!email.isNullOrBlank()) {
            Text(email, style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr))
        }
        Text(
            stringResource(R.string.viewer_profile_email_help),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FanousButton(
            stringResource(R.string.viewer_profile_account_settings),
            onAccountSettings,
            Modifier.testTag("profile-account-settings")
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimezoneSheet(current: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val locale = currentLocale()
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = Modifier.testTag("timezone-sheet")) {
        Text(
            stringResource(R.string.viewer_profile_timezone_choose),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = FanousTokens.Spacing.lg).semantics { heading() }
        )
        LazyColumn(Modifier.fillMaxWidth().testTag("timezone-list")) {
            if (current.isNotEmpty() && !TimezoneRegion.isListed(current)) {
                item { ZoneRow(current, locale, selected = true, onPick) }
            }
            TimezoneRegion.entries.forEach { region ->
                item(key = region.name) {
                    Text(
                        stringResource(region.title),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.sm)
                            .semantics { heading() }
                    )
                }
                items(region.zones, key = { it }) { zone -> ZoneRow(zone, locale, zone == current, onPick) }
            }
        }
    }
}

@Composable
private fun ZoneRow(zone: String, locale: Locale, selected: Boolean, onPick: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.RadioButton) { onPick(zone) }
            .padding(horizontal = FanousTokens.Spacing.md).testTag("tz-$zone"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(timezoneLabel(zone, locale), modifier = Modifier.padding(start = FanousTokens.Spacing.sm))
    }
}

/** The website's label for a listed zone, else the platform's city name. */
@Composable
private fun timezoneLabel(zone: String, locale: Locale): String =
    TIMEZONE_LABELS[zone]?.let { stringResource(it) } ?: timezoneCity(zone, locale)

private const val AVATAR = 88
private const val AVATAR_RING = 3
private const val COVER_CORNER = 12
private const val BIO_LINES = 3
