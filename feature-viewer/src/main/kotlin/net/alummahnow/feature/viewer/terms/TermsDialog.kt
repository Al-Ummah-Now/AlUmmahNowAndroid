package net.alummahnow.feature.viewer.terms

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.feature.viewer.R

/** Asked once per account before its first comment, message or post. Both documents open on the site. */
@Composable
fun TermsDialog(onOpenTerms: () -> Unit, onOpenGuidelines: () -> Unit, onAccept: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("terms-dialog"),
        title = { Text(stringResource(R.string.viewer_terms_title)) },
        text = {
            Column {
                Text(stringResource(R.string.viewer_terms_body), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = onOpenGuidelines, modifier = Modifier.padding(top = FanousTokens.Spacing.sm)) {
                    Text(stringResource(R.string.viewer_terms_guidelines))
                }
                TextButton(onClick = onOpenTerms) { Text(stringResource(R.string.viewer_terms_terms)) }
            }
        },
        confirmButton = {
            TextButton(onClick = onAccept, modifier = Modifier.testTag("terms-accept")) {
                Text(stringResource(R.string.viewer_terms_accept))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("terms-cancel")) {
                Text(stringResource(R.string.viewer_terms_cancel))
            }
        }
    )
}
