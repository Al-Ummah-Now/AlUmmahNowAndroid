package net.alummahnow.feature.studio.signin

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.LanguageSwitch
import net.alummahnow.design.language.AppLanguage
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.feature.account.R as AccountR
import net.alummahnow.feature.account.signin.SignInUiState
import net.alummahnow.feature.passkey.PasskeySignInOptions
import net.alummahnow.feature.studio.R
import net.alummahnow.feature.studio.studioText

/** Something to tell before a sign-in; with [onDismiss] the person can put it away. */
data class SignInNotice(val text: String, val onDismiss: (() -> Unit)? = null)

/**
 * Sign-in. "Sign in with a passkey" ([onPasskey]) uses the OS passkey sheet with no browser; [onSignIn] is
 * "Sign in another way", the browser sign-in. [onAddAccount] adds "Add another account" (prompt=login) and [onBack]
 * a way back when other accounts are already signed in. Where passkeys can't work, only the browser button shows.
 * Above it all, the other language by its own name.
 */
@Composable
fun SignInScreen(
    state: SignInUiState,
    onSignIn: () -> Unit,
    onAddAccount: (() -> Unit)?,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    passkeySupported: Boolean = false,
    passkeyWorking: Boolean = false,
    onPasskey: () -> Unit = {},
    /** What happened to an account on this device (deleted, or a deletion that is not finished). */
    notices: List<SignInNotice> = emptyList()
) {
    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(top = 48.dp), contentAlignment = Alignment.Center) {
            Column(
                modifier = Modifier
                    .widthIn(max = 480.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(FanousTokens.Spacing.xl),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg)
            ) {
                Image(
                    painter = painterResource(net.alummahnow.design.R.drawable.aun_logo),
                    contentDescription = null,
                    modifier = Modifier.size(96.dp)
                )
                Text(
                    stringResource(R.string.studio_signin_title),
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    stringResource(R.string.studio_signin_body),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                val busy = state is SignInUiState.Completing || state is SignInUiState.InBrowser
                if (busy) {
                    CircularProgressIndicator(Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    Text(stringResource(R.string.studio_signin_working), style = MaterialTheme.typography.bodyMedium)
                }
                notices.forEachIndexed { i, notice ->
                    Text(
                        notice.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("signin-notice-$i").semantics { liveRegion = LiveRegionMode.Polite }
                    )
                    notice.onDismiss?.let {
                        FanousButton(
                            stringResource(AccountR.string.studio_delete_dismiss),
                            it,
                            kind = FanousButtonKind.Ghost,
                            modifier = Modifier.testTag("signin-notice-dismiss")
                        )
                    }
                }
                if (state is SignInUiState.Error) {
                    Text(
                        studioText(state.message),
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("signin-error").semantics { liveRegion = LiveRegionMode.Assertive }
                    )
                }
                PasskeySignInOptions(
                    supported = passkeySupported,
                    enabled = state !is SignInUiState.Completing,
                    working = passkeyWorking,
                    fallbackLabel = stringResource(
                        if (onAddAccount !=
                            null
                        ) {
                            R.string.studio_signin_continue
                        } else {
                            R.string.studio_signin_button
                        }
                    ),
                    onPasskey = onPasskey,
                    onOtherWay = onSignIn,
                    otherWayTag = "signin-button"
                )
                if (onAddAccount != null) {
                    OutlinedButton(
                        onClick = onAddAccount,
                        enabled = state !is SignInUiState.Completing,
                        modifier = Modifier.fillMaxWidth().testTag("signin-add-account")
                    ) { Text(stringResource(R.string.studio_signin_add)) }
                }
                if (onBack != null) {
                    androidx.compose.material3.TextButton(onClick = onBack) {
                        Text(stringResource(net.alummahnow.design.R.string.aun_cancel))
                    }
                }
            }
        }
        val context = LocalContext.current
        Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopEnd) {
            LanguageSwitch({ AppLanguage.set(context, it) }, Modifier.padding(horizontal = FanousTokens.Spacing.sm))
        }
    }
}
