package net.alummahnow.studio

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import net.alummahnow.feature.studio.R as StudioR

/** The Creator Terms over the edit page, when scheduling or publishing was refused for them. */
@Composable
internal fun EditTermsPage(onBack: () -> Unit, modifier: Modifier = Modifier, gate: @Composable () -> Unit) {
    BackHandler(onBack = onBack)
    Column(modifier.testTag("edit-terms")) {
        IconButton(onClick = onBack, modifier = Modifier.testTag("edit-terms-back")) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(StudioR.string.studio_back_cd))
        }
        Box(Modifier.weight(1f).fillMaxWidth()) { gate() }
    }
}
