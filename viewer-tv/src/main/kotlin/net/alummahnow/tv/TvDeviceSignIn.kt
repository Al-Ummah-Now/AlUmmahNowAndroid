package net.alummahnow.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.core.DeviceSignInPrompt

@Composable
internal fun TvDeviceSignIn(account: TvViewerAccount, onBack: () -> Unit) {
    var prompt by remember(account) { mutableStateOf<DeviceSignInPrompt?>(null) }
    var failed by remember(account) { mutableStateOf(false) }
    var attempt by remember(account) { mutableIntStateOf(0) }
    LaunchedEffect(account, attempt) {
        failed = false
        val login = try {
            account.begin()
        } catch (_: CoreError) {
            failed = true
            return@LaunchedEffect
        }
        prompt = login
        try {
            account.complete(login)
        } catch (_: CoreError) {
            failed = true
        } finally {
            login.cancel()
            prompt = null
        }
    }
    Text(stringResource(R.string.tv_sign_in), style = MaterialTheme.typography.headlineLarge)
    val available = prompt
    when {
        available != null -> {
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                val description = stringResource(R.string.tv_sign_in_qr)
                TvQrCode(available.qrUri, Modifier.size(180.dp).semantics { contentDescription = description })
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.tv_device_instructions), style = MaterialTheme.typography.titleLarge)
                    Text(available.verificationUri, style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Ltr))
                    Text(available.code, style = MaterialTheme.typography.displaySmall.copy(textDirection = TextDirection.Ltr))
                }
            }
        }
        failed -> {
            Text(stringResource(R.string.tv_sign_in_failed), style = MaterialTheme.typography.titleMedium)
            TvAction(stringResource(R.string.tv_retry), initialFocus = true) { attempt++ }
        }
        else -> CircularProgressIndicator(Modifier.padding(12.dp))
    }
    TvAction(stringResource(R.string.tv_cancel), initialFocus = !failed, onClick = onBack)
}
