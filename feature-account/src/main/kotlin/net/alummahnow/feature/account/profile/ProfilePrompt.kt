package net.alummahnow.feature.account.profile

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.StudioAccount
import net.alummahnow.core.bridge.viewer.ProfileSetup
import net.alummahnow.feature.account.R

/** [asked] grows each time a screen needs the profile: one that was put off before is then offered again. */
@Composable
fun ProfilePrompt(account: StudioAccount?, setup: ProfileSetup?, asked: Int = 0) {
    val confirmed = remember { mutableSetOf<String>() }
    if (account == null || account.needsReauth || setup == null) return
    if (account.userId in confirmed) return
    key(account.userId, setup) {
        var missing by remember { mutableStateOf(false) }
        LaunchedEffect(asked) {
            try {
                setup.profile()
                confirmed.add(account.userId)
            } catch (_: CoreError.NotFound) {
                missing = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // An unavailable or restricted account is not evidence of a missing profile.
            }
        }
        if (missing) {
            val initial = account.displayName?.trim()?.takeUnless { '@' in it }.orEmpty()
            CreateProfileDialog(initial, setup) { created ->
                if (created) confirmed.add(account.userId)
                missing = false
            }
        }
    }
}

@Composable
private fun CreateProfileDialog(initial: String, setup: ProfileSetup, finish: (Boolean) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!saving) finish(false) },
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(24.dp).widthIn(max = 420.dp),
        title = { Text(stringResource(R.string.profile_setup_title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = {
                    name = it
                    failed = false
                },
                enabled = !saving,
                singleLine = true,
                label = { Text(stringResource(R.string.profile_setup_name)) },
                isError = failed,
                supportingText = if (failed) {
                    { Text(stringResource(R.string.profile_setup_error)) }
                } else {
                    null
                }
            )
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank() && !saving,
                onClick = {
                    saving = true
                    scope.launch {
                        try {
                            setup.createProfile(name.trim())
                            finish(true)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            failed = true
                            saving = false
                        }
                    }
                }
            ) { Text(stringResource(R.string.profile_setup_submit)) }
        }
    )
}
