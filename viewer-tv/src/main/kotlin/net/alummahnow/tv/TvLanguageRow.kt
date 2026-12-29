package net.alummahnow.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.language.AppLanguage
import net.alummahnow.design.language.languageChoiceLabel

/** The app's language, in Settings: a TV below Android 13 has no page of its own for it, and later ones hide it well. */
@Composable
internal fun TvLanguageRow() {
    val context = LocalContext.current
    val chosen = AppLanguage.current(context)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(DesignR.string.aun_language), style = MaterialTheme.typography.titleLarge)
        listOf(null, AppLanguage.ENGLISH, AppLanguage.ARABIC).forEach { choice ->
            TvAction(
                languageChoiceLabel(choice),
                Modifier.testTag("language-${choice ?: "device"}"),
                selected = choice == chosen
            ) { AppLanguage.set(context, choice) }
        }
    }
}
