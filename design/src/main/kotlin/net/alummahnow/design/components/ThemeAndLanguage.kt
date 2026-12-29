package net.alummahnow.design.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Language
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.alummahnow.design.R
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.language.AppLanguage
import net.alummahnow.design.language.matchDeviceLabel
import net.alummahnow.design.language.otherLanguage
import net.alummahnow.design.language.ownName
import net.alummahnow.design.theme.DisplayPrefsStore
import net.alummahnow.design.theme.SheetStatusBarFollowsHeader
import net.alummahnow.design.theme.ThemeMode

/** "Theme and language" on its own, for an app whose account sheet has a row for it. A choice shows at once behind it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemeAndLanguageSheet(prefs: DisplayPrefsStore, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val theme by prefs.theme.collectAsState(initial = null)
    // All of it at once: half open, a small phone would hide the last language.
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("theme-language-sheet"),
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer
    ) {
        SheetStatusBarFollowsHeader(sheetState)
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
            ThemeAndLanguageChoices(
                theme = theme,
                language = AppLanguage.current(context),
                deviceLanguage = AppLanguage.device(context),
                onTheme = { scope.launch { prefs.setTheme(it) } },
                onLanguage = { AppLanguage.set(context, it) }
            )
        }
    }
}

/** Light or dark (no "System", owner 2026-11-13), then the app's language. */
@Composable
fun ThemeAndLanguageChoices(
    theme: ThemeMode?,
    language: String?,
    deviceLanguage: String,
    onTheme: (ThemeMode) -> Unit,
    onLanguage: (String?) -> Unit
) {
    Title(stringResource(R.string.aun_theme))
    Option(stringResource(R.string.aun_theme_dark), theme == ThemeMode.DARK) { onTheme(ThemeMode.DARK) }
    Option(stringResource(R.string.aun_theme_light), theme == ThemeMode.LIGHT) { onTheme(ThemeMode.LIGHT) }
    HorizontalDivider(Modifier.padding(vertical = 8.dp))
    Title(stringResource(R.string.aun_language))
    Option(matchDeviceLabel(deviceLanguage), language == null) { onLanguage(null) }
    listOf(AppLanguage.ENGLISH, AppLanguage.ARABIC).forEach { Option(ownName(it), language == it) { onLanguage(it) } }
}

/** The name of the other language in its own script, on a sign-in screen: one tap, before there is an account. */
@Composable
fun LanguageSwitch(onLanguage: (String) -> Unit, modifier: Modifier = Modifier) {
    val other = otherLanguage(currentLocale())
    FanousButton(
        ownName(other),
        { onLanguage(other) },
        modifier.heightIn(min = 48.dp).testTag("language-switch"),
        FanousButtonKind.Ghost,
        Icons.Filled.Language
    )
}

@Composable
private fun Title(text: String) = Text(
    text,
    style = MaterialTheme.typography.titleMedium,
    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { heading() }
)

@Composable
private fun Option(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(
            selected,
            role = Role.RadioButton,
            onClick = onClick
        ).padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 8.dp, top = 10.dp, bottom = 10.dp))
    }
}
